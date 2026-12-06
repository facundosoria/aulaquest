"""Contract tests for report parsing and the fail-closed changed-source gate."""

from contextlib import redirect_stderr, redirect_stdout
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import changed_coverage as gate


class CoverageGateTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)

    def report(self, text):
        path = self.root / "report"
        path.write_text(text, encoding="utf-8")
        return path

    def test_jacoco_preserves_missed_executable_lines(self):
        path = self.report('<report><package name="p"><sourcefile name="A.java">'
                           '<line nr="2" ci="4"/><line nr="3" ci="0"/>'
                           '</sourcefile></package></report>')
        self.assertEqual(gate.read_report(path, "jacoco", self.root, "src/main/java"),
                         {"src/main/java/p/A.java": {2: True, 3: False}})

    def test_lcov_merges_records_and_supports_windows_paths(self):
        source = gate.normalized(self.root / "src" / "a.ts")
        path = self.report(f"SF:{source}\nDA:2,0\nDA:3,1,checksum\nend_of_record\n"
                           "SF:src/a.ts\nDA:2,1\nend_of_record\n")
        self.assertEqual(gate.read_report(path, "lcov", self.root, ""),
                         {"src/a.ts": {2: True, 3: True}})
        self.assertEqual(gate.normalized("src\\a.ts"), "src/a.ts")
        self.assertEqual(gate.relative_source("./src/a.ts", self.root), "src/a.ts")

    def test_python_report_includes_unexecuted_statements(self):
        path = self.report(json.dumps({"files": {"a.py": {
            "executed_lines": [1, 2], "missing_lines": [3]}}}))
        self.assertEqual(gate.read_report(path, "coveragepy", self.root, ""),
                         {"a.py": {1: True, 2: True, 3: False}})

    def test_invalid_reports_and_paths_fail(self):
        for text, kind in [("DA:1,2", "lcov"), ("SF:../outside\n", "lcov"),
                           ("SF:a.ts\nDA:0,1", "lcov"), ("{}", "coveragepy"),
                           ("<report/>", "jacoco")]:
            with self.subTest(kind=kind, text=text), self.assertRaises((ValueError, KeyError)):
                gate.read_report(self.report(text), kind, self.root, "")
        with self.assertRaises(ValueError):
            gate.relative_source(self.root.parent / "outside.ts", self.root)

    def test_thresholds_are_per_file_and_include_missing_sources(self):
        result = gate.evaluate({"a.ts": {1}, "b.ts": {1}, "c.ts": {1}, "d.ts": set(),
                                "notes.md": {1}},
                               {"a.ts": {1: True, 2: False}, "b.ts": {1: False}}, ["*.ts"], 90)
        self.assertFalse(result["passed"])
        self.assertEqual([item["path"] for item in result["files"]], ["a.ts", "b.ts", "c.ts"])
        self.assertEqual(result["files"][0]["changed_percent"], 100)
        self.assertEqual(result["files"][0]["file_percent"], 50)
        self.assertEqual(result["files"][1]["missing_changed_lines"], [1])
        self.assertEqual(result["files"][2]["error"], "missing_source_coverage")

    def test_exact_threshold_and_empty_executable_set(self):
        lines = {number: number != 10 for number in range(1, 11)}
        self.assertTrue(gate.evaluate({"a.py": set(lines)}, {"a.py": lines}, ["*.py"], 90)["passed"])
        self.assertTrue(gate.evaluate({"a.py": {1}}, {"a.py": {}}, ["*.py"], 90)["passed"])
        self.assertFalse(gate.evaluate({}, {}, ["*.py"], 90)["passed"])

    def test_source_scope_includes_arbitrarily_deep_package_paths(self):
        source = "src/main/java/ar/edu/utn/frc/tup/p4/example/A.java"
        self.assertTrue(gate.evaluate({source: {1}}, {source: {1: True}},
                                      ["src/main/java/**/*.java"], 90)["passed"])

    def test_real_git_diff_includes_committed_unstaged_and_untracked_changes(self):
        def run(*args):
            return gate.git(self.root, *args)

        run("init", "--quiet")
        path = self.root / "first.py"
        path.write_text("before\n", encoding="utf-8")
        run("add", "first.py")
        run("-c", "user.name=Coverage fixture", "-c", "user.email=fixture@example.invalid",
            "commit", "--quiet", "-m", "test: seed coverage fixture")
        base = run("rev-parse", "HEAD").strip()
        path.write_text("after\nextra\n", encoding="utf-8")
        untracked = self.root / "space name.py"
        untracked.write_text("new\n", encoding="utf-8")
        self.assertEqual(gate.changed_lines(self.root, base),
                         {"first.py": {1, 2}, "space name.py": {1}})

    def test_diff_includes_untracked_binary_and_all_hunks_without_deletions(self):
        (self.root / "new.py").write_text("first\nsecond\n", encoding="utf-8")
        (self.root / "binary").write_bytes(b"\xff\n")
        diff = ("+++ b/src/a.py\n@@ -1,0 +2,2 @@\n+x\n+y\n@@ -8 +10 @@\n+z\n"
                "@@ -20,1 +20,0 @@\n-old\n+++ /dev/null\n@@ -1 +0,0 @@\n-x\n")
        with patch.object(gate, "git", side_effect=[diff, "new.py\0binary\0missing\0"]):
            self.assertEqual(gate.changed_lines(self.root, "base"),
                             {"src/a.py": {2, 3, 10}, "new.py": {1, 2}, "binary": {1}})
        with patch.object(gate, "git", return_value="+++ b/a.py\n@@ invalid @@"), \
                self.assertRaises(ValueError):
            gate.changed_lines(self.root, "base")

    def test_git_wrapper_uses_explicit_root_and_checked_process(self):
        with patch.object(subprocess, "run") as run:
            run.return_value.stdout = "result"
            self.assertEqual(gate.git(self.root, "status"), "result")
            self.assertTrue(run.call_args.kwargs["check"])

    def arguments(self, path):
        return ["--repo", str(self.root), "--format", "coveragepy", "--report", str(path),
                "--include", "*.py"]

    def test_main_emits_result_file_and_success(self):
        path = self.report('{"files":{"a.py":{"executed_lines":[1],"missing_lines":[]}}}')
        output = self.root / "nested" / "result.json"
        with patch.object(gate, "changed_lines", return_value={"a.py": {1}}), \
                patch.object(gate, "git", return_value="known-sha\n"), redirect_stdout(io.StringIO()):
            self.assertEqual(gate.main(self.arguments(path) + ["--output", str(output)]), 0)
        self.assertTrue(json.loads(output.read_text())["passed"])

    def test_main_failure_missing_report_malformed_report_and_threshold(self):
        path = self.report('{"files":{"a.py":{"executed_lines":[],"missing_lines":[1]}}}')
        with patch.object(gate, "changed_lines", return_value={"a.py": {1}}), \
                patch.object(gate, "git", return_value="sha"), redirect_stdout(io.StringIO()):
            self.assertEqual(gate.main(self.arguments(path)), 1)
        with redirect_stderr(io.StringIO()):
            self.assertEqual(gate.main(self.arguments(self.root / "absent")), 2)
            self.assertEqual(gate.main(self.arguments(self.report("invalid"))), 2)
            with self.assertRaises(SystemExit):
                gate.main(self.arguments(path) + ["--minimum", "101"])


if __name__ == "__main__":
    unittest.main()
