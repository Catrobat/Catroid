"""Tests for translation_label.py. Run them with:

    python3 -m unittest discover --start-directory .github/scripts
"""

import io
import os
import tempfile
import unittest
import urllib.error
from contextlib import redirect_stdout
from unittest import mock

import translation_label
from translation_label import (
    DEFAULT_STRINGS,
    LABEL,
    LOCALE_STRINGS,
    Result,
    changed_strings,
    missing_translations,
    parse_strings,
    report,
    update_label,
)

GERMAN = "catroid/src/main/res/values-de/strings.xml"
FRENCH = "catroid/src/main/res/values-fr/strings.xml"


def resources(*entries: str) -> bytes:
    return (
        '<?xml version="1.0" encoding="utf-8" standalone="no"?>\n'
        '<resources xmlns:xliff="urn:oasis:names:tc:xliff:document:1.2">\n'
        + "\n".join(entries)
        + "\n</resources>\n"
    ).encode()


def string(name: str, text: str) -> str:
    return f'<string name="{name}">{text}</string>'


def plurals(name: str, one: str, other: str, layout: str = "") -> str:
    return (f'<plurals name="{name}">{layout}<item quantity="one">{one}</item>{layout}'
            f'<item quantity="other">{other}</item>{layout}</plurals>')


def http_error(code: int) -> urllib.error.HTTPError:
    return urllib.error.HTTPError("https://api.github.com", code, "error", {}, None)


class FakeGitHub:
    """Serves files from a dictionary and records the calls that read files or change labels."""

    def __init__(self, files, changed, locales=(GERMAN, FRENCH), labels=(), heads=("head",)):
        self.files = files
        self.changed = set(changed)
        self.locales = list(locales)
        self.labels = list(labels)
        self.heads = list(heads)
        self.calls = []

    def pull_request(self, number):
        # Each read returns the next of the heads and then stays at the last one, like a push during the run.
        head = self.heads.pop(0) if len(self.heads) > 1 else self.heads[0]
        return {"head": {"sha": head}, "base": {"ref": "develop"}, "labels": [{"name": name} for name in self.labels]}

    def changed_files(self, number):
        return self.changed

    def merge_base(self, base_ref, head_sha):
        return "base"

    def file(self, path, ref):
        self.calls.append(("file", path, ref))
        return self.files.get((path, ref))

    def locale_files(self, ref):
        return self.locales

    def ensure_label(self):
        self.calls.append(("ensure_label",))

    def add_label(self, number):
        self.calls.append(("add_label", number))

    def remove_label(self, number):
        self.calls.append(("remove_label", number))

    def label_calls(self):
        return [call for call in self.calls if call[0] != "file"]


class ParseStringsTest(unittest.TestCase):
    def test_reads_strings_plurals_and_string_arrays(self):
        strings = parse_strings(resources(
            string("greeting", "Hello"),
            '<plurals name="bricks"><item quantity="one">%d brick</item><item quantity="other">%d bricks</item></plurals>',
            '<string-array name="sizes"><item>small</item><item>large</item></string-array>',
        ))

        self.assertEqual(["array/sizes", "greeting", "plurals/bricks"], sorted(strings))
        self.assertEqual("Hello", strings["greeting"])

    def test_skips_untranslatable_strings_and_comments(self):
        strings = parse_strings(resources(
            "<!-- <string name=\"commented\">Old</string> -->",
            '<string name="app_name" translatable="false">Pocket Code</string>',
            string("greeting", "Hello"),
        ))

        self.assertEqual({"greeting": "Hello"}, strings)

    def test_ignores_reformatting_but_not_markup(self):
        compact = parse_strings(resources(string("count", 'Count: <xliff:g id="n">%1$d</xliff:g>')))
        wrapped = parse_strings(resources(string("count", 'Count:\n        <xliff:g id="n">%1$d</xliff:g>\n    ')))
        plain = parse_strings(resources(string("count", "Count: %1$d")))

        self.assertEqual(compact, wrapped)
        self.assertNotEqual(compact, plain)

    def test_reads_nothing_from_a_missing_file(self):
        self.assertEqual({}, parse_strings(None))
        self.assertEqual({}, parse_strings(b""))

    def test_rejects_entity_declarations(self):
        xml = b'<?xml version="1.0"?><!DOCTYPE resources [<!ENTITY a "aaaa">]><resources/>'

        with self.assertRaises(ValueError):
            parse_strings(xml)

    def test_rejects_names_that_are_no_resource_names(self):
        # The names end up in the job log and its summary, where a line break or backticks could inject text.
        for name in ("added&#10;::warning::injected", "added```"):
            with self.subTest(name=name), self.assertRaises(ValueError):
                parse_strings(resources(string(name, "Added")))


class ChangedStringsTest(unittest.TestCase):
    def test_finds_added_and_changed_strings(self):
        base = resources(string("kept", "Kept"), string("edited", "Old"), string("removed", "Gone"))
        head = resources(string("kept", "Kept"), string("edited", "New"), string("added", "Added"))

        self.assertEqual(({"added"}, {"edited"}), changed_strings(base, head))

    def test_treats_reformatting_as_unchanged(self):
        base = resources(string("kept", "Two words"))
        head = resources(string("kept", "\n        Two\n        words\n    "))

        self.assertEqual((set(), set()), changed_strings(base, head))

    def test_treats_the_layout_of_plural_and_array_items_as_unchanged(self):
        base = resources(
            plurals("bricks", "%d brick", "%d bricks"),
            '<string-array name="sizes"><item>small</item><item>large</item></string-array>',
        )
        head = resources(
            plurals("bricks", "%d brick", "%d bricks", layout="\n        "),
            '<string-array name="sizes">\n        <item>small</item>\n        <item>large</item>\n    </string-array>',
        )

        self.assertEqual((set(), set()), changed_strings(base, head))

    def test_finds_changed_plural_and_array_items(self):
        base = resources(
            plurals("bricks", "%d brick", "%d bricks"),
            '<string-array name="sizes"><item>small</item><item>large</item></string-array>',
        )
        head = resources(
            plurals("bricks", "%d brick", "%d blocks"),
            '<string-array name="sizes"><item>small</item><item>big</item></string-array>',
        )

        self.assertEqual((set(), {"plurals/bricks", "array/sizes"}), changed_strings(base, head))

    def test_treats_reordered_plural_items_as_unchanged(self):
        # Android picks a plural item by its quantity, so the order of the items does not count.
        base = resources(plurals("bricks", "%d brick", "%d bricks"))
        head = resources('<plurals name="bricks"><item quantity="other">%d bricks</item>'
                         '<item quantity="one">%d brick</item></plurals>')

        self.assertEqual((set(), set()), changed_strings(base, head))

    def test_finds_reordered_array_items(self):
        # Android picks a string array item by its position, so the order of the items counts.
        base = resources('<string-array name="sizes"><item>small</item><item>large</item></string-array>')
        head = resources('<string-array name="sizes"><item>large</item><item>small</item></string-array>')

        self.assertEqual((set(), {"array/sizes"}), changed_strings(base, head))

    def test_tells_a_new_string_from_a_plural_of_the_same_name(self):
        # Android keeps them apart as R.string.minutes and R.plurals.minutes, in either order in the file.
        base = resources(plurals("minutes", "%d minute", "%d minutes"))
        heads = (
            resources(string("minutes", "Minutes"), plurals("minutes", "%d minute", "%d minutes")),
            resources(plurals("minutes", "%d minute", "%d minutes"), string("minutes", "Minutes")),
        )
        for head in heads:
            with self.subTest(head=head):
                self.assertEqual(({"minutes"}, set()), changed_strings(base, head))


class MissingTranslationsTest(unittest.TestCase):
    def test_lists_new_strings_the_language_lacks(self):
        head = resources(string("added", "Hinzugefügt"))

        self.assertEqual(["other"], missing_translations({"added", "other"}, set(), None, head))

    def test_accepts_updated_translations_of_changed_strings(self):
        base = resources(string("edited", "Alt"))
        head = resources(string("edited", "Neu"))

        self.assertEqual([], missing_translations(set(), {"edited"}, base, head))

    def test_lists_changed_strings_with_an_old_or_missing_translation(self):
        base = resources(string("kept_old", "Alt"), string("dropped", "Weg"))
        head = resources(string("kept_old", "Alt"))

        self.assertEqual(["dropped", "kept_old"], missing_translations(set(), {"kept_old", "dropped"}, base, head))

    def test_treats_a_reformatted_old_plural_translation_as_not_updated(self):
        base = resources(plurals("bricks", "%d Baustein", "%d Bausteine"))
        head = resources(plurals("bricks", "%d Baustein", "%d Bausteine", layout="\n        "))

        self.assertEqual(["plurals/bricks"], missing_translations(set(), {"plurals/bricks"}, base, head))

    def test_lists_a_new_string_when_only_a_plural_of_the_same_name_is_translated(self):
        translation = resources(plurals("minutes", "%d Minute", "%d Minuten"))

        self.assertEqual(["minutes"], missing_translations({"minutes"}, set(), translation, translation))


class UpdateLabelTest(unittest.TestCase):
    def test_reads_no_strings_when_values_strings_xml_is_unchanged(self):
        github = FakeGitHub({}, changed={"README.md"})

        result = update_label(github, 7)

        self.assertEqual(Result([], {}, "unchanged"), result)
        self.assertEqual([], github.calls)

    def test_removes_the_label_once_no_string_needs_translation(self):
        github = FakeGitHub({}, changed={"README.md"}, labels=[LABEL])

        result = update_label(github, 7)

        self.assertEqual("removed", result.action)
        self.assertEqual([("remove_label", 7)], github.label_calls())

    def test_adds_the_label_when_a_language_lacks_a_new_string(self):
        github = FakeGitHub({
            (DEFAULT_STRINGS, "base"): resources(string("kept", "Kept")),
            (DEFAULT_STRINGS, "head"): resources(string("kept", "Kept"), string("added", "Added")),
            (GERMAN, "head"): resources(string("kept", "Behalten"), string("added", "Hinzugefügt")),
        }, changed={DEFAULT_STRINGS, GERMAN})

        result = update_label(github, 7)

        self.assertEqual(Result(["added"], {FRENCH: ["added"]}, "added"), result)
        self.assertEqual([("ensure_label",), ("add_label", 7)], github.label_calls())

    def test_reads_neither_untouched_nor_merge_base_language_files_for_new_strings(self):
        github = FakeGitHub({
            (DEFAULT_STRINGS, "head"): resources(string("added", "Added")),
            (GERMAN, "head"): resources(string("added", "Hinzugefügt")),
        }, changed={DEFAULT_STRINGS, GERMAN})

        update_label(github, 7)

        self.assertEqual(
            [("file", DEFAULT_STRINGS, "base"), ("file", DEFAULT_STRINGS, "head"), ("file", GERMAN, "head")],
            [call for call in github.calls if call[0] == "file"],
        )

    def test_compares_language_files_with_the_merge_base_for_changed_strings(self):
        github = FakeGitHub({
            (DEFAULT_STRINGS, "base"): resources(string("edited", "Old")),
            (DEFAULT_STRINGS, "head"): resources(string("edited", "New")),
            (GERMAN, "base"): resources(string("edited", "Alt")),
            (GERMAN, "head"): resources(string("edited", "Neu")),
            (FRENCH, "base"): resources(string("edited", "Ancien")),
            (FRENCH, "head"): resources(string("edited", "Ancien")),
        }, changed={DEFAULT_STRINGS, GERMAN, FRENCH})

        result = update_label(github, 7)

        self.assertEqual({FRENCH: ["edited"]}, result.missing)

    def test_needs_no_label_when_every_language_is_translated(self):
        github = FakeGitHub({
            (DEFAULT_STRINGS, "head"): resources(string("added", "Added")),
            (GERMAN, "head"): resources(string("added", "Hinzugefügt")),
            (FRENCH, "head"): resources(string("added", "Ajouté")),
        }, changed={DEFAULT_STRINGS, GERMAN, FRENCH})

        result = update_label(github, 7)

        self.assertEqual(Result(["added"], {}, "unchanged"), result)
        self.assertEqual([], github.label_calls())

    def test_keeps_the_label_while_translations_are_missing(self):
        github = FakeGitHub({
            (DEFAULT_STRINGS, "head"): resources(string("added", "Added")),
        }, changed={DEFAULT_STRINGS}, labels=[LABEL])

        result = update_label(github, 7)

        self.assertEqual("unchanged", result.action)
        self.assertEqual([], github.label_calls())

    def test_dry_run_changes_no_label(self):
        github = FakeGitHub({
            (DEFAULT_STRINGS, "head"): resources(string("added", "Added")),
        }, changed={DEFAULT_STRINGS})

        result = update_label(github, 7, dry_run=True)

        self.assertEqual("added", result.action)
        self.assertEqual([], github.label_calls())

    def test_leaves_the_label_alone_when_new_commits_arrive_during_the_run(self):
        # The changed files may already belong to the new commits. The run for them sets the label.
        github = FakeGitHub({
            (DEFAULT_STRINGS, "head"): resources(string("added", "Added")),
        }, changed={DEFAULT_STRINGS}, heads=("head", "newer"))

        result = update_label(github, 7)

        self.assertEqual("skipped", result.action)
        self.assertEqual([], github.label_calls())


class ReportTest(unittest.TestCase):
    def test_lists_the_languages_that_need_translations(self):
        text = report(Result(["added", "edited"], {FRENCH: ["added"], GERMAN: ["added", "edited"]}, "added"), False)

        self.assertEqual(
            "New or changed strings (2): added, edited\n"
            "Languages that still need translations (2):\n"
            "- de: added, edited\n"
            "- fr: added\n"
            'Label "Needs Translation": added',
            text,
        )

    def test_says_when_nothing_needs_translation(self):
        self.assertEqual(
            "No new or changed translatable strings in values/strings.xml.\n"
            'Label "Needs Translation": unchanged (dry run)',
            report(Result([], {}, "unchanged"), True),
        )

    def test_says_when_every_language_is_translated(self):
        self.assertIn("Every language has translations for them.", report(Result(["added"], {}, "unchanged"), False))

    def test_says_why_the_label_was_skipped(self):
        text = report(Result(["added"], {GERMAN: ["added"]}, "skipped"), False)

        self.assertTrue(text.endswith(
            'Label "Needs Translation": skipped, because the pull request got new commits during the run. '
            "The run for them sets the label."
        ), text)


class LocaleStringsTest(unittest.TestCase):
    def test_matches_the_strings_xml_of_each_language(self):
        for path in ("values-de/strings.xml", "values-chr/strings.xml", "values-zh-rCN/strings.xml",
                     "values-b+sr+Latn/strings.xml"):
            with self.subTest(path=path):
                self.assertTrue(LOCALE_STRINGS.fullmatch(path))

    def test_ignores_folders_of_other_resource_qualifiers(self):
        # Their strings.xml is no language, so it would never get the translations and keep the label forever.
        for path in ("values-night/strings.xml", "values-v31/strings.xml", "values-land/strings.xml",
                     "values-sw600dp/strings.xml", "values-ldrtl/strings.xml", "values-car/strings.xml"):
            with self.subTest(path=path):
                self.assertIsNone(LOCALE_STRINGS.fullmatch(path))

    def test_ignores_folders_whose_names_could_inject_text_into_the_report(self):
        for path in ("values-de\n::warning::injected/strings.xml", "values-de```/strings.xml", "values/strings.xml"):
            with self.subTest(path=path):
                self.assertIsNone(LOCALE_STRINGS.fullmatch(path))


class GitHubTest(unittest.TestCase):
    def test_rejects_a_file_list_at_the_github_limit(self):
        github = translation_label.GitHub("Catrobat/Catroid", "token")
        batch = [{"filename": f"file-{number}", "status": "modified"} for number in range(100)]
        with mock.patch.object(github, "_get_json", side_effect=[batch] * 30 + [[]]) as request:
            with self.assertRaisesRegex(RuntimeError, "3000"):
                github.changed_files(7)
        self.assertEqual(30, request.call_count)

    def test_reads_all_pages_below_the_file_limit(self):
        github = translation_label.GitHub("Catrobat/Catroid", "token")
        batch = [{"filename": f"file-{number}", "status": "modified"} for number in range(100)]
        with mock.patch.object(github, "_get_json", side_effect=[batch, [
            {"filename": DEFAULT_STRINGS, "status": "modified"},
            {"filename": "deleted", "status": "removed"},
        ]]):
            self.assertEqual({entry["filename"] for entry in batch} | {DEFAULT_STRINGS}, github.changed_files(7))

    def test_accepts_a_label_another_run_created_in_the_meantime(self):
        github = translation_label.GitHub("Catrobat/Catroid", "token")
        responses = [http_error(404), http_error(422), b"{}"]
        with mock.patch.object(github, "_request", side_effect=responses) as request:
            github.ensure_label()

        self.assertEqual(["GET", "POST", "GET"], [call.args[0] for call in request.call_args_list])

    def test_reports_a_failed_label_creation(self):
        github = translation_label.GitHub("Catrobat/Catroid", "token")
        responses = [http_error(404), http_error(422), http_error(404)]
        with mock.patch.object(github, "_request", side_effect=responses), self.assertRaises(urllib.error.HTTPError):
            github.ensure_label()

    def test_accepts_a_label_someone_removed_in_the_meantime(self):
        github = translation_label.GitHub("Catrobat/Catroid", "token")
        with mock.patch.object(github, "_request", side_effect=http_error(404)) as request:
            github.remove_label(7)

        request.assert_called_once_with("DELETE", "issues/7/labels/Needs%20Translation")

    def test_reports_a_failed_label_removal(self):
        github = translation_label.GitHub("Catrobat/Catroid", "token")
        with mock.patch.object(github, "_request", side_effect=http_error(403)), \
                self.assertRaises(urllib.error.HTTPError):
            github.remove_label(7)


class MainTest(unittest.TestCase):
    def test_reads_the_pull_request_from_the_environment_and_writes_the_summary(self):
        github = FakeGitHub({}, changed={"README.md"})
        with tempfile.TemporaryDirectory() as directory:
            summary = os.path.join(directory, "summary.md")
            environment = {
                "GITHUB_REPOSITORY": "Catrobat/Catroid",
                "PR_NUMBER": "7",
                "GITHUB_TOKEN": "token",
                "GITHUB_STEP_SUMMARY": summary,
            }
            with mock.patch.dict(os.environ, environment), \
                    mock.patch.object(translation_label, "GitHub", return_value=github) as create, \
                    redirect_stdout(io.StringIO()) as output:
                exit_code = translation_label.main([])

            with open(summary, encoding="utf-8") as file:
                written = file.read()

        self.assertEqual(0, exit_code)
        create.assert_called_once_with("Catrobat/Catroid", "token")
        self.assertIn("No new or changed translatable strings", output.getvalue())
        self.assertIn("No new or changed translatable strings", written)

    def test_needs_a_token(self):
        with mock.patch.dict(os.environ, {"GITHUB_TOKEN": ""}), redirect_stdout(io.StringIO()), \
                mock.patch("sys.stderr", io.StringIO()), self.assertRaises(SystemExit):
            translation_label.main(["--repo", "Catrobat/Catroid", "--pr", "7"])


if __name__ == "__main__":
    unittest.main()
