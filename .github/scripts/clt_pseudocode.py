#!/usr/bin/env python3
"""Shows the Catrobat Language Tests (CLTs) that a pull request adds or changes as readable text.

A CLT is a binary .catrobat archive, so a diff does not show what it does. This script has the code of every archive
that differs between two commits written as text by Catroweb's code view export, which consists of Catroid's own
loader and bricks (Catrobat/Catroweb, player/README.md, "Code view export"). The result is the "CLT pseudocode"
section for the description of the pull request, with one collapsed block per CLT.

It fails if the export cannot load a CLT, for example because of a broken XML reference, or does not show it in full,
for example because a drop-down has no selection.

The CLT Pseudocode workflow runs it and writes the section to the job summary. On your computer it prints the section.
It needs Node 22.13 or later and the code-export folder that Catroweb's player/scripts/build.sh makes in
player/build/dist/js/webapp:

    python3 .github/scripts/clt_pseudocode.py --base "$(git merge-base develop HEAD)" --export <code-export>
"""

import argparse
import html
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from collections.abc import Callable, Iterator
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from pathlib import Path

CLT_DIR = "catroid/src/androidTest/assets/catrobatTests"
TIMEOUT_SECONDS = 120
# GitHub rejects a job summary above 1 MiB and a description above 65,536 characters. The section to copy leaves room
# for the rest of the description.
MAX_SUMMARY_BYTES = 1_000_000
MAX_SECTION_BYTES = 50_000

# Takes a code.xml and returns the project's code, as JSON or as text.
Export = Callable[[bytes, bool], str]


class ExportError(Exception):
    """The export stopped without a result."""


@dataclass(frozen=True)
class Clt:
    path: str
    is_new: bool

    @property
    def title(self) -> str:
        """The path below CLT_DIR without its ending, on one line, for example data/testIndexOfItemFunction."""
        return " ".join(self.path.removeprefix(f"{CLT_DIR}/").removesuffix(".catrobat").split())


@dataclass(frozen=True)
class Code:
    text: str
    """The code as text, empty if the export cannot load the CLT."""
    problem: str = ""
    """Why the export cannot load the CLT or what it cannot show of it."""


def git(*args: str) -> bytes:
    return subprocess.run(["git", *args], check=True, stdout=subprocess.PIPE).stdout


def changed_clts(base: str, head: str) -> list[Clt]:
    """The CLTs that head adds to base or changes. A moved CLT counts as new."""
    diff = git("diff", "--name-status", "--no-renames", "--diff-filter=AM", "-z", base, head, "--", f"{CLT_DIR}/")
    fields = diff.decode().split("\0")
    return [Clt(path, status == "A") for status, path in zip(fields[::2], fields[1::2]) if path.endswith(".catrobat")]


def node_export(folder: str) -> Export:
    """Runs the export as its README describes: with Node's permission model and an empty environment."""
    node, export = shutil.which("node") or "node", Path(folder).resolve()

    def run(code_xml: bytes, as_text: bool) -> str:
        with tempfile.TemporaryDirectory() as folder_of_code:
            file = Path(folder_of_code).resolve() / "code.xml"
            file.write_bytes(code_xml)
            command = [node, "--permission", f"--allow-fs-read={export}", f"--allow-fs-read={file}",
                       str(export / "export.mjs"), *(["--text"] if as_text else []), str(file)]
            try:
                result = subprocess.run(command, env={}, capture_output=True, encoding="utf-8", timeout=TIMEOUT_SECONDS)
            except subprocess.TimeoutExpired as error:
                raise ExportError(f"The export did not finish within {TIMEOUT_SECONDS} seconds.") from error
        if result.returncode:
            # The last lines of Node's output are the stack trace and its version, so look for the line with the error.
            errors = re.findall(r"^(?:\w*Error|FATAL ERROR)\b.*", result.stderr, re.MULTILINE)
            reason = errors[-1] if errors else f"exit code {result.returncode}"
            raise ExportError(f"The export stopped: {reason}\n{result.stderr[-1000:]}")
        return result.stdout

    return run


def show(archive: bytes, export: Export) -> Code:
    try:
        with zipfile.ZipFile(io.BytesIO(archive)) as catrobat:
            code_xml = catrobat.read("code.xml")
    except Exception as error:  # A damaged archive can raise many types, for example zlib.error or ValueError.
        return Code("", f"The archive's code.xml cannot be read: {error}")
    try:
        code = json.loads(export(code_xml, False))
        if not isinstance(code, dict):
            return Code("", "The export JSON must be an object.")
        if "error" in code:
            if not isinstance(code["error"], str):
                return Code("", "The export error must be a string.")
            return Code("", code["error"].strip() or "The export gives no reason.")
        problems = sorted(set(incomplete_bricks(code)))
        if code.get("missing_layouts"):
            problems.append(f'Layouts missing in the export: {code["missing_layouts"]}')
        return Code(export(code_xml, True), "\n".join(problems))
    except json.JSONDecodeError as error:
        return Code("", f"The export wrote no JSON: {error}")
    except ExportError as error:
        return Code("", str(error))


def incomplete_bricks(code, brick: str = "") -> Iterator[str]:
    """What the export cannot show of the bricks anywhere in its JSON, by the rules of Catroweb's own check
    (player/scripts/check_code_export.py). The "else" and the end of a brick have no type of their own."""
    if isinstance(code, dict):
        brick = code.get("type", brick)
        if code.get("category") == "unknown":
            yield f'Unknown brick {brick}: {code.get("error", "no brick layout")}'
        for part in code.get("parts", []):
            if part.get("missing"):
                yield f"{brick}: drop-down without a selection"
            if part["kind"] == "formula" and not part["text"].strip():
                yield f"{brick}: empty formula field"
        code = list(code.values())
    if isinstance(code, list):
        for child in code:
            yield from incomplete_bricks(child, brick)


def fenced(text: str, language: str = "text") -> str:
    """A Markdown code block, with a fence that is longer than any run of backticks in the text."""
    longest = max((len(run) for run in re.findall("`+", text)), default=0)
    fence = "`" * max(3, longest + 1)
    return f"{fence}{language}\n{text.rstrip()}\n{fence}"


def fenced_code(code: Code) -> str:
    """What the export cannot load or show of a CLT, if anything, and then its code."""
    return "\n\n".join(fenced(text) for text in (code.problem, code.text) if text)


def details(summary: str, content: str) -> str:
    return f"<details>\n<summary>{summary}</summary>\n\n{content}\n\n</details>"


def block(clt: Clt, new: Code, old: Code | None) -> str:
    """The collapsed block of a CLT, with the old version in a block of its own if the pull request changes it."""
    folder, _, name = clt.title.rpartition("/")
    where = ", ".join(filter(None, [html.escape(folder), "new" if clt.is_new else "changed"]))
    content = [fenced_code(new)]
    if old == new and new.text:
        content.append("The code shown is the same as before. The change is elsewhere in the archive, "
                       "for example in an image or the language version.")
    elif old is not None:
        content.append(details("Before", fenced_code(old)))
    return details(f"<code>{html.escape(name)}</code> ({where})", "\n\n".join(content))


def section(blocks: list[str], max_bytes: int) -> str:
    """The section for the description, with as many blocks as fit."""
    text = ""
    for shown in range(len(blocks), -1, -1):
        left_out = len(blocks) - shown
        note = [f"{left_out} more {'CLT does' if left_out == 1 else 'CLTs do'} not fit here."] if left_out else []
        text = "\n\n".join(["## CLT pseudocode", *blocks[:shown], *note])
        if len(text.encode()) <= max_bytes:
            break
    return text


def job_summary(blocks: list[str], problems: list[str]) -> str:
    """The problems, if there are any, and then the section: as Markdown to copy and as it looks in a description."""
    top = details("Markdown to copy into the description", fenced(section(blocks, MAX_SECTION_BYTES), "markdown"))
    if problems:
        top = "## CLTs that cannot be shown in full\n\n" + fenced("\n".join(problems)) + "\n\n" + top
    return f"{top}\n\n{section(blocks, MAX_SUMMARY_BYTES - len(top.encode()))}\n"


def pseudocode(base: str, head: str, export: Export) -> tuple[list[str], list[str]]:
    """The block of every added or changed CLT and one line for each that the export cannot load or show in full."""
    def versions(clt: Clt) -> tuple[Code, Code | None]:
        new = show(git("show", f"{head}:{clt.path}"), export)
        return new, None if clt.is_new else show(git("show", f"{base}:{clt.path}"), export)

    clts = changed_clts(base, head)
    with ThreadPoolExecutor(os.cpu_count()) as pool:
        shown = list(zip(clts, pool.map(versions, clts)))
    blocks = [block(clt, new, old) for clt, (new, old) in shown]
    problems = [f"{clt.title}: {new.problem.splitlines()[0]}" for clt, (new, _) in shown if new.problem]
    return blocks, problems


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Shows added and changed Catrobat Language Tests as readable text.")
    parser.add_argument("--export", required=True, help="the code-export folder built by Catroweb's player")
    parser.add_argument("--base", required=True, help="the commit to compare with, for example develop")
    parser.add_argument("--head", default="HEAD", help="the commit with the added or changed CLTs (default: HEAD)")
    args = parser.parse_args(argv)

    blocks, problems = pseudocode(args.base, args.head, node_export(args.export))
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        print(f"Added or changed CLTs: {len(blocks)}, not shown in full: {len(problems)}")
        print("".join(f"- {problem}\n" for problem in problems), end="")
        with open(summary, "a", encoding="utf-8") as file:
            file.write(job_summary(blocks, problems))
    else:
        print(section(blocks, MAX_SUMMARY_BYTES))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
