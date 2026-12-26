"""Tests for clt_pseudocode.py. Run them with:

    python3 -m unittest discover --start-directory .github/scripts
"""

import io
import json
import os
import subprocess
import tempfile
import unittest
import zipfile
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

import clt_pseudocode
from clt_pseudocode import (CLT_DIR, Clt, Code, ExportError, block, changed_clts, fenced, incomplete_bricks,
                            job_summary, node_export, pseudocode, section, show)


def archive(code: str) -> bytes:
    """A .catrobat archive whose code.xml is the given text."""
    content = io.BytesIO()
    with zipfile.ZipFile(content, "w", zipfile.ZIP_DEFLATED) as catrobat:
        catrobat.writestr("code.xml", code)
    return content.getvalue()


def fake_export(xml: bytes, as_text: bool) -> str:
    """Stands in for Catroweb's export: "broken" does not load, "unknown" has a brick it cannot show."""
    code = xml.decode()
    if code == "broken":
        return json.dumps({"error": "Invalid reference\nreference: brick[24]/userVariable"})
    if as_text:
        return f"When scene starts\n  {code}\n"
    brick = {"type": "WaitBrick", "category": "control"}
    if code == "unknown":
        brick = {"type": "NewBrick", "category": "unknown", "error": "no drawable"}
    return json.dumps({"scenes": [{"objects": [{"scripts": [{"type": "StartScript", "category": "event", "bricks": [
        {"type": "IfLogicBeginBrick", "category": "control", "sections": [{"bricks": [brick]}]}]}]}]}]})


class Repository(unittest.TestCase):
    """A git repository in a temporary folder, which is the working directory during each test."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.addCleanup(os.chdir, os.getcwd())
        os.chdir(folder.name)
        self.git("init", "--quiet")
        self.commit({"README.md": b"Catroid"})

    def git(self, *args: str) -> str:
        identity = ("-c", "user.name=Test", "-c", "user.email=test@example.org", "-c", "commit.gpgsign=false")
        return subprocess.run(["git", *identity, *args], check=True, capture_output=True, text=True).stdout.strip()

    def commit(self, files: dict[str, bytes | None]) -> str:
        """Writes the files (None deletes one) and returns the new commit."""
        for path, content in files.items():
            if content is None:
                Path(path).unlink()
            else:
                Path(path).parent.mkdir(parents=True, exist_ok=True)
                Path(path).write_bytes(content)
        self.git("add", "--all")
        self.git("commit", "--quiet", "--message", "Test")
        return self.git("rev-parse", "HEAD")


class ChangedCltsTest(Repository):
    def test_finds_added_and_changed_clts(self):
        old, kept, new = (f"{CLT_DIR}/{name}.catrobat" for name in ("data/testOld", "testKept", "testNew"))
        base = self.commit({old: archive("before"), kept: archive("kept")})
        head = self.commit({old: archive("after"), new: archive("new")})

        self.assertEqual([Clt(old, False), Clt(new, True)], changed_clts(base, head))

    def test_ignores_removed_clts_and_other_files(self):
        base = self.commit({f"{CLT_DIR}/testRemoved.catrobat": archive("gone")})
        head = self.commit({
            f"{CLT_DIR}/testRemoved.catrobat": None,
            f"{CLT_DIR}/README.md": b"CLTs",
            "catroid/src/test/resources/project.catrobat": archive("no CLT"),
        })

        self.assertEqual([], changed_clts(base, head))

    def test_treats_a_moved_clt_as_new(self):
        base = self.commit({f"{CLT_DIR}/testMoved.catrobat": archive("same")})
        head = self.commit({
            f"{CLT_DIR}/testMoved.catrobat": None,
            f"{CLT_DIR}/data/testMoved.catrobat": archive("same"),
        })

        self.assertEqual([Clt(f"{CLT_DIR}/data/testMoved.catrobat", True)], changed_clts(base, head))

    def test_reads_names_with_spaces_and_umlauts(self):
        base = self.git("rev-parse", "HEAD")
        head = self.commit({f"{CLT_DIR}/test Größe.catrobat": archive("size")})

        self.assertEqual([Clt(f"{CLT_DIR}/test Größe.catrobat", True)], changed_clts(base, head))


class ShowTest(unittest.TestCase):
    def test_reports_non_object_json_without_crashing(self):
        for value in (None, [], "text", 42, True):
            with self.subTest(value=value):
                result = show(archive("Wait"), lambda xml, as_text: json.dumps(value))
                self.assertEqual(Code("", "The export JSON must be an object."), result)

    def test_reports_non_string_export_errors(self):
        for value in (None, [], {}, 42):
            with self.subTest(value=value):
                result = show(archive("Wait"), lambda xml, as_text: json.dumps({"error": value}))
                self.assertEqual(Code("", "The export error must be a string."), result)

    def test_shows_the_code_as_text(self):
        self.assertEqual(Code("When scene starts\n  Wait\n"), show(archive("Wait"), fake_export))

    def test_says_why_the_export_cannot_load_a_clt(self):
        self.assertEqual(
            Code("", "Invalid reference\nreference: brick[24]/userVariable"),
            show(archive("broken"), fake_export),
        )

    def test_reports_a_clt_even_if_the_export_gives_no_reason(self):
        self.assertTrue(show(archive("Wait"), lambda xml, as_text: '{"error": ""}').problem)

    def test_reports_a_clt_if_the_export_stops_or_writes_no_json(self):
        def stops(xml: bytes, as_text: bool) -> str:
            raise ExportError("The export stopped")

        self.assertEqual(Code("", "The export stopped"), show(archive("Wait"), stops))
        self.assertIn("wrote no JSON", show(archive("Wait"), lambda xml, as_text: "Wait").problem)

    def test_names_the_bricks_the_export_cannot_show(self):
        code = show(archive("unknown"), fake_export)

        self.assertEqual("When scene starts\n  unknown\n", code.text)
        self.assertEqual("Unknown brick NewBrick: no drawable", code.problem)

    def test_names_the_brick_whose_else_or_end_the_export_cannot_show(self):
        code = {"type": "IfLogicBeginBrick", "category": "control", "sections": [
            {"bricks": []},
            {"category": "unknown", "error": "no drawable", "bricks": []},
            {"category": "unknown", "bricks": []},
        ]}

        self.assertEqual(
            ["Unknown brick IfLogicBeginBrick: no drawable", "Unknown brick IfLogicBeginBrick: no brick layout"],
            list(incomplete_bricks([code])),
        )

    def test_reports_a_drop_down_without_a_selection(self):
        code = {"type": "SetVariableBrick", "category": "data", "parts": [
            {"kind": "label", "text": "Set variable"},
            {"kind": "choice", "text": "", "missing": True, "choices": 1},
        ]}

        self.assertEqual(["SetVariableBrick: drop-down without a selection"], list(incomplete_bricks([code])))

    def test_reports_an_empty_formula_field(self):
        code = {"type": "RepeatBrick", "category": "control", "parts": [], "sections": [
            {"bricks": [{"type": "WaitBrick", "category": "control", "parts": [{"kind": "formula", "text": " "}]}]},
        ]}

        self.assertEqual(["WaitBrick: empty formula field"], list(incomplete_bricks([code])))

    def test_accepts_a_space_between_two_variables_of_a_formula(self):
        code = {"type": "NoteBrick", "category": "control", "parts": [
            {"kind": "formula", "text": '"x" "y"', "segments": [
                {"kind": "variable", "text": '"x"'},
                {"kind": "formula", "text": " "},
                {"kind": "variable", "text": '"y"'},
            ]},
        ]}

        self.assertEqual([], list(incomplete_bricks([code])))

    def test_reports_missing_layouts(self):
        for missing, problem in ((0, ""), (2, "Layouts missing in the export: 2")):
            code = json.dumps({"scenes": [], "missing_layouts": missing})
            with self.subTest(missing=missing):
                self.assertEqual(Code(code, problem), show(archive("Wait"), lambda xml, as_text: code))

    def test_says_why_it_cannot_read_an_archive(self):
        empty = io.BytesIO()
        zipfile.ZipFile(empty, "w").close()
        damaged = bytearray(archive("Wait"))
        damaged[30 + len("code.xml")] = 7  # the first byte of the compressed code, after 30 other bytes and the name

        for name, content in (
            ("no zip", b"text"),
            ("no code.xml", empty.getvalue()),
            ("damaged code.xml", bytes(damaged)),
            ("missing first byte", archive("Wait")[1:]),
        ):
            with self.subTest(name):
                self.assertIn("code.xml cannot be read: ", show(content, fake_export).problem)


class NodeExportTest(unittest.TestCase):
    def test_lets_node_read_only_the_export_and_the_code(self):
        for as_text in (False, True):
            result = subprocess.CompletedProcess([], 0, "the code", "")
            with self.subTest(as_text=as_text), mock.patch.object(subprocess, "run", return_value=result) as run:
                self.assertEqual("the code", node_export("export")(b"<program/>", as_text))

                command = run.call_args.args[0]
                reads = [f"--allow-fs-read={path}" for path in (Path("export").resolve(), command[-1])]
                self.assertIn("--permission", command)
                self.assertEqual(reads, [argument for argument in command if argument.startswith("--allow")])
                self.assertEqual(as_text, "--text" in command)
                self.assertEqual({}, run.call_args.kwargs["env"])

    def test_says_when_the_export_stops_or_hangs(self):
        stopped = subprocess.CompletedProcess([], 1, "", "TypeError: no drawable")
        for message, outcome in (
            ("TypeError: no drawable", {"return_value": stopped}),
            ("did not finish", {"side_effect": subprocess.TimeoutExpired([], 120)}),
        ):
            with self.subTest(message), mock.patch.object(subprocess, "run", **outcome):
                with self.assertRaisesRegex(ExportError, message):
                    node_export("export")(b"<program/>", False)

    def test_names_the_error_in_the_first_line_when_the_export_stops(self):
        crash = "export.mjs:71\n  throw e\n  ^\n\nTypeError: no drawable\n    at export.mjs:71:3\n\nNode.js v26.0.0\n"
        for output, first_line in (
            (crash, "The export stopped: TypeError: no drawable"),
            ("", "The export stopped: exit code 1"),
        ):
            stopped = subprocess.CompletedProcess([], 1, "", output)
            with self.subTest(first_line), mock.patch.object(subprocess, "run", return_value=stopped):
                with self.assertRaises(ExportError) as raised:
                    node_export("export")(b"<program/>", False)
                self.assertEqual(first_line, str(raised.exception).splitlines()[0])


class BlockTest(unittest.TestCase):
    new = Clt(f"{CLT_DIR}/bricks/data/testJoke.catrobat", True)
    changed = Clt(f"{CLT_DIR}/bricks/data/testJoke.catrobat", False)

    def test_shows_a_new_clt(self):
        self.assertEqual(
            "<details>\n"
            "<summary><code>testJoke</code> (bricks/data, new)</summary>\n"
            "\n"
            "```text\n"
            "Wait 1 second\n"
            "```\n"
            "\n"
            "</details>",
            block(self.new, Code("Wait 1 second\n"), None),
        )

    def test_shows_the_old_version_of_a_changed_clt_in_its_block(self):
        text = block(self.changed, Code("Wait 2 seconds\n"), Code("Wait 1 second\n"))

        self.assertIn("(bricks/data, changed)", text)
        self.assertIn("Wait 2 seconds\n```\n\n<details>\n<summary>Before</summary>\n\n```text\nWait 1 second\n", text)
        self.assertEqual(2, text.count("</details>"))

    def test_shows_the_code_once_if_the_change_is_elsewhere_in_the_archive(self):
        text = block(self.changed, Code("Wait 1 second\n"), Code("Wait 1 second\n"))

        self.assertEqual(1, text.count("Wait 1 second"))
        self.assertIn("The code shown is the same as before.", text)

    def test_shows_both_versions_if_neither_can_be_loaded(self):
        text = block(self.changed, Code("", "Invalid reference"), Code("", "Invalid reference"))

        self.assertNotIn("The code shown is the same as before.", text)
        self.assertIn("<summary>Before</summary>\n\n```text\nInvalid reference\n```", text)

    def test_shows_why_a_clt_or_its_old_version_cannot_be_shown(self):
        for code, shown in (
            (Code("", "Invalid reference"), "```text\nInvalid reference\n```"),
            (Code("Show\n", "Unknown brick NewBrick"), "```text\nUnknown brick NewBrick\n```\n\n```text\nShow\n```"),
        ):
            with self.subTest(code.problem):
                self.assertIn(f"new)</summary>\n\n{shown}", block(self.new, code, None))
                self.assertIn(f"<summary>Before</summary>\n\n{shown}", block(self.changed, Code("Hide\n"), code))

    def test_keeps_names_and_texts_inside_the_block(self):
        self.assertIn("<code>test&lt;b&gt;</code>", block(Clt(f"{CLT_DIR}/test<b>.catrobat", True), Code("Hide"), None))
        self.assertIn("<code>two lines</code>", block(Clt(f"{CLT_DIR}/two\nlines.catrobat", True), Code("Hide"), None))
        self.assertEqual("`````text\nNote '````'\n`````", fenced("Note '````'"))


class SectionTest(unittest.TestCase):
    def test_has_one_block_per_clt(self):
        self.assertEqual("## CLT pseudocode\n\nfirst\n\nsecond", section(["first", "second"], 1000))

    def test_needs_no_room_for_a_note_if_every_block_fits(self):
        whole = "## CLT pseudocode\n\nfirst\n\nsecond"

        self.assertEqual(whole, section(["first", "second"], len(whole)))

    def test_leaves_out_the_blocks_that_do_not_fit(self):
        text = section(["first", "x" * 1000, "third"], 200)

        self.assertIn("first", text)
        self.assertNotIn("xxx", text)
        self.assertIn("2 more CLTs do not fit here.", text)
        self.assertLessEqual(len(text), 200)

    def test_counts_bytes_because_github_does(self):
        self.assertIn("1 more CLT does not fit here.", section(["今日は" * 30], 200))


class JobSummaryTest(unittest.TestCase):
    def test_offers_the_section_as_markdown_to_copy(self):
        text = job_summary(["<details>\n\n```text\nHide\n```\n\n</details>"], [])

        self.assertIn("````markdown\n## CLT pseudocode\n\n<details>\n\n```text\nHide\n```\n\n</details>\n````", text)
        self.assertEqual(2, text.count("## CLT pseudocode"))

    def test_lists_the_problems_before_the_markdown_to_copy(self):
        text = job_summary(["block"], ["data/testIndex: Invalid reference"])

        problems, copy, shown = text.partition("<details>\n<summary>Markdown to copy into the description</summary>")
        self.assertIn("```text\ndata/testIndex: Invalid reference\n```", problems)
        self.assertTrue(copy)
        self.assertEqual(2, shown.count("## CLT pseudocode\n\nblock"))


class PseudocodeTest(Repository):
    path = f"{CLT_DIR}/data/testIndex.catrobat"

    def test_reports_a_clt_the_pull_request_breaks(self):
        base = self.commit({self.path: archive("Wait")})
        head = self.commit({self.path: archive("broken")})

        blocks, problems = pseudocode(base, head, fake_export)

        self.assertEqual(["data/testIndex: Invalid reference"], problems)
        self.assertIn("brick[24]/userVariable", blocks[0])
        self.assertIn("Wait", blocks[0])

    def test_accepts_a_clt_the_pull_request_repairs(self):
        base = self.commit({self.path: archive("broken")})
        head = self.commit({self.path: archive("Wait")})

        blocks, problems = pseudocode(base, head, fake_export)

        self.assertEqual([], problems)
        self.assertIn("Wait", blocks[0])

    def run_main(self, base: str, head: str) -> tuple[int, str]:
        with mock.patch.object(clt_pseudocode, "node_export", lambda folder: fake_export), \
                mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": "summary.md"}), redirect_stdout(io.StringIO()):
            status = clt_pseudocode.main(["--export", ".", "--base", base, "--head", head])
        return status, Path("summary.md").read_text(encoding="utf-8") if Path("summary.md").exists() else ""

    def test_fails_only_for_a_clt_that_cannot_be_shown(self):
        good = self.commit({self.path: archive("Wait")})
        broken = self.commit({self.path: archive("broken")})

        self.assertEqual(1, self.run_main(good, broken)[0])
        status, summary = self.run_main(broken, good)
        self.assertEqual(0, status)
        self.assertIn("<code>testIndex</code> (data, changed)", summary)

    def test_prints_the_section_without_a_job_summary(self):
        base = self.git("rev-parse", "HEAD")
        head = self.commit({self.path: archive("Wait")})
        output = io.StringIO()

        with mock.patch.object(clt_pseudocode, "node_export", lambda folder: fake_export), \
                mock.patch.dict(os.environ), redirect_stdout(output):
            os.environ.pop("GITHUB_STEP_SUMMARY", None)
            clt_pseudocode.main(["--export", ".", "--base", base, "--head", head])

        self.assertTrue(output.getvalue().startswith("## CLT pseudocode\n\n<details>\n<summary><code>testIndex</code>"))


if __name__ == "__main__":
    unittest.main()
