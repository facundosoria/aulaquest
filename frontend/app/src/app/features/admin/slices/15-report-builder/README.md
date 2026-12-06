# Report builder — Data freshness presentation

The dynamic report builder (slice `15-report-builder`) shows, under every run, how fresh the
data behind it is and which metrics the engine cannot compute yet. This note records the
decisions around that presentation so future consumers of `ReportRunResponse.freshness` say
the same things in the same way.

## The single source of truth

All freshness wording and date shapes live in `data-access/freshness.ts` as pure functions:

- `humanDuration(minutes)` — "hace 5 min", "hace 2 h", "hace 3 días", "sin eventos".
- `formatCutoff(asOf, formatter?)` — the cut-off instant in the active regional date-time format,
  with the platform default as a fallback for pure callers.
- `buildFreshnessNotice(freshness, unavailableLabels)` — the one callout of a run.

The result component supplies the central regional formatter, so the template has no local date
mask while other
screens invented their own wording. There is now a single place that decides both.

## Rules enforced here

1. **Only one freshness callout per run.** The stale warning and the "métricas sin datos"
   callout used to overlap. `buildFreshnessNotice` merges cut-off, late sources and unavailable
   metrics into one coherent callout with a title that matches the most severe condition.
2. **At most three warnings are fair for real data**, but the module keeps the threshold copy
   exactly one sentence: "Alguna fuente superó los N minutos sin novedades."
3. **Granularity**: minutes below 60 keep their own unit; from 60 up they round to whole hours;
   from 24 h up to whole days. `null`/broken durations read as "sin eventos".
4. **The cut-off is always the same shape** — no per-slice `date` masks.

## Open/closed

`report-results.component.ts` only renders the output of `buildFreshnessNotice`; it knows
nothing about units, thresholds or date masks. Adding a new warning (or a new source status)
means extending `data-access/freshness.ts` and its spec — not touching the screen.

## Tests

`data-access/freshness.spec.ts` covers every boundary of the pure functions (hours/days
rounding, broken instants, empty sources, every notice branch). `report-results.component.spec.ts`
covers the rendering: no callout when everything is fresh, one consolidated callout when stale,
and separate messages for "no source published" and "metrics pending". A run whose freshness was
not reported shows no freshness notice at all (there is no "not reported" message).
