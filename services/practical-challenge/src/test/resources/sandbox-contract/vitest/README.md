# Vitest grading-job fixtures

Derived on 2026-10-24 from tpi-sandbox develop after PR #639.
Source: grader-agent/src/test/resources/vitest/{junit-mixed.xml,envelope-mixed.txt,envelope-syntax-error.txt,envelope-no-test-files.txt,envelope-broken-import.txt}.
These are el equipo del módulo projections of the documented grading-job contract, not captured HTTP responses.
mixed.json preserves the seven XML case names and outcomes (5 passed, 1 failed, 1 skipped).
The other projections follow contract 10 section 4.2; empty-report follows the correction in PR #643:
missing and empty reports both mean INFRA_ERROR results_missing. Sandbox owns envelope/XML normalization.
