#!/usr/bin/env python3
"""Adds or removes the "Needs Translation" label of a Catroid pull request.

A pull request needs translation when it adds or changes translatable strings in values/strings.xml and the
strings.xml of a language lacks them or keeps their old translation. Translations are welcome but not required, so
the label only marks pull requests whose strings someone can translate later. A changed English text keeps the
label until every language updates its translation, even where the old one still fits, as after a fixed typo.

It only checks catroid/src/main/res. The strings.xml files of the single apps, such as
catroid/src/phiro/res/values/strings.xml, only contain the name of the app.

The script runs in a pull_request_target workflow. It reads the files of the pull request through the GitHub API as
data and never runs pull request code.

Dry run on your computer, which only prints the result:

    GITHUB_TOKEN=<token> python3 .github/scripts/translation_label.py --repo Catrobat/Catroid --pr 1234 --dry-run
"""

import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ElementTree
from dataclasses import dataclass

LABEL = "Needs Translation"
LABEL_COLOR = "fbca04"
LABEL_DESCRIPTION = "New or changed strings are not translated into every language yet"
RES_DIR = "catroid/src/main/res"
DEFAULT_STRINGS = f"{RES_DIR}/values/strings.xml"
# Only language folders count, such as values-de, values-zh-rCN or values-b+sr+Latn, not other resource qualifiers such
# as values-night or values-car, the car UI mode. Language folders and string names end up in the job log and its
# summary, so they may only contain characters that cannot inject text there, which every valid Android resource
# folder and name does.
LOCALE_STRINGS = re.compile(r"values-(?:(?!car\b)[a-z]{2,3}(?:-r[A-Z]{2})?|b\+[A-Za-z0-9+]+)/strings\.xml")
RESOURCE_NAME = re.compile(r"[A-Za-z0-9_.]+")
# A string, a plural and a string array may share a name, so the key of a plural or string array starts with its type,
# as in a resource reference: "minutes", "plurals/minutes", "array/minutes".
KEY_PREFIXES = {"string": "", "plurals": "plurals/", "string-array": "array/"}


@dataclass
class Result:
    strings: list[str]
    """The new or changed translatable strings, sorted."""
    missing: dict[str, list[str]]
    """Maps each language file that still needs translations to the strings it lacks or did not update."""
    action: str
    """What happened to the label: "added", "removed", "unchanged" or "skipped"."""


def parse_strings(xml: bytes | None) -> dict[str, str]:
    """Maps the key of each translatable string, plural and string array to its content, whitespace normalized."""
    if not xml:
        return {}
    if b"<!DOCTYPE" in xml or b"<!ENTITY" in xml:
        raise ValueError("A strings.xml file must not declare a DOCTYPE or entities.")
    strings = {}
    for element in ElementTree.fromstring(xml):
        name = element.get("name")
        if element.tag in KEY_PREFIXES and name and element.get("translatable") != "false":
            if not RESOURCE_NAME.fullmatch(name):
                raise ValueError("A strings.xml file contains a string name that is not a valid resource name.")
            strings[KEY_PREFIXES[element.tag] + name] = _content(element)
    return strings


def _content(element: ElementTree.Element) -> str:
    if element.tag == "string":
        return _markup(element)
    # Plurals and string arrays consist of their items; the layout between the items does not count. Android picks a
    # plural item by its quantity and a string array item by its position, so only the order of array items counts.
    items = [f'{item.get("quantity", "")}: {_markup(item)}' for item in element]
    if element.tag == "plurals":
        items.sort()
    return "\n".join(items)


def _markup(element: ElementTree.Element) -> str:
    markup = (element.text or "") + "".join(ElementTree.tostring(child, encoding="unicode") for child in element)
    return " ".join(markup.split())


def changed_strings(base: bytes | None, head: bytes | None) -> tuple[set[str], set[str]]:
    """Returns the names of the strings that are new in head and of those whose content changed."""
    old, new = parse_strings(base), parse_strings(head)
    added = {name for name in new if name not in old}
    changed = {name for name in new if name in old and new[name] != old[name]}
    return added, changed


def missing_translations(added: set[str], changed: set[str], locale_base: bytes | None,
                         locale_head: bytes | None) -> list[str]:
    """Returns the new strings a language file lacks and the changed ones whose translation it did not update."""
    old, new = parse_strings(locale_base), parse_strings(locale_head)
    missing = {name for name in added if name not in new}
    missing |= {name for name in changed if name not in new or new[name] == old.get(name)}
    return sorted(missing)


def update_label(github, number: int, dry_run: bool = False) -> Result:
    """Adds the label if a language still needs translations and removes it otherwise."""
    pull = github.pull_request(number)
    head = pull["head"]["sha"]
    files = github.changed_files(number)
    added, changed = set(), set()
    missing = {}
    if DEFAULT_STRINGS in files:
        base = github.merge_base(pull["base"]["ref"], head)
        added, changed = changed_strings(github.file(DEFAULT_STRINGS, base), github.file(DEFAULT_STRINGS, head))
        if added or changed:
            for path in github.locale_files(head):
                if path in files:
                    locale_base = github.file(path, base) if changed else None
                    lacking = missing_translations(added, changed, locale_base, github.file(path, head))
                else:
                    # A language file the pull request does not touch keeps its old translations, and it is assumed
                    # to lack the new strings.
                    lacking = sorted(added | changed)
                if lacking:
                    missing[path] = lacking

    # The changed files are those of the newest commits, which may have arrived after head was read. Then the files and
    # the strings read for head may not belong together, so the run for the new commits sets the label.
    pull = github.pull_request(number)
    if pull["head"]["sha"] != head:
        return Result(sorted(added | changed), missing, "skipped")

    needs_label = bool(missing)
    has_label = any(label["name"] == LABEL for label in pull["labels"])
    action = "unchanged"
    if needs_label and not has_label:
        action = "added"
        if not dry_run:
            github.ensure_label()
            github.add_label(number)
    elif has_label and not needs_label:
        action = "removed"
        if not dry_run:
            github.remove_label(number)
    return Result(sorted(added | changed), missing, action)


def report(result: Result, dry_run: bool) -> str:
    if not result.strings:
        lines = ["No new or changed translatable strings in values/strings.xml."]
    else:
        lines = [f"New or changed strings ({len(result.strings)}): {', '.join(result.strings)}"]
        if result.missing:
            lines.append(f"Languages that still need translations ({len(result.missing)}):")
            languages = {path.split("/")[-2].removeprefix("values-"): names for path, names in result.missing.items()}
            lines += [f"- {language}: {', '.join(names)}" for language, names in sorted(languages.items())]
        else:
            lines.append("Every language has translations for them.")
    action = result.action
    if action == "skipped":
        action += ", because the pull request got new commits during the run. The run for them sets the label."
    lines.append(f'Label "{LABEL}": {action}' + (" (dry run)" if dry_run else ""))
    return "\n".join(lines)


class GitHub:
    """The GitHub REST API calls the script needs."""

    def __init__(self, repo: str, token: str):
        self.repo = repo
        self.token = token

    def _request(self, method: str, path: str, body: dict | None = None,
                 accept: str = "application/vnd.github+json") -> bytes:
        request = urllib.request.Request(
            f"https://api.github.com/repos/{self.repo}/{path}",
            data=None if body is None else json.dumps(body).encode(),
            method=method,
            headers={
                "Accept": accept,
                "Authorization": f"Bearer {self.token}",
                "User-Agent": "catroid-translation-label",
                "X-GitHub-Api-Version": "2022-11-28",
            },
        )
        with urllib.request.urlopen(request, timeout=60) as response:
            return response.read()

    def _get_json(self, path: str):
        return json.loads(self._request("GET", path))

    def pull_request(self, number: int) -> dict:
        return self._get_json(f"pulls/{number}")

    def changed_files(self, number: int) -> set[str]:
        files, page = set(), 1
        while True:
            batch = self._get_json(f"pulls/{number}/files?per_page=100&page={page}")
            files |= {file["filename"] for file in batch if file["status"] != "removed"}
            if len(batch) < 100:
                return files
            # GitHub exposes at most 3000 files. A full final page cannot prove completeness;
            # leave the label untouched instead of deciding from a potentially truncated diff.
            if page == 30:
                raise RuntimeError("GitHub's 3000-file limit prevents verifying the complete pull request diff.")
            page += 1

    def merge_base(self, base_ref: str, head_sha: str) -> str:
        base_sha = self._get_json(f"git/ref/heads/{urllib.parse.quote(base_ref)}")["object"]["sha"]
        return self._get_json(f"compare/{base_sha}...{head_sha}?per_page=1")["merge_base_commit"]["sha"]

    def file(self, path: str, ref: str) -> bytes | None:
        try:
            return self._request("GET", f"contents/{urllib.parse.quote(path)}?ref={ref}",
                                 accept="application/vnd.github.raw+json")
        except urllib.error.HTTPError as error:
            if error.code == 404:
                return None
            raise

    def locale_files(self, ref: str) -> list[str]:
        main = self._get_json(f"contents/{os.path.dirname(RES_DIR)}?ref={ref}")
        res_sha = next(entry["sha"] for entry in main if entry["name"] == os.path.basename(RES_DIR))
        tree = self._get_json(f"git/trees/{res_sha}?recursive=1")
        if tree["truncated"]:
            raise RuntimeError(f"GitHub truncated the file list of {RES_DIR}.")
        return sorted(f"{RES_DIR}/{entry['path']}" for entry in tree["tree"] if LOCALE_STRINGS.fullmatch(entry["path"]))

    def ensure_label(self) -> None:
        if self._label_exists():
            return
        try:
            self._request("POST", "labels", {"name": LABEL, "color": LABEL_COLOR, "description": LABEL_DESCRIPTION})
        except urllib.error.HTTPError as error:
            # 422: the run of another pull request may have created the label in the meantime.
            if error.code != 422 or not self._label_exists():
                raise

    def _label_exists(self) -> bool:
        try:
            self._request("GET", f"labels/{urllib.parse.quote(LABEL)}")
            return True
        except urllib.error.HTTPError as error:
            if error.code == 404:
                return False
            raise

    def add_label(self, number: int) -> None:
        self._request("POST", f"issues/{number}/labels", {"labels": [LABEL]})

    def remove_label(self, number: int) -> None:
        try:
            self._request("DELETE", f"issues/{number}/labels/{urllib.parse.quote(LABEL)}")
        except urllib.error.HTTPError as error:
            # 404: someone removed the label in the meantime.
            if error.code != 404:
                raise


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=f'Adds or removes the "{LABEL}" label of a pull request.')
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY"), help="for example Catrobat/Catroid")
    parser.add_argument("--pr", type=int, default=os.environ.get("PR_NUMBER"), help="the pull request number")
    parser.add_argument("--dry-run", action="store_true", help="only print the result")
    args = parser.parse_args(argv)
    token = os.environ.get("GITHUB_TOKEN")
    if not (args.repo and args.pr and token):
        parser.error("needs --repo, --pr and the GITHUB_TOKEN environment variable")

    text = report(update_label(GitHub(args.repo, token), args.pr, args.dry_run), args.dry_run)
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as file:
            file.write(f"```\n{text}\n```\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
