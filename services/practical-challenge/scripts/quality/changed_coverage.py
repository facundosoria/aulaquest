"""Fail closed on missing or insufficient coverage of changed executable source.

Consumes existing JaCoCo, LCOV, or coverage.py JSON reports. It does not run tests,
modify quality configuration, infer coverage from test counts, or exclude files
merely because the test runner did not instrument them.
"""

import argparse
from fnmatch import fnmatchcase
import json
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET


def normalized(path):
    """Use a platform-independent key without altering case-sensitive names."""
    return str(path).replace("\\", "/")


def relative_source(path, root):
    candidate = Path(path)
    if candidate.is_absolute():
        return normalized(candidate.resolve().relative_to(root.resolve()))
    value = normalized(path)
    if value.startswith("../") or value.startswith("/"):
        raise ValueError("Coverage source is outside the repository")
    return value.removeprefix("./")


def merge_lines(destination, source, lines):
    values = destination.setdefault(source, {})
    for number, covered in lines.items():
        if number <= 0:
            raise ValueError("Coverage line numbers must be positive")
        values[number] = values.get(number, False) or covered


def read_report(path, kind, root, source_prefix):
    """Return source -> executable line -> covered, including missed lines."""
    result = {}
    if kind == "jacoco":
        document = ET.parse(path)
        for package in document.findall("package"):
            for source in package.findall("sourcefile"):
                key = "/".join(filter(None, [source_prefix.rstrip("/"),
                                            package.attrib["name"], source.attrib["name"]]))
                lines = {int(line.attrib["nr"]): int(line.attrib["ci"]) > 0
                         for line in source.findall("line")}
                merge_lines(result, key, lines)
    elif kind == "lcov":
        source = None
        for line in path.read_text(encoding="utf-8").splitlines():
            if line.startswith("SF:"):
                source = relative_source(line[3:], root)
                result.setdefault(source, {})
            elif line.startswith("DA:"):
                if source is None:
                    raise ValueError("LCOV data must follow a source record")
                number, hits, *_ = line[3:].split(",")
                merge_lines(result, source, {int(number): int(hits) > 0})
            elif line == "end_of_record":
                source = None
    else:
        document = json.loads(path.read_text(encoding="utf-8"))
        for source, data in document["files"].items():
            lines = {int(number): False for number in data["missing_lines"]}
            lines.update({int(number): True for number in data["executed_lines"]})
            merge_lines(result, relative_source(source, root), lines)
    if not result:
        raise ValueError("Coverage report contains no source files")
    return result


def git(root, *arguments):
    return subprocess.run(["git", "-C", str(root), *arguments], check=True,
                          capture_output=True, text=True, encoding="utf-8").stdout


def changed_lines(root, base):
    """Include committed, staged, unstaged, renamed, and untracked source lines."""
    diff = git(root, "-c", "core.quotePath=false", "diff", "--no-ext-diff",
               "--no-renames", "--unified=0", base, "--")
    result = {}
    source = None
    for line in diff.splitlines():
        if line.startswith("+++ b/"):
            source = line[6:]
            result.setdefault(source, set())
        elif line == "+++ /dev/null":
            source = None
        elif line.startswith("@@") and source is not None:
            match = re.match(r"@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@", line)
            if match is None:
                raise ValueError("Invalid Git diff hunk")
            start = int(match.group(1))
            count = int(match.group(2)) if match.group(2) is not None else 1
            result[source].update(range(start, start + count))
    untracked = git(root, "ls-files", "--others", "--exclude-standard", "-z")
    for source in filter(None, untracked.split("\0")):
        path = root / source
        if path.is_file():
            # Binary files are irrelevant unless explicitly selected by --include.
            result[source] = set(range(1, len(path.read_bytes().splitlines()) + 1))
    return result


def percent(covered, total):
    return 100.0 * covered / total if total else 100.0


def evaluate(changes, reports, includes, minimum):
    """Require both changed-line and whole-file coverage for each selected file."""
    files = []
    for source, added in sorted(changes.items()):
        if not added or not any(fnmatchcase(source, pattern) for pattern in includes):
            continue
        lines = reports.get(source)
        if lines is None:
            files.append({"path": source, "passed": False, "error": "missing_source_coverage"})
            continue
        changed = added.intersection(lines)
        covered = sum(lines[number] for number in changed)
        whole_covered = sum(lines.values())
        changed_percent = percent(covered, len(changed))
        file_percent = percent(whole_covered, len(lines))
        files.append({"path": source, "changed_covered": covered,
                      "changed_executable": len(changed), "changed_percent": changed_percent,
                      "file_percent": file_percent,
                      "missing_changed_lines": sorted(number for number in changed if not lines[number]),
                      "passed": changed_percent >= minimum and file_percent >= minimum})
    return {"minimum_percent": minimum, "files": files,
            "passed": bool(files) and all(item["passed"] for item in files)}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, required=True)
    parser.add_argument("--base", default="origin/develop")
    parser.add_argument("--format", choices=["jacoco", "lcov", "coveragepy"], required=True)
    parser.add_argument("--report", type=Path, action="append", required=True)
    parser.add_argument("--include", action="append", required=True,
                        help="Repository-relative source glob; repeat for every authored production scope")
    parser.add_argument("--source-prefix", default="src/main/java")
    parser.add_argument("--minimum", type=float, default=90.0)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args(argv)
    if not 0 <= args.minimum <= 100:
        parser.error("--minimum must be between 0 and 100")
    try:
        reports = {}
        for path in args.report:
            for source, lines in read_report(path, args.format, args.repo, args.source_prefix).items():
                merge_lines(reports, source, lines)
        result = evaluate(changed_lines(args.repo, args.base), reports, args.include, args.minimum)
        result["base"] = git(args.repo, "rev-parse", args.base).strip()
        result["head"] = git(args.repo, "rev-parse", "HEAD").strip()
        rendered = json.dumps(result, indent=2) + "\n"
        if args.output:
            args.output.parent.mkdir(parents=True, exist_ok=True)
            args.output.write_text(rendered, encoding="utf-8")
        print(rendered, end="")
        return 0 if result["passed"] else 1
    except (OSError, ValueError, KeyError, ET.ParseError, subprocess.CalledProcessError) as error:
        print(f"Coverage verification failed: {type(error).__name__}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
