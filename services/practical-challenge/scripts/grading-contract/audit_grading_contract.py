#!/usr/bin/env python3
"""Read-only audit of existing challenges against the grading contract.

Lists the challenges whose tests branch would be refused by the Sandbox because
  * tests/composition-evaluation.json exists but tests/grading.yml has no
    top-level suite_to_component (COMPOSITION_INCOMPLETE), or
  * the profile of tests/grading.yml is not the profile Practical dispatches
    with (invalid_grading_config before any run).

It never writes: it only reads Git through `gh api` (contents endpoint) and
prints one tab-separated line per challenge. The authoritative check is the
publication readiness of Practical (GET .../challenges/{id}/content-status),
which runs the same GradingContractService; this script is a quick inventory.

Input (stdin): tab-separated rows produced by the SQL in
docs/app_doc/grading-contract.md:
    challenge_id  repository_url  language  stack_id  tests_ref

The expected profile is never guessed: pass it per language and per web stack,
with the values the deployment uses, for example
    --language-profile java=java21-junit --language-profile csharp=dotnet10-mstest
    --stack-profile spring-boot-jpa-h2=java21-spring
A console stack (`*-console`) that has no profile of its own is looked up by its
language, because that is how it is graded. A row whose expected profile cannot
be resolved is reported with PROFILE_UNCHECKED.

The file probes are line based, not a YAML parser, so they only say whether the
key and its entries look present; the authoritative answer is the publication
readiness, which runs the same GradingContractService. In particular a suite
counts as declared when a `- id:` line exists and the block counts as present
when `suite_to_component` carries an inline map or at least one indented entry.
"""

import argparse
import base64
import json
import re
import subprocess
import sys

KEY_LINE = re.compile(r"^suite_to_component\s*:(?P<inline>.*)$")
SUITE_ID_LINE = re.compile(r"^\s*-\s+id\s*:\s*\S")
INDENTED_ENTRY = re.compile(r"^\s+[^\s#].*:\s*\S")
PROFILE_LINE = re.compile(r"^profile\s*:\s*['\"]?([^'\"#\s]+)")
CONSOLE_STACK = re.compile(r"(^|-)console$")


def fetch(repository, path, ref):
    """Returns the text of a file, or None when the provider answers 404."""
    completed = subprocess.run(
        ["gh", "api", f"repos/{repository}/contents/{path}?ref={ref}", "--jq", ".content"],
        capture_output=True, text=True, check=False)
    if completed.returncode != 0:
        if "Not Found" in completed.stderr or "404" in completed.stderr:
            return None
        raise RuntimeError(f"{repository}@{ref}:{path}: {completed.stderr.strip()}")
    return base64.b64decode(completed.stdout.strip()).decode("utf-8")


def repository_of(url):
    trimmed = url.strip().rstrip("/")
    trimmed = trimmed[:-4] if trimmed.endswith(".git") else trimmed
    return "/".join(trimmed.split("/")[-2:])


def pairs(values):
    found = {}
    for value in values or []:
        key, _, profile = value.partition("=")
        found[key.strip().lower()] = profile.strip()
    return found


def has_suite(lines):
    """Whether the descriptor declares at least one suite, as far as lines can tell."""
    return any(SUITE_ID_LINE.match(line) for line in lines)


def has_map(lines):
    """Whether `suite_to_component` carries a map, inline or as an indented block."""
    for index, line in enumerate(lines):
        match = KEY_LINE.match(line)
        if not match:
            continue
        inline = match.group("inline").split("#", 1)[0].strip()
        if inline:
            return True
        for following in lines[index + 1:]:
            if following.strip() and not following.lstrip().startswith("#"):
                return bool(INDENTED_ENTRY.match(following))
        return False
    return False


def audit(row, language_profiles, stack_profiles):
    challenge_id, url, language, stack_id, ref = (row + [""] * 5)[:5]
    repository = repository_of(url)
    ref = ref.strip() or "tests"
    grading = fetch(repository, "tests/grading.yml", ref)
    if grading is None:
        return [challenge_id, repository, ref, "NO_GRADING_YML"]
    evaluation_text = fetch(repository, "tests/composition-evaluation.json", ref)
    lines = grading.splitlines()
    mapping = has_map(lines)
    declared = next((match.group(1) for match in map(PROFILE_LINE.match, lines) if match), "")
    flags = []
    selected = ""
    if evaluation_text is not None:
        selected = ",".join(json.loads(evaluation_text).get("selected_components") or [])
        # Like the service: no selection means the publication blockers of the composition own the problem, and a
        # descriptor with no suite is published with the COMPONENT_NOT_SCORED warning, so it flags nothing.
        if selected and not has_suite(lines):
            pass
        elif selected and not mapping:
            flags.append("MAPPING_MISSING_DERIVABLE" if "," not in selected else "MAPPING_MISSING")
    elif mapping:
        flags.append("MAPPING_WITHOUT_EVALUATION")
    stack = stack_id.strip().lower()
    # A row with a web stack needs that stack's profile; a console stack is graded with its language profile, so it
    # falls back to it unless its own profile was passed.
    expected = stack_profiles.get(stack) if stack else None
    if expected is None and (not stack or CONSOLE_STACK.search(stack)):
        expected = language_profiles.get(language.strip().lower())
    if expected is None:
        flags.append("PROFILE_UNCHECKED")
    elif declared != expected:
        flags.append(f"PROFILE_MISMATCH(declared={declared or '-'},dispatched={expected})")
    return [challenge_id, repository, ref, ";".join(flags) or "OK", f"selected={selected or '-'}",
            f"profile={declared or '-'}"]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--language-profile", action="append", help="language=profile, lower-case language")
    parser.add_argument("--stack-profile", action="append", help="stack_id=profile of a web stack")
    args = parser.parse_args()
    language_profiles = pairs(args.language_profile)
    stack_profiles = pairs(args.stack_profile)
    for line in sys.stdin:
        if not line.strip():
            continue
        try:
            print("\t".join(audit(line.rstrip("\n").split("\t"), language_profiles, stack_profiles)))
        except (RuntimeError, ValueError) as failure:
            print(f"{line.split(chr(9))[0]}\tERROR\t{failure}")


if __name__ == "__main__":
    main()
