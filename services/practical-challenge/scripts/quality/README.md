# Verify coverage of authored code

The local gate requires **at least 90% line coverage per changed production file and
on its changed executable lines**. It reads reports; it does not replace the repository's
normal verification or prove browser, database, load, or Grafana integration.

Run tests first, then consume the corresponding report against the recorded base SHA.
Include **every** authored production scope. Missing source coverage fails rather than
silently removing untested files from the denominator. An empty selection also fails.
Selectors use case-sensitive `fnmatch` patterns over repository-relative paths; wildcards
can cross directory separators, so deep Java packages remain in the selection.

```powershell
mvn -B verify
python scripts/quality/changed_coverage.py --repo . --format jacoco `
  --report target/site/jacoco/jacoco.xml --include 'src/main/java/**/*.java' `
  --output target/changed-coverage.json
```

For frontend coverage, use the same script with `--format lcov`, the frontend repository
as `--repo`, its LCOV file as `--report`, and explicit production `.ts` source globs
without `.spec.ts` files. A green unit-test run without an instrumented report is **not**
coverage evidence. Do not alter protected package manifests or CI to bypass approval.

For Python tooling, use an isolated environment with `coverage==7.16.2`:

```powershell
python -m coverage run --branch --include='scripts/quality/changed_coverage.py' `
  -m unittest discover -s scripts/quality -p 'test_*.py'
python -m coverage report --show-missing --fail-under=90
```

Keep coverage data, JSON and HTML reports under
the ignored `target/` directory. Reports include the base and HEAD identities; the
working tree can contain staged, unstaged and untracked additions. Re-run tests and
the gate after any source change. A report must come from that same tested tree;
the gate cannot establish report authenticity or freshness on its own.
