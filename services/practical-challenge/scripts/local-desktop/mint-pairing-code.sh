#!/usr/bin/env bash
# Creates a demo attempt and prints a fresh pairing code (valid ~5 min). Backend must run on :8094.
B=${BACKEND_URL:-http://127.0.0.1:8094}/api/practical-challenge
H=(-H "X-Principal-Type: user" -H "X-User-Id: d3300000-0000-4000-8000-0000000000a1" -H "X-User-Roles: STUDENT")
A=$(curl -sf -X POST "${H[@]}" "$B/demo/attempts" | python3 -c "import json,sys;print(json.load(sys.stdin)['id'])") || exit 1
curl -sf -X POST "${H[@]}" "$B/assessment/attempts/$A/pairing-codes"
echo
