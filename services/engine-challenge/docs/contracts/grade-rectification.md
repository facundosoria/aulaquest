# Grade Rectification Event Contract (`CHALLENGE_GRADE_RECTIFIED` v1)

This contract defines the inbound Kafka event `CHALLENGE_GRADE_RECTIFIED` (`event_version: 1`) consumed by `engine-challenge` (Motor) from `tpi-practical-challenge` (Prácticos, el equipo del módulo) and `tpi-theoretical-challenge` (Teóricos, el equipo del módulo).

It extends the base v1 payload additively with optional `criteria` and `required_minimums_met` fields for `PRACTICAL` attempts so professors can rectify individual rubric criteria or correction-engine dimensions.

> [!NOTE]
> Outbound `CHALLENGE_RESULT_RECTIFIED` events produced by Motor toward Accounting and Roadmap are **not** modified by this contract; they continue to echo the original attempt `required_minimums_met` and `target_coins` / `target_experience` semantics documented in [docs/reference/grade-rectification.md](../reference/grade-rectification.md).
> Platform and live-broker verification has not been executed yet; this document reflects the agreed contract and Motor's local implementation.

## Channel

| Property | Value |
|---|---|
| Topic | `challenges.events` |
| Format | Plain JSON (`StringSerializer`), snake_case wire naming |
| `event_type` | `CHALLENGE_GRADE_RECTIFIED` |
| `event_version` | `1` |
| Delivery | At-least-once; Motor deduplicates by `event_id` and `(attempt_id, source, grade_revision)` |

## Envelope fields

| Field | Type | Required | Description |
|---|---|---|---|
| `event_id` | UUID string | Yes | Unique event identifier |
| `event_type` | string | Yes | Must be `CHALLENGE_GRADE_RECTIFIED` |
| `event_version` | integer | Yes | Must be `1` |
| `timestamp` | ISO-8601 UTC string | Yes | Event emission timestamp |
| `producer` | string | Yes | Registered Desafíos teóricos (`THEORETICAL`, e.g., `tema-04-theoretical-challenge-service`) or Desafíos prácticos (`PRACTICAL`, e.g., `tema-05-practical-challenge-service`) producer name |
| `organization_id` | UUID string | Yes | Organization UUID required in the inbound envelope (`EventOrganizationGuard.organizationOf`; the listener does not fall back to a header) |
| `payload` | object | Yes | Event payload described below |

## Payload fields (base v1)

| Field | Type | Required | Description |
|---|---|---|---|
| `attempt_id` | UUID string | Yes | Motor attempt identifier |
| `grade_revision` | integer | Yes | Academic revision number (`>= 2`; revision `1` is `CHALLENGE_CORRECTED`) |
| `previous_quality` | number | Yes | Source quality replaced by this revision (`0..100`, at most 2 decimals) |
| `quality` | number | Yes | New source quality (`0..100`, at most 2 decimals) |
| `audit_id` | UUID string | Yes | Unique audit identifier per attempt and source |
| `reason` | string | Yes | Non-blank justification for the rectification |
| `performed_by_user_id` | string | Yes | Non-blank actor identifier (kept as text, not forced to UUID) |
| `rectified_at` | ISO-8601 UTC string | Yes | Timestamp when the source confirmed the revision |
| `minimums_waived` | boolean | No | Optional waiver of failed required minimums (defaults to `false`; non-boolean JSON types are rejected) |

Extra producer-specific fields such as `correction_id` are ignored.

## Additive payload fields (`PRACTICAL` origin only)

| Field | Type | Required | Description |
|---|---|---|---|
| `required_minimums_met` | boolean | No (nullable) | Whether the revision satisfies all required minimums. When `CRITERION` rows include at least one applicable `minimum`, Motor always recalculates it from the rows even if omitted (`null`), and an omitted flag is not treated as a mismatch. Ignored with `WARN` `GRADE_RECTIFICATION_MINIMUMS_WITHOUT_CRITERIA_IGNORED` when sent without `criteria`, and with `WARN` `GRADE_RECTIFICATION_DIMENSION_MINIMUMS_IGNORED` when all rows are `DIMENSION`. |
| `criteria` | array of objects | No (nullable) | Complete breakdown of **all** criteria or dimensions for this revision (not a partial diff). Must be non-empty when present, and all entries must share the same `kind`. |

### `criteria[]` entry fields

| Field | Type | Required | Description |
|---|---|---|---|
| `kind` | string | No | Entry discriminator: `CRITERION` (default when omitted or `null`) or `DIMENSION`. Mixing kinds in the same `criteria` array is rejected as `CONFLICT`. |
| `criterion_id` | string | Yes | Non-blank identifier, max 100 chars, unique within `criteria`. When `kind = DIMENSION`, must be one of: `CORRECTNESS`, `STYLE`, `COMPLEXITY`, `PERFORMANCE`, `CUSTOM_CRITERIA`. |
| `label` | string | No (nullable) | Human-readable label. |
| `weight` | number | Yes | Configured percentage weight (`0 <= weight <= 100`). |
| `effective_weight` | number | No (nullable) | Redistributed percentage weight applied to the grade (`0 <= effective_weight <= 100`). When omitted or `null` for `CRITERION`, Motor uses `weight`. |
| `score` | number | Yes | Percentage score (`0 <= score <= 100`). |
| `contribution` | number | Yes | Weighted contribution reported by the source (`contribution >= 0`). |
| `minimum` | number | No (nullable) | Minimum required score for a `CRITERION` (`0 <= minimum <= 100`), if configured. Must be `null` or omitted for `DIMENSION` entries; does not impose a veto or get exposed as a dimension minimum. |
| `minimum_met` | boolean | No (nullable) | Whether the `CRITERION` reached its minimum. Must be `null` or omitted for `DIMENSION` entries; does not impose a veto or get exposed as a dimension minimum. |
| `not_applicable` | boolean | No | Whether the entry is excluded from the grade (defaults to `false` when omitted or `null`). |
| `capped` | boolean | No (nullable) | **Allowed only when `kind = DIMENSION`** (`null` or omitted for `CRITERION`). `true` when the dimension was zeroed by the correctness threshold cap. |
| `source` | string | No (nullable) | Evaluation source (`DETERMINISTIC`, `NON_DETERMINISTIC`). Unknown or blank values are stored as `null` without failing. |

## Origin, validation, and source-of-truth rules

### Origin rules

- **`PRACTICAL` origin:** `criteria` and `required_minimums_met` are parsed and validated.
- **`THEORETICAL` (or any non-practical) origin:** `criteria` and `required_minimums_met` are ignored even if malformed, and Motor logs `GRADE_RECTIFICATION_NEW_FIELDS_IGNORED` (`WARN`).

### Validation and error handling

- **Invalid base fields** (missing/malformed `attempt_id`, `grade_revision < 2`, `quality` or `previous_quality` out of `0..100` or > 2 decimals, invalid `rectified_at`, non-boolean `minimums_waived`, etc.) preserve legacy behavior: the listener throws and the record is routed to `challenges.events.DLT`.
- **Shape or range errors in `criteria` or `required_minimums_met`** on a `PRACTICAL` event (e.g., non-array or empty `criteria`, mixed `kind`s, duplicate `criterion_id`, invalid `kind`, unknown dimension ID, `capped` set on a `CRITERION`, `weight`/`effective_weight`/`score`/`minimum` outside `0..100`, `contribution < 0`, missing `weight`/`score`/`contribution`) do **not** go to DLT. The shared validator `RectifiedCriterion.validateAll` enforces these invariants, and Motor persists the revision in `attempt_grade_revision` with `application_status = CONFLICT` and a clear `conflict_reason` prefixed with `invalid-criteria: `.
- **Manual/mixed practical attempts:** `PRACTICAL` attempts whose pinned version has `grading_mode` `MANUAL` or `MIXED` continue to be marked `CONFLICT` (`manual-grade`).

### Source of truth and discrepancy handling

1. **Motor recalculates `quality` from `criteria`:**
   - For `CRITERION` rows: `SUM(score * applied_weight / 100)` where `applied_weight = effective_weight` (or `weight` when `effective_weight` is `null`), contributing `0` when `not_applicable = true`, rounded `HALF_UP` to 2 decimal places **once** at the end.
   - For `DIMENSION` rows: `SUM(contribution)` rounded `HALF_UP` to 2 decimal places **once** at the end. Motor does not recompute the correctness threshold cap or largest-remainder redistribution; it verifies the sum of the reported contributions.
2. **Challenge settings apply afterward:** late penalty, `ChallengeSettings.scoreRounding`, and `thresholdInclusive` are applied on top of Motor's `quality` exactly as in any other correction.
3. **Minimums and inheritance:**
   - **Criterion-based calculation:** whenever a revision has `CRITERION` rows and at least one applicable `CRITERION` has a non-null `minimum`, Motor always recalculates `required_minimums_met` (`false` if any applicable `CRITERION` row with a non-null `minimum` has `score < minimum`, `true` otherwise), even when the source omitted `required_minimums_met`.
   - **Revisions without `criteria` (global):** inherit all three (`required_minimums_met`, XP `shares`, and `dimensions`) from the previous applied baseline.
   - **Revisions with `criteria` where calculated `required_minimums_met` is `null` (`CRITERION` with no applicable `minimum`, or `DIMENSION`):** always **replace** XP `shares` and the `dimensions` marker with their own breakdown snapshot, and **only** inherit the `required_minimums_met` override from the previous applied baseline.
   - **Original baseline and waiver:** only the absence of any criterion-based minimum override across the entire applied history keeps the original attempt's `required_minimums_met` in effect. `minimums_waived: true` always belongs only to the revision that carries it (never inherited) and overrides failed minimums.
   - Note for `CRITERION` rows: the `minimum_met` value used and exposed by Motor is derived from `score` and `minimum` (`score >= minimum`), not necessarily the boolean reported by the source.
4. **Discrepancies (`source_mismatch`):** if Motor's recalculated `quality` differs from the source `quality`, or if the source sent a non-null `required_minimums_met` alongside `CRITERION` rows with an applicable minimum and it differs from Motor's recalculated `required_minimums_met`, Motor still applies its own calculated values and marks the revision `APPLIED` (not `CONFLICT`) with:
   - `source_mismatch = true`
   - `source_quality` stored only when `quality` differed, and `source_minimums_met` stored only when `required_minimums_met` differed (preserving only the value(s) that diverged, not always both)
   - `WARN` log `GRADE_RECTIFICATION_SOURCE_MISMATCH` and Micrometer counter `grade.rectification.source_mismatch` incremented **only on `APPLIED` paths** (stored `CONFLICT` records may retain differences without emitting that counter or `WARN`)
5. **Idempotency and replay:** `sameContent` compares the normalized decimal breakdown without scale or order sensitivity (`BigDecimal.compareTo == 0`, matched by `criterion_id`), and preserves a `null` source `required_minimums_met` snapshot as `null` for idempotency. A `source_mismatch` does not break event replay or the `previous_quality` check of the following revision, because Motor compares against the original source values.

## Examples

### Example 1: `PRACTICAL` rectification by rubric criteria

```json
{
  "event_id": "9f8c2a10-4b3d-4e7a-9c12-1a2b3c4d5e6f",
  "event_type": "CHALLENGE_GRADE_RECTIFIED",
  "event_version": 1,
  "timestamp": "2026-11-18T12:00:00Z",
  "producer": "tema-05-practical-challenge-service",
  "organization_id": "00000000-0000-4000-8000-000000000001",
  "payload": {
    "attempt_id": "e1582fc8-12c8-4770-bc56-02f4a13d7821",
    "grade_revision": 2,
    "previous_quality": 55.00,
    "quality": 68.00,
    "audit_id": "2c4e6a80-1122-4334-8556-778899aabbcc",
    "reason": "Edge case in requirement 2 was properly handled.",
    "performed_by_user_id": "prof-42",
    "rectified_at": "2026-11-18T11:59:55Z",
    "minimums_waived": false,
    "required_minimums_met": true,
    "criteria": [
      {
        "kind": "CRITERION",
        "criterion_id": "req-2-edge-cases",
        "label": "Requirement 2 edge cases",
        "weight": 60.0,
        "effective_weight": 60.0,
        "score": 80.0,
        "contribution": 48.0,
        "minimum": 60.0,
        "minimum_met": true,
        "not_applicable": false,
        "source": "NON_DETERMINISTIC"
      },
      {
        "kind": "CRITERION",
        "criterion_id": "unit-tests",
        "label": "Automated unit tests",
        "weight": 40.0,
        "effective_weight": 40.0,
        "score": 50.0,
        "contribution": 20.0,
        "minimum": 50.0,
        "minimum_met": true,
        "not_applicable": false,
        "source": "DETERMINISTIC"
      }
    ]
  }
}
```

### Example 2: `PRACTICAL` rectification by dimensions (with correctness cap applied)

```json
{
  "event_id": "a1b2c3d4-5e6f-4789-9abc-def012345678",
  "event_type": "CHALLENGE_GRADE_RECTIFIED",
  "event_version": 1,
  "timestamp": "2026-11-18T12:15:00Z",
  "producer": "tema-05-practical-challenge-service",
  "organization_id": "00000000-0000-4000-8000-000000000001",
  "payload": {
    "attempt_id": "7d6e5f4a-3b2c-41d0-9e8f-0123456789ab",
    "grade_revision": 2,
    "previous_quality": 72.00,
    "quality": 20.00,
    "audit_id": "3d5f7b91-2233-4455-8667-8899aabbccdd",
    "reason": "Correctness fell below the rubric threshold; other dimensions are capped at 0.",
    "performed_by_user_id": "prof-42",
    "rectified_at": "2026-11-18T12:14:50Z",
    "minimums_waived": false,
    "criteria": [
      {
        "kind": "DIMENSION",
        "criterion_id": "CORRECTNESS",
        "label": "Correctness",
        "weight": 50.0,
        "effective_weight": 50.0,
        "score": 40.0,
        "contribution": 20.0,
        "not_applicable": false,
        "capped": false,
        "source": "NON_DETERMINISTIC"
      },
      {
        "kind": "DIMENSION",
        "criterion_id": "STYLE",
        "label": "Style",
        "weight": 30.0,
        "effective_weight": 30.0,
        "score": 90.0,
        "contribution": 0.0,
        "not_applicable": false,
        "capped": true,
        "source": "DETERMINISTIC"
      },
      {
        "kind": "DIMENSION",
        "criterion_id": "COMPLEXITY",
        "label": "Complexity",
        "weight": 20.0,
        "effective_weight": 20.0,
        "score": 80.0,
        "contribution": 0.0,
        "not_applicable": false,
        "capped": true,
        "source": "DETERMINISTIC"
      }
    ]
  }
}
```

## Motor API response (`rectification.required_minimums_met`)

The inbound `required_minimums_met` payload field does not replace the API view field: Motor's attempt result and history responses (`AttemptResultResponse` and `AttemptDetailResponse`) expose `rectification.required_minimums_met` as a nullable boolean on `AttemptRectificationSummaryResponse`:

- **Effective folded value:** `rectification.required_minimums_met` is derived by folding all `APPLIED` revisions in `source_revision` order with `GradeRevisionCalculation.calculate(rows)`: it is `true` or `false` when at least one `APPLIED` revision introduced a criterion-based minimum override (and is never cleared back to `null` just because its boolean value matches the original attempt), and `null` when no revision is `APPLIED` or no `APPLIED` revision introduced a minimum override (meaning the original attempt's `required_minimums_met` still governs). `PENDING`, `CONFLICT`, and `SUPERSEDED` revisions never introduce an override.
- **Distinction from original `required_minimums_met`:** root `required_minimums_met` in `AttemptResultResponse` continues to echo the immutable original attempt value (`attempt.required_minimums_met`), whereas `rectification.required_minimums_met` reflects the effective revision-derived minimum compliance.
- **Breakdown vs. inherited minimums:** `rectification.criteria` continues to reflect only the last `APPLIED` revision's breakdown. When the last `APPLIED` revision is global (carries no `criteria`), `rectification.criteria` is `[]` while `rectification.required_minimums_met` can still carry the inherited non-null override from an earlier `APPLIED` criterion revision.

### Minimal response excerpt (original `false`, rectified `true` after a global follow-up revision)

```json
{
  "required_minimums_met": false,
  "rectification": {
    "result_revision": 3,
    "source": "PRACTICAL",
    "source_revision": 3,
    "source_quality": 85.00,
    "rectified_at": "2026-11-18T12:20:00Z",
    "criteria": [],
    "status": "APPLIED",
    "required_minimums_met": true
  }
}
```
