# Practical attempt review preview

This local preview serves one corrected attempt with a criteria breakdown, technical feedback,
submission files, and a diff. All data is fictional and held in the mock process; no attempt is
written to a backend.

Run the mock server in PowerShell. `--sql-attempts` signs the demo student in by itself: the login
of the app now goes to the platform login, which this mock does not serve.

```powershell
$env:PRACTICAL_REVIEW_MOCK = '1'
$env:MOCK_SERVER_PORT = '8003'
node mock-server/server.mjs --sql-attempts
```

Run the frontend in a second PowerShell window:

```powershell
$env:MOCK_SERVER_PORT = '8003'
npx ng serve --host 127.0.0.1 --port 4300 --proxy-config proxy.conf.practical-mock.cjs
```

Do not sign in: open the scenario URL directly. If the app still sends you to the login, clear the
cookies of `127.0.0.1:4300`.

Then open a scenario (the review mock selects the data from the attempt id):

| Scenario                                            | URL                                                                                    |
| --------------------------------------------------- | -------------------------------------------------------------------------------------- |
| Approved, eight criteria and three XP boosts        | `http://127.0.0.1:4300/attempts/attempt-review-demo-passed-many-rubrics-boosts/review` |
| Approved (83/100), XP item x2; final award 80 XP    | `http://127.0.0.1:4300/attempts/attempt-review-demo-passed-boost-80/review`            |
| Approved (83/100), no item; final award 70 XP       | `http://127.0.0.1:4300/attempts/attempt-review-demo-passed-no-item-80/review`          |
| Approved (83/100), XP item x2; high award 10,000 XP | `http://127.0.0.1:4300/attempts/attempt-review-demo-high-xp/review`                    |
| Failed (45/100); the attempt cost a life            | `http://127.0.0.1:4300/attempts/attempt-review-demo-failed-life-lost/review`           |

Each URL changes only the mock attempt result. The mock confirms a life loss for the failed
attempt and no loss for the other scenarios through Motor's life-outcome endpoint.

The two approved examples have 70 XP before the boost. The boosted example adds 10 XP from the item and reaches 80/100 XP; the no-item example stays at 70/100.

The mock covers the existing read endpoints used by the student review route, including the AI-use
evaluation section at the bottom of the result details. That section shows a fictional score of
84/100 with five weighted criteria and their explanations. The request is made when the review
details are opened. Restarting the mock server resets its session. To disable the review data,
restart it without `PRACTICAL_REVIEW_MOCK=1`.

The high-XP scenario uses 8,000 XP across the three rubric rows and a 2,000 XP item boost, with a
10,000 XP maximum. It is intended to inspect the count-up and bar-fill animation at a much larger
scale; it changes only local mock data.

## XP breakdown expected from Motor

`GET /api/engine-challenge/attempts/{attemptId}/review` should include this optional block inside
`result`. `experience` is the final total after modifiers; `rows[].xp_awarded` is the base XP
credited to each rubric row before modifiers. `row_id` is `criterion-<criterion_id>` when rubric
criteria are shown, or `base` when the correction has no rubric breakdown.

```json
{
  "experience": 99,
  "experience_breakdown": {
    "total_awarded": 99,
    "rows": [
      { "row_id": "criterion-correctness", "xp_awarded": 44.2 },
      { "row_id": "criterion-design", "xp_awarded": 24.7 },
      { "row_id": "criterion-efficiency", "xp_awarded": 14.1 }
    ],
    "modifiers": [
      {
        "type": "ITEM_XP_BOOST",
        "effect": "BOOST_XP",
        "multiplier": 2,
        "bonus_xp": 16
      }
    ]
  }
}
```

The backend should omit `experience_breakdown` when it cannot provide an authoritative row
allocation. The invariant is `total_awarded = sum(rows.xp_awarded) + sum(modifiers.bonus_xp)`.
`total_awarded` must equal `result.experience`. The backend includes only the modifiers that apply
to the result (`AI_ADJUSTMENT`, `CAP`, and `ITEM_XP_BOOST`); `bonus_xp` is the signed, effective
delta after the base row XP was calculated.
