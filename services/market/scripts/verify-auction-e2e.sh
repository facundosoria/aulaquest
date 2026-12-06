#!/usr/bin/env bash
# =============================================================================
# US-8397 / Task-11467: E2E MATRIX of the auction acceptance criteria against the real stack
# (tpi-market + Kafka + REAL tpi-accounting + PostgreSQL + MySQL). Gateway and Cursos are the
# TEST-ONLY .compose/platform-stub (declared as SIMULATED in the evidence).
#
# Scenarios (E2E_SCENARIOS="DESERTED,VISIBLE,..." or "all"; default all):
#   DESERTED     existing scenario (scripts/verify-auction-deserted-e2e.sh, run against this same stack)
#   VISIBLE      two bidders, an improvement, accelerated expiry, winner, ONE debit, ONE item, loser released
#   FINAL        VISIBLE with final blind minutes
#   BLIND        blind mode, same invariants
#   TIE          tie per DEC-014: one persisted draw, repeated job sweeps do not redraw
#   WITHDRAW     withdrawal (#8413): released, cannot re-bid
#   CANCEL       cancellation by the professor with bids
#   ARCHIVED     cohort archived while the auction is open
#   UNENROLLED   student unenrolled while the auction is open
#   DUPLICATES   duplicated HTTP bid with the same idempotency key
#   CONCURRENCY  two market instances sweeping the same expired auctions
#   RESTART      market killed after the charge and before the item credit
#   ACCT_DOWN    Accounting stopped and started while bids and a closing are in flight
#   ITEM_REPLY_LOST  opt-in: suppress the first item reply, restart Market, recover by retry (#8419)
#
# Expiry is accelerated ONLY with the documented test-only SQL (the API 60 min minimum is never relaxed).
# Exit code: 0 when every check passes, 1 otherwise. Runbook: .compose/README-auction-e2e.md.
# =============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
COMPOSE_FILES=(-f "${REPO_DIR}/.compose/docker-compose.accounting.yml" -f "${REPO_DIR}/.compose/docker-compose.auction-e2e.yml")
MAIN_CHECKOUT="$(cd "$(git -C "${REPO_DIR}" rev-parse --path-format=absolute --git-common-dir)/.." && pwd)"
ACCOUNTING_DIR="${ACCOUNTING_DIR:-${REPO_DIR}/../tpi-accounting}"
if [ ! -d "${ACCOUNTING_DIR}" ] && [ -d "${MAIN_CHECKOUT}/../tpi-accounting" ]; then
    ACCOUNTING_DIR="${MAIN_CHECKOUT}/../tpi-accounting"
fi
MARKET_IMAGE="${MARKET_IMAGE:-tpi-market:latest}"
ACCOUNTING_IMAGE="${ACCOUNTING_IMAGE:-tpi-accounting:latest}"
EXPECTED_MARKET_REVISION="${E2E_EXPECT_MARKET_REVISION:-}"
EXPECTED_ACCOUNTING_REVISION="${E2E_EXPECT_ACCOUNTING_REVISION:-}"
CLEANUP_VOLUMES="${CLEANUP_VOLUMES:-true}"
RESET_VOLUMES="${E2E_RESET_VOLUMES:-${CLEANUP_VOLUMES}}"
CURL_CONNECT_TIMEOUT="${E2E_CURL_CONNECT_TIMEOUT:-3}"
CURL_MAX_TIME="${E2E_CURL_MAX_TIME:-15}"
OP_TIMEOUT="${E2E_OP_TIMEOUT:-30}"
UP_TIMEOUT="${E2E_UP_TIMEOUT:-600}"
DOWN_TIMEOUT="${E2E_DOWN_TIMEOUT:-180}"
WAIT_KAFKA_SECONDS="${E2E_WAIT_KAFKA_SECONDS:-120}"
WAIT_ACCOUNTING_SECONDS="${E2E_WAIT_ACCOUNTING_SECONDS:-180}"
WAIT_SEED_SECONDS="${E2E_WAIT_SEED_SECONDS:-90}"
WAIT_MARKET_SECONDS="${E2E_WAIT_MARKET_SECONDS:-240}"
SETTLE_TIMEOUT_SECONDS="${E2E_SETTLE_TIMEOUT_SECONDS:-120}"
BID_TIMEOUT_SECONDS="${E2E_BID_TIMEOUT_SECONDS:-45}"
PROFESSOR_ID="${E2E_PROFESSOR_ID:-e2e-professor-1}"
TEMPLATE_ID="${E2E_TEMPLATE_ID:-tpl-shield-base}"
CLOSURE_INTERVAL_MS="${E2E_CLOSURE_INTERVAL_MS:-2000}"
SCENARIOS="${E2E_SCENARIOS:-all}"
# E2E_SKIP_STACK=true: debugging aid, use the stack that is already running and leave it running.
SKIP_STACK="${E2E_SKIP_STACK:-false}"
STACK_STARTED=false
MARKET_URL="${MARKET_URL:-http://localhost:8084}"
MARKET_MGMT_URL="${MARKET_MGMT_URL:-http://localhost:8085}"
MARKET2_URL="${MARKET2_URL:-http://localhost:8094}"
MARKET2_MGMT_URL="${MARKET2_MGMT_URL:-http://localhost:8095}"
ACCOUNTING_URL="${ACCOUNTING_URL:-http://localhost:8090}"
ACCOUNTING_MGMT_URL="${ACCOUNTING_MGMT_URL:-http://localhost:8091}"
RUN_DATE="$(date -u +%Y%m%d)"
EVIDENCE_FILE="${EVIDENCE_FILE:-${REPO_DIR}/docs/e2e/us-8397-11467-matrix-${RUN_DATE}.md}"
INITIAL_BALANCE="1000.00"
SEED_USER="u0000000-0000-0000-0000-000000000001"
C_MARKET="accounting-e2e-market"
C_MARKET2="accounting-e2e-market-2"
C_ACCOUNTING="accounting-e2e-accounting"
C_PG="accounting-e2e-postgres"
C_MYSQL="accounting-e2e-mysql"

export MARKET_IMAGE ACCOUNTING_IMAGE E2E_PROFESSOR_ID="${PROFESSOR_ID}" E2E_CLOSURE_INTERVAL_MS="${CLOSURE_INTERVAL_MS}"

if [ -z "${DOCKER_HOST:-}" ] && [ -S "/run/user/$(id -u)/podman/podman.sock" ]; then
    export DOCKER_HOST="unix:///run/user/$(id -u)/podman/podman.sock"
fi
CONTAINER_CLI="${CONTAINER_CLI:-}"
if [ -z "${CONTAINER_CLI}" ]; then
    if command -v docker >/dev/null 2>&1; then CONTAINER_CLI="docker"
    elif command -v podman >/dev/null 2>&1; then CONTAINER_CLI="podman"
    else echo "ERROR: neither docker nor podman found in PATH." >&2; exit 1; fi
fi
COMPOSE_CMD="${COMPOSE_CMD:-}"
if [ -z "${COMPOSE_CMD}" ]; then
    if command -v docker >/dev/null 2>&1 && docker compose version >/dev/null 2>&1; then COMPOSE_CMD="docker compose"
    elif command -v docker-compose >/dev/null 2>&1; then COMPOSE_CMD="docker-compose"
    elif command -v podman-compose >/dev/null 2>&1; then COMPOSE_CMD="podman-compose"
    else echo "ERROR: no compose tool found in PATH." >&2; exit 1; fi
fi
for tool in curl jq git sed awk timeout; do
    command -v "${tool}" >/dev/null 2>&1 || { echo "ERROR: ${tool} is required." >&2; exit 1; }
done

# ---------------------------------------------------------------------------------------------
# Time-bounded helpers (same contract as the deserted script)
# ---------------------------------------------------------------------------------------------
DEADLINE_AT=""
capped() {
    local limit="$1" left
    if [ -n "${DEADLINE_AT}" ]; then
        left=$((DEADLINE_AT - SECONDS))
        [ "${left}" -ge 1 ] || left=1
        [ "${left}" -lt "${limit}" ] && limit="${left}"
    fi
    echo "${limit}"
}
http() { curl --connect-timeout "$(capped "${CURL_CONNECT_TIMEOUT}")" --max-time "$(capped "${CURL_MAX_TIME}")" "$@"; }
# shellcheck disable=SC2086 # COMPOSE_CMD may hold two words ("docker compose")
compose() {
    local limit="${OP_TIMEOUT}"
    local operation="${1:-}"
    if [ "${operation}" = "--profile" ]; then operation="${3:-}"; fi
    case "${operation}" in
        up|start|restart|stop) limit="${UP_TIMEOUT}" ;;
        down) limit="${DOWN_TIMEOUT}" ;;
    esac
    timeout "${limit}" ${COMPOSE_CMD} "${COMPOSE_FILES[@]}" "$@" | sed 's/\x1b\[[0-9;]*m//g'
}
# Direct container access (faster than compose exec; used by polling loops).
pg() { timeout "${OP_TIMEOUT}" "${CONTAINER_CLI}" exec "${C_PG}" psql -U market_user -d market_db -At -c "$1"; }
my() { timeout "${OP_TIMEOUT}" "${CONTAINER_CLI}" exec "${C_MYSQL}" mysql -N -s -u accounting -paccounting accounting -e "$1" 2>/dev/null; }
kafka_sh() { local tool="$1"; shift; compose exec -T kafka "/opt/kafka/bin/${tool}" --bootstrap-server localhost:9092 "$@"; }

EVIDENCE_BODY="$(mktemp)"
CHECK_LINES="$(mktemp)"
STARTED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
SUMMARY_WRITTEN=0
CURRENT_SCN="SETUP"
ts() { date -u +%Y-%m-%dT%H:%M:%SZ; }
say() { echo "$*"; }
note() { printf '%s\n' "$*" >> "${EVIDENCE_BODY}"; }
fence() { note '```'"$1"; note "$2"; note '```'; }
pretty() { echo "$1" | jq . 2>/dev/null || echo "$1"; }

# check <name> <PASS|FAIL|INFO> <detail>: appended to a file so subshell scenarios still count.
check() {
    local name="$1" result="$2" detail="${3//|/\\|}"
    printf '| %s | %s | %s | %s |\n' "${CURRENT_SCN}" "${name}" "${result}" "${detail}" >> "${CHECK_LINES}"
    say "    [${result}] ${name} - ${3}"
}
expect_eq() { if [ "$2" = "$3" ]; then check "$1" PASS "expected '$2', got '$3'"; else check "$1" FAIL "expected '$2', got '$3'"; fi; }
# Money is a numeric contract: JSON 40 and 40.00 represent the same amount.
expect_numeric_eq() {
    if jq -ne --arg expected "$2" --arg actual "$3" '($expected | tonumber) == ($actual | tonumber)' >/dev/null 2>&1; then
        check "$1" PASS "expected $2, got $3"
    else
        check "$1" FAIL "expected $2, got $3"
    fi
}
expect_match() { if [[ "$3" =~ $2 ]]; then check "$1" PASS "'$3' matches /$2/"; else check "$1" FAIL "'$3' does not match /$2/"; fi; }
failed_count() { awk -F'|' '$4 ~ /^[[:space:]]*FAIL[[:space:]]*$/' "${CHECK_LINES}" | wc -l | tr -d ' '; }

# Product bugs and cross-team findings are recorded in the evidence AND counted as a visible line in the summary.
FINDINGS_FILE="$(mktemp)"
finding() { printf '%s\t%s\n' "${CURRENT_SCN}" "$1" >> "${FINDINGS_FILE}"; check "FINDING" INFO "$1"; }

write_evidence() {
    local tmp="${EVIDENCE_FILE}.tmp" verdict="PASS"
    mkdir -p "$(dirname "${EVIDENCE_FILE}")" || return 1
    [ "$(failed_count)" -eq 0 ] || verdict="FAIL"
    {
        echo "# E2E evidence: auction acceptance matrix (US-8397 / Task-11467)"
        echo ""
        echo "- **Run started (UTC)**: ${STARTED_AT}"
        echo "- **Run finished (UTC)**: $(ts)"
        echo "- **Verdict**: ${verdict}"
        echo "- **Scenarios requested**: ${SCENARIOS}"
        echo "- **Script**: \`scripts/verify-auction-e2e.sh\` (runbook: \`.compose/README-auction-e2e.md\`)"
        echo ""
        echo "## Summary of checks"
        echo ""
        echo "| Scenario | Check | Result | Detail |"
        echo "|---|---|:---:|---|"
        cat "${CHECK_LINES}"
        echo ""
        if [ -s "${FINDINGS_FILE}" ]; then
            echo "## Findings (product bugs and cross-team observations)"
            echo ""
            awk -F'\t' '{printf "- **%s**: %s\n", $1, $2}' "${FINDINGS_FILE}"
            echo ""
        fi
        cat "${EVIDENCE_BODY}"
    } > "${tmp}" || { rm -f "${tmp}"; return 1; }
    mv "${tmp}" "${EVIDENCE_FILE}" || return 1
}

finish() {
    local code=$?
    set +e
    if [ "${SUMMARY_WRITTEN}" -eq 0 ]; then
        SUMMARY_WRITTEN=1
        if [ "${code}" -ne 0 ] && [ "$(failed_count)" -eq 0 ]; then
            CURRENT_SCN="SETUP"; check "script aborted before completing the matrix" FAIL "exit code ${code}"
        fi
        write_evidence || { say "ERROR: could not write the evidence file ${EVIDENCE_FILE}." >&2; code=1; }
    fi
    say ""
    if [ "${STACK_STARTED}" = "true" ] || [ "${SKIP_STACK}" = "true" ]; then
        timeout "${OP_TIMEOUT}" "${CONTAINER_CLI}" unpause "${C_ACCOUNTING}" >/dev/null 2>&1
    fi
    if [ "${STACK_STARTED}" = "false" ] && [ "${SKIP_STACK}" != "true" ]; then
        say "==> [CLEANUP] No stack was started; existing containers are untouched."
    elif [ "${SKIP_STACK}" = "true" ]; then
        say "==> [CLEANUP] E2E_SKIP_STACK=true: the stack is left running."
    else
        say "==> [CLEANUP] Stopping the stack..."
        if [ "${CLEANUP_VOLUMES}" = "true" ]; then
            compose --profile second-market down -v --remove-orphans >/dev/null 2>&1 || { say "ERROR: stack cleanup failed." >&2; code=1; }
        else
            compose --profile second-market down --remove-orphans >/dev/null 2>&1 || { say "ERROR: stack cleanup failed." >&2; code=1; }
        fi
        say "==> [CLEANUP] Done (volumes removed: ${CLEANUP_VOLUMES})."
    fi
    say ""
    say "========================================================================"
    say "Scenario results"
    awk -F' [|] ' '{n[$1]++; if ($3=="FAIL") f[$1]++} END {for (s in n) printf "  %-12s %s (%d checks, %d failed)\n", s, (f[s]>0 ? "FAIL" : "PASS"), n[s], f[s]}' \
        <(sed 's/^| //' "${CHECK_LINES}") | sort
    local failed
    failed="$(failed_count)"
    rm -f "${EVIDENCE_BODY}" "${CHECK_LINES}" "${FINDINGS_FILE}"
    if [ "${code}" -eq 0 ] && [ "${failed}" -eq 0 ]; then
        say "RESULT: PASS - auction matrix. Evidence: ${EVIDENCE_FILE}"
        say "========================================================================"
        exit 0
    fi
    say "RESULT: FAIL - see the [FAIL] lines above. Evidence: ${EVIDENCE_FILE}"
    say "========================================================================"
    exit 1
}
trap finish EXIT

wait_for() { # wait_for <label> <deadline-seconds> <command...>
    local label="$1" budget="$2" left
    shift 2
    DEADLINE_AT=$((SECONDS + budget))
    while [ "${SECONDS}" -lt "${DEADLINE_AT}" ]; do
        if "$@" >/dev/null 2>&1; then DEADLINE_AT=""; say "    ${label}: ready"; return 0; fi
        left=$((DEADLINE_AT - SECONDS))
        [ "${left}" -gt 0 ] || break
        sleep "$([ "${left}" -lt 2 ] && echo "${left}" || echo 2)"
    done
    DEADLINE_AT=""
    say "ERROR: ${label} was not ready within ${budget} s." >&2
    return 1
}

# poll <label> <deadline-seconds> <interval-seconds> <command...>: success as soon as the command succeeds.
poll() {
    local label="$1" budget="$2" every="$3" end
    shift 3
    end=$((SECONDS + budget))
    while [ "${SECONDS}" -lt "${end}" ]; do
        if "$@" >/dev/null 2>&1; then return 0; fi
        sleep "${every}"
    done
    say "    (timeout after ${budget}s waiting for: ${label})"
    return 1
}

http_json() { # http_json <method> <url> <user> <roles> [body] [extra curl args...] -> HTTP_CODE, HTTP_BODY
    local method="$1" url="$2" user="$3" roles="$4" body="${5:-}" out
    local args=(-sS -X "${method}" -H "X-Principal-Type: user" -H "X-User-Id: ${user}" -H "X-User-Roles: ${roles}" -w $'\n%{http_code}')
    if [ -n "${body}" ]; then args+=(-H "Content-Type: application/json" -d "${body}"); fi
    out="$(http "${args[@]}" "${url}" || printf '\n000')"
    HTTP_CODE="${out##*$'\n'}"
    HTTP_BODY="${out%$'\n'*}"
}

# ---------------------------------------------------------------------------------------------
# Domain helpers
# ---------------------------------------------------------------------------------------------
uuid() {
    if command -v uuidgen >/dev/null 2>&1; then
        uuidgen | tr '[:upper:]' '[:lower:]'
    elif command -v python3 >/dev/null 2>&1; then
        python3 -c 'import uuid; print(uuid.uuid4())'
    elif [ -r /proc/sys/kernel/random/uuid ]; then
        cat /proc/sys/kernel/random/uuid
    else
        echo "ERROR: uuidgen or Python 3 is required to generate test identifiers." >&2
        return 1
    fi
}

# seed_student <cohort> <student>: creates a funded Accounting account (test data, INSERT in the throwaway MySQL).
seed_student() {
    my "INSERT INTO student_accounts (id, student_id, course_cohort_id, enrollment_id, total_balance, reserved_balance, current_lives, reserved_lives, total_lives_lost, is_active, created_user, last_updated_user, created_datetime, last_updated_datetime) VALUES ('$(uuid)', '$2', '$1', '$(uuid)', ${INITIAL_BALANCE}, 0.00, 3, 0, 0, 1, '${SEED_USER}', '${SEED_USER}', NOW(6), NOW(6));" >/dev/null
    [ -n "$(acct_id "$1" "$2")" ] || { echo "ERROR: could not seed the Accounting account of $2 in $1" >&2; return 1; }
}
acct_id() { my "SELECT id FROM student_accounts WHERE student_id='$2' AND course_cohort_id='$1';"; }
enrollment_id() { my "SELECT enrollment_id FROM student_accounts WHERE student_id='$2' AND course_cohort_id='$1';"; }
# balance <cohort> <student> -> "total reserved"
balance() { my "SELECT CONCAT(total_balance, ' ', reserved_balance) FROM student_accounts WHERE student_id='$2' AND course_cohort_id='$1';"; }
debits() { # AUCTION_WIN_DEBIT rows of a student
    my "SELECT COUNT(*) FROM coins_ledgers l JOIN student_accounts a ON a.id=l.account_id WHERE a.student_id='$2' AND a.course_cohort_id='$1' AND l.movement_type='AUCTION_WIN_DEBIT';"
}
cohort_ledger_rows() { my "SELECT COUNT(*) FROM coins_ledgers l JOIN student_accounts a ON a.id=l.account_id WHERE a.course_cohort_id='$1';"; }
items() { my "SELECT COUNT(*) FROM inventory_items i JOIN student_accounts a ON a.id=i.account_id WHERE a.student_id='$2' AND a.course_cohort_id='$1';"; }
cohort_items() { my "SELECT COUNT(*) FROM inventory_items i JOIN student_accounts a ON a.id=i.account_id WHERE a.course_cohort_id='$1';"; }
hold_of() { pg "SELECT COALESCE(hold_id,'') FROM auction_bids WHERE auction_id='$1' AND student_id='$2';"; }
# hold_state <hold_id> -> "STATUS REASON AMOUNT"
hold_state() { my "SELECT CONCAT(status, ' ', COALESCE(release_reason,'-'), ' ', amount) FROM coin_holds WHERE id='$1';"; }
astatus() { pg "SELECT status FROM auctions WHERE id='$1';"; }
bid_status() { pg "SELECT COALESCE(status,'-') FROM auction_bids WHERE auction_id='$1' AND student_id='$2';"; }

# Accounting HTTP evidence (ADMIN identity headers; the real Accounting API, not the DB).
acct_api() { # acct_api <path>
    http_json GET "${ACCOUNTING_URL}/api/accounting/courses/$1" "e2e-admin-1" ADMIN
}
acct_api_evidence() { # acct_api_evidence <cohort> <student> <label>
    acct_api "$1/accounts/$2"
    note "Accounting API \`GET /api/accounting/courses/$1/accounts/$2\` (${3}) -> HTTP ${HTTP_CODE}"
    fence json "$(pretty "${HTTP_BODY}")"
    acct_api "$1/accounts/$2/items"
    note "Accounting API \`GET .../accounts/$2/items\` -> HTTP ${HTTP_CODE}"
    fence json "$(pretty "${HTTP_BODY}")"
    acct_api "$1/accounts/$2/coins-movements"
    note "Accounting API \`GET .../accounts/$2/coins-movements\` -> HTTP ${HTTP_CODE}"
    fence json "$(pretty "${HTTP_BODY}")"
}

# Dump of an Accounting-side snapshot for a cohort, written to the evidence.
acct_snapshot() { # acct_snapshot <cohort> <label>
    local out
    out="$(my "SELECT CONCAT('account ', a.student_id, ' total=', a.total_balance, ' reserved=', a.reserved_balance, ' active=', a.is_active, ' deletion=', COALESCE(a.deletion_reason,'-')) FROM student_accounts a WHERE a.course_cohort_id='$1' ORDER BY a.student_id;
SELECT CONCAT('hold ', h.id, ' student=', h.student_id, ' type=', h.order_type, ' amount=', h.amount, ' status=', h.status, ' reason=', COALESCE(h.release_reason,'-'), ' expires=', h.expires_at) FROM coin_holds h JOIN student_accounts a ON a.id=h.account_id WHERE a.course_cohort_id='$1' ORDER BY h.created_datetime;
SELECT CONCAT('ledger student=', a.student_id, ' type=', l.movement_type, ' amount=', l.amount, ' balance_after=', l.balance_after, ' source=', l.source_reference_id) FROM coins_ledgers l JOIN student_accounts a ON a.id=l.account_id WHERE a.course_cohort_id='$1' ORDER BY l.created_datetime;
SELECT CONCAT('item student=', a.student_id, ' name=', i.item_name, ' type=', i.item_type, ' catalog=', i.catalog_item_id, ' order=', i.order_id, ' status=', i.status, ' uses=', i.remaining_uses, '/', i.max_charges) FROM inventory_items i JOIN student_accounts a ON a.id=i.account_id WHERE a.course_cohort_id='$1' ORDER BY a.student_id;" || true)"
    note "Accounting DB snapshot (${2}), cohort \`$1\`, at $(ts):"
    fence text "${out:-<empty>}"
}

market_snapshot() { # market_snapshot <auction> <label>
    local out
    out="$(pg "SELECT 'auction status=' || status || ' version=' || version || ' winner_bid_id=' || COALESCE(winner_bid_id::text,'-') || ' final_amount=' || COALESCE(final_amount::text,'-') || ' ends_at=' || ends_at FROM auctions WHERE id='$1';
SELECT 'bid id=' || id || ' student=' || student_id || ' amount=' || amount || ' status=' || status || ' hold=' || COALESCE(hold_id,'-') || ' withdrawn_at=' || COALESCE(withdrawn_at::text,'-') FROM auction_bids WHERE auction_id='$1' ORDER BY id;
SELECT 'attempt id=' || id || ' student=' || student_id || ' amount=' || requested_total_amount || ' key=' || idempotency_key || ' status=' || status FROM auction_bid_attempts WHERE auction_id='$1' ORDER BY id;
SELECT 'resolution winning_bid=' || winning_bid_id || ' top=' || top_amount || ' candidates=' || candidate_count || ' rule=' || rule || ' drawn_value=' || COALESCE(drawn_value::text,'-') || ' resolved_at=' || resolved_at FROM auction_winner_resolutions WHERE auction_id='$1';
SELECT 'step ' || step_type || ' bid=' || bid_id || ' status=' || status || ' attempts=' || attempts || ' err=' || COALESCE(last_error,'-') FROM auction_settlement_steps WHERE auction_id='$1' ORDER BY id;
SELECT 'exclusion student=' || student_id || ' reason=' || reason FROM auction_bid_exclusions WHERE auction_id='$1';
SELECT 'release_observation hold=' || o.hold_id || ' reason=' || COALESCE(o.reason,'-') FROM auction_hold_release_observations o JOIN auction_bids b ON b.id=o.bid_id WHERE b.auction_id='$1';" || true)"
    note "Market DB snapshot (${2}) of auction \`$1\` at $(ts):"
    fence text "${out:-<empty>}"
}

kafka_dump() { kafka_sh kafka-console-consumer.sh --topic "$1" --from-beginning --timeout-ms 6000 2>/dev/null || true; }
# hold_events <events-dump> <hold_id> <EVENT_TYPE>: exact envelope type and payload hold_id matches.
hold_events() {
    printf '%s\n' "$1" | jq -Rsc --arg hold "$2" --arg event "$3" '
        [split("\n")[] | fromjson? | select(.event_type == $event) | .payload
         | (if type == "string" then fromjson? else . end) | select(.hold_id == $hold)] | length'
}

# launch <cohort> <mode> <final_phase_minutes|-> [base] [increment]: sets AUCTION_ID, AUCTION_VERSION
launch() {
    local cohort="$1" mode="$2" fpm="$3" base="${4:-10}" inc="${5:-1}" body
    if [ "${fpm}" = "-" ]; then
        body="$(jq -nc --arg t "${TEMPLATE_ID}" --arg m "${mode}" --argjson b "${base}" --argjson i "${inc}" \
            '{lot:{template_id:$t},mode:$m,duration_minutes:60,min_increment:$i,base_amount:$b}')"
    else
        body="$(jq -nc --arg t "${TEMPLATE_ID}" --arg m "${mode}" --argjson f "${fpm}" --argjson b "${base}" --argjson i "${inc}" \
            '{lot:{template_id:$t},mode:$m,duration_minutes:60,final_phase_minutes:$f,min_increment:$i,base_amount:$b}')"
    fi
    if [ "${mode}" = "BLIND" ]; then body="$(echo "${body}" | jq -c 'del(.min_increment, .final_phase_minutes)')"; fi
    http_json POST "${MARKET_URL}/api/market/courses/${cohort}/auctions" "${PROFESSOR_ID}" PROFESSOR "${body}"
    note "**Launch** at $(ts): \`POST /api/market/courses/${cohort}/auctions\` as \`${PROFESSOR_ID}\` (PROFESSOR) -> HTTP ${HTTP_CODE}"
    fence json "${body}"
    fence json "$(pretty "${HTTP_BODY}")"
    expect_eq "launch HTTP status (${mode})" "201" "${HTTP_CODE}"
    AUCTION_ID="$(echo "${HTTP_BODY}" | jq -r '.id // empty')"
    AUCTION_VERSION="$(echo "${HTTP_BODY}" | jq -r '.version // empty')"
    [ -n "${AUCTION_ID}" ] || { check "launch returned an auction id" FAIL "${HTTP_BODY}"; return 1; }
    expect_eq "duration is the API minimum (60 min, not relaxed)" "01:00:00" "$(pg "SELECT (ends_at - starts_at) FROM auctions WHERE id='${AUCTION_ID}';")"
}

# bid <cohort> <auction> <student> <amount> <key>: HTTP_CODE/HTTP_BODY of POST /bids
bid() {
    local body
    body="$(jq -nc --argjson a "$4" --arg k "$5" '{amount:$a,idempotency_key:$k}')"
    http_json POST "${MARKET_URL}/api/market/courses/$1/auctions/$2/bids" "$3" STUDENT "${body}"
    note "**Bid** at $(ts): \`POST .../auctions/$2/bids\` as \`$3\` body \`${body}\` -> HTTP ${HTTP_CODE}"
    fence json "$(pretty "${HTTP_BODY}")"
}
own_bid() { http_json GET "${MARKET_URL}/api/market/courses/$1/auctions/$2/bids/mine" "$3" STUDENT; }

# wait_confirmed <cohort> <auction> <student> [amount]: the bid is confirmed (ACTIVE/OUTBID/WINNING) with that amount
confirmed_with() {
    own_bid "$1" "$2" "$3"
    [ "${HTTP_CODE}" = "200" ] && echo "${HTTP_BODY}" | jq -e --arg a "${4:-}" '(.status|IN("ACTIVE","OUTBID","WINNING")) and (($a=="") or ((.amount|tonumber)==($a|tonumber)))' >/dev/null
}
wait_confirmed() {
    if poll "bid of $3 confirmed" "${BID_TIMEOUT_SECONDS}" 1 confirmed_with "$1" "$2" "$3" "${4:-}"; then
        own_bid "$1" "$2" "$3"
        note "Own bid view of \`$3\` (confirmed) at $(ts): \`GET .../bids/mine\` -> HTTP ${HTTP_CODE}"
        fence json "$(pretty "${HTTP_BODY}")"
        check "bid of $3 confirmed by Accounting${4:+ at $4}" PASS "$(echo "${HTTP_BODY}" | jq -c '{status,amount}')"
    else
        own_bid "$1" "$2" "$3"
        check "bid of $3 confirmed by Accounting${4:+ at $4}" FAIL "HTTP ${HTTP_CODE} ${HTTP_BODY}"
        market_snapshot "$2" "bid confirmation timed out"
        acct_snapshot "$1" "bid confirmation timed out"
        note "Pending/processed hold commands for this auction:"
        fence json "$(pg "SELECT payload FROM outbox_events WHERE payload LIKE '%$2%' AND event_type='HOLD_CREATE_REQUESTED' ORDER BY created_at;")"
        return 1
    fi
}

# expire_now <auction...>: TEST-ONLY SQL acceleration (the API validation of 60 minutes is untouched).
expire_now() {
    local ids="" id
    for id in "$@"; do ids="${ids}${ids:+,}'${id}'"; done
    pg "UPDATE auctions SET ends_at = starts_at + interval '1 second' WHERE id IN (${ids}) AND status = 'OPEN';" >/dev/null
    note "**TEST-ONLY expiry acceleration** at $(ts), directly in the local compose PostgreSQL (the API minimum of 60 minutes was not touched):"
    fence sql "UPDATE auctions SET ends_at = starts_at + interval '1 second' WHERE id IN (${ids}) AND status = 'OPEN';"
}

# settled <auction> <expected-steps>: RELEASING_LOSERS/CLOSED with every step CONFIRMED
settled() {
    local row
    row="$(pg "SELECT a.status || ' ' || COUNT(s.id) || ' ' || COUNT(s.id) FILTER (WHERE s.status='CONFIRMED') FROM auctions a LEFT JOIN auction_settlement_steps s ON s.auction_id=a.id WHERE a.id='$1' GROUP BY a.status;")"
    [[ "${row}" =~ ^(RELEASING_LOSERS|CLOSED)\ ([0-9]+)\ ([0-9]+)$ ]] && [ "${BASH_REMATCH[2]}" = "$2" ] && [ "${BASH_REMATCH[3]}" = "$2" ]
}
wait_settled() { poll "auction $1 settled with $2 steps" "${SETTLE_TIMEOUT_SECONDS}" 1 settled "$1" "$2"; }

detail() { # detail <cohort> <auction> <user> <role>
    http_json GET "${MARKET_URL}/api/market/courses/$1/auctions/$2/detail" "$3" "$4"
}

# assert_roles <cohort> <auction> <winner> <winner_amount> <other_cohort_student> <losers...>: D4 visibility per role
assert_roles() {
    local cohort="$1" auction="$2" winner="$3" amount="$4" other="$5" loser
    shift 5
    detail "${cohort}" "${auction}" "${winner}" STUDENT
    note "**Detail as the WINNER** \`${winner}\` -> HTTP ${HTTP_CODE}"; fence json "$(pretty "${HTTP_BODY}")"
    expect_eq "winner sees outcome WON" "WON" "$(echo "${HTTP_BODY}" | jq -r '.result.outcome // empty')"
    expect_numeric_eq "winner sees the final amount" "${amount}" "$(echo "${HTTP_BODY}" | jq -r '(.result.final_amount // empty) | tonumber? // empty')"
    expect_eq "winner sees charge_status CONFIRMED" "CONFIRMED" "$(echo "${HTTP_BODY}" | jq -r '.result.charge_status // empty')"
    expect_eq "winner sees delivery_status CONFIRMED" "CONFIRMED" "$(echo "${HTTP_BODY}" | jq -r '.result.delivery_status // empty')"
    for loser in "$@"; do
        detail "${cohort}" "${auction}" "${loser}" STUDENT
        note "**Detail as the LOSER** \`${loser}\` -> HTTP ${HTTP_CODE}"; fence json "$(pretty "${HTTP_BODY}")"
        expect_eq "loser ${loser} sees outcome LOST" "LOST" "$(echo "${HTTP_BODY}" | jq -r '.result.outcome // empty')"
        expect_eq "loser ${loser} sees release_status CONFIRMED" "CONFIRMED" "$(echo "${HTTP_BODY}" | jq -r '.result.release_status // empty')"
        expect_eq "loser ${loser} does not see the final amount, winner or steps" "false" \
            "$(echo "${HTTP_BODY}" | jq -r '[.result | has("final_amount"), has("winner_student_id"), has("steps"), has("winner_bid_id")] | any')"
    done
    detail "${cohort}" "${auction}" "${other}" STUDENT
    note "**Detail as another cohort student (no bid)** \`${other}\` -> HTTP ${HTTP_CODE}"; fence json "$(pretty "${HTTP_BODY}")"
    expect_match "bystander sees only the public state" '^(CLOSING|COMPLETE)$' "$(echo "${HTTP_BODY}" | jq -r '.result.state // empty')"
    expect_eq "bystander sees no outcome, amount, winner or steps" "false" \
        "$(echo "${HTTP_BODY}" | jq -r '[.result | has("outcome"), has("final_amount"), has("winner_student_id"), has("steps"), has("winner_bid_id")] | any')"
    detail "${cohort}" "${auction}" "${PROFESSOR_ID}" PROFESSOR
    note "**Detail as the PROFESSOR (staff)** -> HTTP ${HTTP_CODE}"; fence json "$(pretty "${HTTP_BODY}")"
    expect_eq "staff sees the winner student" "${winner}" "$(echo "${HTTP_BODY}" | jq -r '.result.winner_student_id // empty')"
    expect_numeric_eq "staff sees the final amount" "${amount}" "$(echo "${HTTP_BODY}" | jq -r '(.result.final_amount // empty) | tonumber? // empty')"
    expect_eq "staff sees the settlement steps" "$((2 + $#))" "$(echo "${HTTP_BODY}" | jq -r '.result.steps | length')"
}

# assert_settlement <cohort> <auction> <winner> <amount> <losers...>: market + Accounting invariants after the settlement
assert_settlement() {
    local cohort="$1" auction="$2" winner="$3" amount="$4" loser state rule hold expected_total
    shift 4
    if wait_settled "${auction}" "$((2 + $#))"; then
        check "all settlement steps resolved (charge, item, $# loser release[s])" PASS "status $(astatus "${auction}")"
    else
        check "all settlement steps resolved (charge, item, $# loser release[s])" FAIL "status $(astatus "${auction}")"
        market_snapshot "${auction}" "settlement did not complete"
        return 1
    fi
    state="$(astatus "${auction}")"
    expect_match "auction status after the settlement (CLOSED arrives with #8419)" '^(RELEASING_LOSERS|CLOSED)$' "${state}"
    [ "${state}" = "CLOSED" ] || note "_Auction is in \`${state}\` with every step confirmed; the closer job (#8419) moves it to CLOSED on its next pass._"
    expect_eq "winner persisted on the auction (student)" "${winner}" \
        "$(pg "SELECT b.student_id FROM auctions a JOIN auction_bids b ON b.id=a.winner_bid_id AND b.auction_id=a.id WHERE a.id='${auction}';")"
    expect_eq "final amount persisted" "$(printf '%.2f' "${amount}")" "$(pg "SELECT final_amount FROM auctions WHERE id='${auction}';")"
    expect_eq "exactly one winner resolution" "1" "$(pg "SELECT COUNT(*) FROM auction_winner_resolutions WHERE auction_id='${auction}';")"
    expect_eq "exactly one LEDGER_CONFIRM step, confirmed" "1" "$(pg "SELECT COUNT(*) FROM auction_settlement_steps WHERE auction_id='${auction}' AND step_type='LEDGER_CONFIRM' AND status='CONFIRMED';")"
    expect_eq "exactly one ITEM_CREDIT step, confirmed" "1" "$(pg "SELECT COUNT(*) FROM auction_settlement_steps WHERE auction_id='${auction}' AND step_type='ITEM_CREDIT' AND status='CONFIRMED';")"
    expect_eq "one LOSER_RELEASE step per loser, confirmed" "$#" "$(pg "SELECT COUNT(*) FROM auction_settlement_steps WHERE auction_id='${auction}' AND step_type='LOSER_RELEASE' AND status='CONFIRMED';")"
    # Accounting: ONE debit, ONE item, balances.
    expected_total="$(awk -v b="${INITIAL_BALANCE}" -v a="${amount}" 'BEGIN {printf "%.2f", b - a}')"
    expect_eq "Accounting: winner balance total/reserved after the charge" "${expected_total} 0.00" "$(balance "${cohort}" "${winner}")"
    expect_eq "Accounting: exactly ONE AUCTION_WIN_DEBIT for the winner" "1" "$(debits "${cohort}" "${winner}")"
    expect_eq "Accounting: the debit is for the final amount" "-$(printf '%.2f' "${amount}")" \
        "$(my "SELECT l.amount FROM coins_ledgers l JOIN student_accounts a ON a.id=l.account_id WHERE a.student_id='${winner}' AND a.course_cohort_id='${cohort}' AND l.movement_type='AUCTION_WIN_DEBIT' LIMIT 1;")"
    expect_eq "Accounting: the cohort has no other ledger movement" "1" "$(cohort_ledger_rows "${cohort}")"
    expect_eq "Accounting: exactly ONE inventory item credited to the winner" "1" "$(items "${cohort}" "${winner}")"
    expect_eq "Accounting: no other item credited in the cohort" "1" "$(cohort_items "${cohort}")"
    expect_eq "Accounting: the item comes from the auction snapshot (name)" "$(pg "SELECT item_name FROM auctions WHERE id='${auction}';")" \
        "$(my "SELECT i.item_name FROM inventory_items i JOIN student_accounts a ON a.id=i.account_id WHERE a.student_id='${winner}' AND a.course_cohort_id='${cohort}' LIMIT 1;")"
    hold="$(hold_of "${auction}" "${winner}")"
    expect_eq "Accounting: the winner hold is COMMITTED for the final amount" "COMMITTED - $(printf '%.2f' "${amount}")" "$(hold_state "${hold}")"
    for loser in "$@"; do
        hold="$(hold_of "${auction}" "${loser}")"
        expect_match "Accounting: loser ${loser} hold released individually (D1: AUCTION_LOST or TTL_EXPIRED)" '^RELEASED (AUCTION_LOST|TTL_EXPIRED) ' "$(hold_state "${hold}")"
        expect_eq "Accounting: loser ${loser} balance restored (total/reserved)" "${INITIAL_BALANCE} 0.00" "$(balance "${cohort}" "${loser}")"
        expect_eq "Accounting: loser ${loser} has no debit and no item" "0 0" "$(debits "${cohort}" "${loser}") $(items "${cohort}" "${loser}")"
    done
    market_snapshot "${auction}" "after the settlement"
    acct_snapshot "${cohort}" "after the settlement"
    acct_api_evidence "${cohort}" "${winner}" "winner"
    if [ "$#" -ge 1 ]; then acct_api_evidence "${cohort}" "$1" "first loser"; fi
}

# Unique namespace per run, stable scenario suffixes; supports repeating against a retained stack.
COHORT_RUN_PREFIX="$(uuid | cut -c1-8)"
new_cohort() { printf '%s-0000-4000-8000-%012d' "${COHORT_RUN_PREFIX}" "$1"; }

ensure_stack() { # restore anything a scenario may have left broken
    timeout "${OP_TIMEOUT}" "${CONTAINER_CLI}" unpause "${C_ACCOUNTING}" >/dev/null 2>&1 || true
    accounting_ready || compose start accounting >/dev/null 2>&1 || true
    market_ready || compose start market >/dev/null 2>&1 || true
    if [ -n "$("${CONTAINER_CLI}" ps -q --filter "name=${C_MARKET2}" 2>/dev/null)" ]; then
        compose --profile second-market stop market-2 >/dev/null 2>&1 || true
    fi
    wait_for "Accounting health" 120 accounting_ready || true
    wait_for "Market health" 180 market_ready || true
}
kafka_ready() { kafka_sh kafka-topics.sh --list | grep -q accounting.events; }
accounting_ready() { http -s "${ACCOUNTING_MGMT_URL}/actuator/health" | grep -q UP; }
seed_ready() { my "SELECT 1 FROM student_accounts WHERE student_id='student-101'" | grep -q 1; }
market_ready() { http -s "${MARKET_MGMT_URL}/actuator/health" | grep -q UP; }

# =============================================================================================
# Scenarios. Each runs in a subshell with errexit: an unexpected failure is a FAIL, the matrix goes on.
# =============================================================================================
S_STUDENTS() { echo "e2e-student-$1-a e2e-student-$1-b e2e-student-$1-c"; }

scn_visible() {
    local cohort a b c
    cohort="$(new_cohort 1)"; a="e2e-student-vis-a"; b="e2e-student-vis-b"; c="e2e-student-vis-c"
    for s in "${a}" "${b}" "${c}"; do seed_student "${cohort}" "${s}"; done
    note "Cohort \`${cohort}\`; students \`${a}\`, \`${b}\`, \`${c}\` (each with an Accounting account of ${INITIAL_BALANCE}). \`${c}\` never bids."
    launch "${cohort}" VISIBLE 5 10 1
    # Two students bid; the first one improves.
    bid "${cohort}" "${AUCTION_ID}" "${a}" 20 vis-a-1
    expect_eq "bid A accepted as pending (202)" "202" "${HTTP_CODE}"
    expect_eq "bid A attempt status PENDING" "PENDING" "$(echo "${HTTP_BODY}" | jq -r '.status')"
    expect_eq "bid A attempt PENDING or already confirmed in the DB" "1" "$(pg "SELECT COUNT(*) FROM auction_bid_attempts WHERE auction_id='${AUCTION_ID}' AND student_id='${a}' AND status IN ('PENDING','CONFIRMED');")"
    bid "${cohort}" "${AUCTION_ID}" "${b}" 30 vis-b-1
    expect_eq "bid B accepted as pending (202)" "202" "${HTTP_CODE}"
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 20
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${b}" 30
    expect_eq "Accounting: A has 20 reserved after the first hold (total untouched)" "1000.00 20.00" "$(balance "${cohort}" "${a}")"
    bid "${cohort}" "${AUCTION_ID}" "${a}" 40 vis-a-2
    expect_eq "improvement by A accepted as pending (202)" "202" "${HTTP_CODE}"
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 40
    expect_eq "Accounting: A reserves the new TOTAL (40), not 60" "1000.00 40.00" "$(balance "${cohort}" "${a}")"
    own_bid "${cohort}" "${AUCTION_ID}" "${b}"
    expect_eq "B is now outbid (own view)" "OUTBID" "$(echo "${HTTP_BODY}" | jq -r '.status')"
    detail "${cohort}" "${AUCTION_ID}" "${c}" STUDENT
    note "Detail as bystander \`${c}\` while OPEN -> HTTP ${HTTP_CODE}"; fence json "$(pretty "${HTTP_BODY}")"
    expect_numeric_eq "VISIBLE phase: students see the best bid (40)" "40" "$(echo "${HTTP_BODY}" | jq -r '.best_bid // empty | tonumber? // empty')"
    expect_eq "OPEN result state for a bystander" "OPEN" "$(echo "${HTTP_BODY}" | jq -r '.result.state // empty')"
    market_snapshot "${AUCTION_ID}" "bids confirmed, before expiry"
    expire_now "${AUCTION_ID}"
    assert_settlement "${cohort}" "${AUCTION_ID}" "${a}" 40 "${b}"
    assert_roles "${cohort}" "${AUCTION_ID}" "${a}" 40 "${c}" "${b}"
}

scn_final() {
    local cohort a b c
    cohort="$(new_cohort 2)"; a="e2e-student-fin-a"; b="e2e-student-fin-b"; c="e2e-student-fin-c"
    for s in "${a}" "${b}" "${c}"; do seed_student "${cohort}" "${s}"; done
    note "Cohort \`${cohort}\`; \`${a}\`, \`${b}\` bid in the VISIBLE phase; \`${c}\` never bids."
    launch "${cohort}" VISIBLE 5 10 1
    bid "${cohort}" "${AUCTION_ID}" "${a}" 20 fin-a-1
    bid "${cohort}" "${AUCTION_ID}" "${b}" 30 fin-b-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 20
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${b}" 30
    # The final phase is the last 5 minutes: move ends_at to 5 min + 25 s from now (TEST-ONLY), then wait for the cut-off.
    local skew
    skew="$(pg "SELECT ROUND(ABS(EXTRACT(EPOCH FROM (LOCALTIMESTAMP - starts_at))))::int FROM auctions WHERE id='${AUCTION_ID}';")"
    expect_match "PostgreSQL local time is the market clock (starts_at within 5 min of now)" '^([0-9]|[0-9][0-9]|[12][0-9][0-9])$' "${skew}"
    pg "UPDATE auctions SET ends_at = LOCALTIMESTAMP + interval '5 minutes 25 seconds' WHERE id='${AUCTION_ID}' AND status='OPEN';" >/dev/null
    note "**TEST-ONLY timeline shift** at $(ts): the end of the auction is moved to now + 5 min 25 s so the final blind phase (last 5 min) starts in ~25 s:"
    fence sql "UPDATE auctions SET ends_at = LOCALTIMESTAMP + interval '5 minutes 25 seconds' WHERE id='${AUCTION_ID}' AND status='OPEN';"
    in_final() { detail "${cohort}" "${AUCTION_ID}" "${c}" STUDENT; echo "${HTTP_BODY}" | jq -e '.in_final_phase == true' >/dev/null; }
    if poll "final phase to start" 60 2 in_final; then
        check "the auction enters the final blind phase" PASS "in_final_phase=true"
    else
        check "the auction enters the final blind phase" FAIL "$(pretty "${HTTP_BODY}")"
        return 1
    fi
    note "Detail as bystander \`${c}\` in the FINAL phase:"; fence json "$(pretty "${HTTP_BODY}")"
    expect_eq "FINAL phase hides the best bid from students" "false" "$(echo "${HTTP_BODY}" | jq -r 'has("best_bid")')"
    bid "${cohort}" "${AUCTION_ID}" "${c}" 60 fin-c-1
    expect_eq "student who did not bid in the visible phase is rejected in the final phase (409)" "409" "${HTTP_CODE}"
    bid "${cohort}" "${AUCTION_ID}" "${a}" 50 fin-a-2
    expect_eq "final-phase raise by A accepted (202)" "202" "${HTTP_CODE}"
    expect_eq "the response flags the sealed phase" "true" "$(echo "${HTTP_BODY}" | jq -r '.sealed_phase')"
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 50
    expire_now "${AUCTION_ID}"
    assert_settlement "${cohort}" "${AUCTION_ID}" "${a}" 50 "${b}"
    assert_roles "${cohort}" "${AUCTION_ID}" "${a}" 50 "${c}" "${b}"
}

scn_blind() {
    local cohort a b c
    cohort="$(new_cohort 3)"; a="e2e-student-bld-a"; b="e2e-student-bld-b"; c="e2e-student-bld-c"
    for s in "${a}" "${b}" "${c}"; do seed_student "${cohort}" "${s}"; done
    launch "${cohort}" BLIND - 10 1
    bid "${cohort}" "${AUCTION_ID}" "${a}" 25 bld-a-1
    expect_eq "bid A accepted (202)" "202" "${HTTP_CODE}"
    expect_eq "BLIND: the response flags the sealed phase" "true" "$(echo "${HTTP_BODY}" | jq -r '.sealed_phase')"
    bid "${cohort}" "${AUCTION_ID}" "${b}" 35 bld-b-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 25
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${b}" 35
    bid "${cohort}" "${AUCTION_ID}" "${a}" 45 bld-a-2
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 45
    detail "${cohort}" "${AUCTION_ID}" "${c}" STUDENT
    note "Detail as bystander \`${c}\` in BLIND mode:"; fence json "$(pretty "${HTTP_BODY}")"
    expect_eq "BLIND hides the best bid from students" "false" "$(echo "${HTTP_BODY}" | jq -r 'has("best_bid")')"
    detail "${cohort}" "${AUCTION_ID}" "${PROFESSOR_ID}" PROFESSOR
    note "Detail as PROFESSOR in BLIND mode:"; fence json "$(pretty "${HTTP_BODY}")"
    expect_numeric_eq "staff do see the best bid in BLIND (45)" "45" "$(echo "${HTTP_BODY}" | jq -r '.best_bid // empty | tonumber? // empty')"
    expire_now "${AUCTION_ID}"
    assert_settlement "${cohort}" "${AUCTION_ID}" "${a}" 45 "${b}"
    assert_roles "${cohort}" "${AUCTION_ID}" "${a}" 45 "${c}" "${b}"
}

scn_tie() {
    local cohort a b c winner loser r1 r2 c1 c2
    cohort="$(new_cohort 4)"; a="e2e-student-tie-a"; b="e2e-student-tie-b"; c="e2e-student-tie-c"
    for s in "${a}" "${b}" "${c}"; do seed_student "${cohort}" "${s}"; done
    launch "${cohort}" BLIND - 10 1
    bid "${cohort}" "${AUCTION_ID}" "${a}" 50 tie-a-1
    bid "${cohort}" "${AUCTION_ID}" "${b}" 50 tie-b-1
    bid "${cohort}" "${AUCTION_ID}" "${c}" 30 tie-c-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 50
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${b}" 50
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${c}" 30
    expire_now "${AUCTION_ID}"
    wait_settled "${AUCTION_ID}" 4 || true
    r1="$(pg "SELECT winning_bid_id || ' ' || candidate_count || ' ' || rule || ' ' || drawn_value || ' ' || resolved_at FROM auction_winner_resolutions WHERE auction_id='${AUCTION_ID}';")"
    c1="$(pg "SELECT STRING_AGG(bid_id::text, ',' ORDER BY position) FROM auction_winner_candidates WHERE auction_id='${AUCTION_ID}';")"
    note "Persisted draw (DEC-014) at $(ts): \`winning_bid candidate_count rule drawn_value resolved_at\` = \`${r1}\`; candidates by position = \`${c1}\`"
    expect_eq "the draw is persisted once (one resolution row)" "1" "$(pg "SELECT COUNT(*) FROM auction_winner_resolutions WHERE auction_id='${AUCTION_ID}';")"
    expect_match "the draw covers the 2 tied bids and stores the drawn value" '^[0-9]+ 2 SERVER_DIE_DEC_014 [01] ' "${r1}"
    winner="$(pg "SELECT b.student_id FROM auctions a JOIN auction_bids b ON b.id=a.winner_bid_id AND b.auction_id=a.id WHERE a.id='${AUCTION_ID}';")"
    expect_match "the winner is one of the tied students" "^(${a}|${b})$" "${winner}"
    loser="${a}"; [ "${winner}" = "${a}" ] && loser="${b}"
    assert_settlement "${cohort}" "${AUCTION_ID}" "${winner}" 50 "${loser}" "${c}"
    # The resolution and step registration commit in one transaction. Do not clear only
    # the marker after settlement: that fabricates an impossible partial commit with existing steps.
    local registered_at
    registered_at="$(pg "SELECT settlement_registered_at FROM auction_winner_resolutions WHERE auction_id='${AUCTION_ID}';")"
    note "**Repeated scheduler passes**, without rewriting committed state: waiting 8 s (job interval ${CLOSURE_INTERVAL_MS} ms)."
    sleep 8
    expect_eq "settlement registration preserved across repeated scheduler passes" "${registered_at}" \
        "$(pg "SELECT settlement_registered_at FROM auction_winner_resolutions WHERE auction_id='${AUCTION_ID}';")"
    expect_eq "repeated scheduler passes do not duplicate settlement steps" "4" \
        "$(pg "SELECT COUNT(*) FROM auction_settlement_steps WHERE auction_id='${AUCTION_ID}';")"
    r2="$(pg "SELECT winning_bid_id || ' ' || candidate_count || ' ' || rule || ' ' || drawn_value || ' ' || resolved_at FROM auction_winner_resolutions WHERE auction_id='${AUCTION_ID}';")"
    c2="$(pg "SELECT STRING_AGG(bid_id::text, ',' ORDER BY position) FROM auction_winner_candidates WHERE auction_id='${AUCTION_ID}';")"
    note "Draw after repeated scheduler passes at $(ts): \`${r2}\`; candidates \`${c2}\`"
    expect_eq "repeated scheduler passes do NOT redraw (same bid, drawn value and resolved_at)" "${r1}" "${r2}"
    expect_eq "candidate list unchanged" "${c1}" "${c2}"
    expect_eq "winner unchanged after repeated scheduler passes" "${winner}" \
        "$(pg "SELECT b.student_id FROM auctions a JOIN auction_bids b ON b.id=a.winner_bid_id AND b.auction_id=a.id WHERE a.id='${AUCTION_ID}';")"
    wait_settled "${AUCTION_ID}" 4 || true
    expect_eq "Accounting after repeated scheduler passes: still ONE debit" "1" "$(debits "${cohort}" "${winner}")"
    expect_eq "Accounting after repeated scheduler passes: still ONE item in the cohort" "1" "$(cohort_items "${cohort}")"
    expect_eq "Accounting after repeated scheduler passes: still one ledger movement in the cohort" "1" "$(cohort_ledger_rows "${cohort}")"
    market_snapshot "${AUCTION_ID}" "after repeated scheduler passes"
}

scn_withdraw() {
    local cohort a b hold_a events
    cohort="$(new_cohort 5)"; a="e2e-student-wd-a"; b="e2e-student-wd-b"
    for s in "${a}" "${b}"; do seed_student "${cohort}" "${s}"; done
    launch "${cohort}" BLIND - 10 1
    bid "${cohort}" "${AUCTION_ID}" "${a}" 30 wd-a-1
    bid "${cohort}" "${AUCTION_ID}" "${b}" 20 wd-b-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 30
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${b}" 20
    hold_a="$(hold_of "${AUCTION_ID}" "${a}")"
    expect_eq "Accounting: A has 30 reserved before withdrawing" "1000.00 30.00" "$(balance "${cohort}" "${a}")"
    http_json DELETE "${MARKET_URL}/api/market/courses/${cohort}/auctions/${AUCTION_ID}/bids" "${a}" STUDENT
    note "**Withdrawal** at $(ts): \`DELETE .../auctions/${AUCTION_ID}/bids\` as \`${a}\` -> HTTP ${HTTP_CODE}"; fence json "$(pretty "${HTTP_BODY}")"
    expect_eq "withdrawal accepted (200)" "200" "${HTTP_CODE}"
    expect_eq "withdrawn bid status" "WITHDRAWN" "$(echo "${HTTP_BODY}" | jq -r '.status')"
    released() { [[ "$(hold_state "${hold_a}")" =~ ^RELEASED ]]; }
    if poll "withdrawn hold released in Accounting" 45 1 released; then
        check "Accounting released the withdrawn hold" PASS "$(hold_state "${hold_a}")"
    else
        check "Accounting released the withdrawn hold" FAIL "$(hold_state "${hold_a}")"
        finding "Withdrawn hold ${hold_a} did not reach RELEASED within the deadline: $(hold_state "${hold_a}"). Inspect the command and Accounting response before attributing a cause."
    fi
    expect_match "Accounting uses the withdrawal release reason" '^RELEASED AUCTION_BID_WITHDRAWN ' "$(hold_state "${hold_a}")"
    expect_eq "Accounting: A's balance restored after the withdrawal" "${INITIAL_BALANCE} 0.00" "$(balance "${cohort}" "${a}")"
    withdrawal_acknowledged() { [ "$(bid_status "${AUCTION_ID}" "${a}")" = "RELEASED" ]; }
    poll "market to acknowledge the withdrawn hold release" "${BID_TIMEOUT_SECONDS}" 1 withdrawal_acknowledged || true
    expect_eq "market: Accounting acknowledgment finalizes the withdrawn bid as RELEASED" "RELEASED" "$(bid_status "${AUCTION_ID}" "${a}")"
    expect_eq "market: A is excluded (WITHDRAWN)" "WITHDRAWN" "$(pg "SELECT reason FROM auction_bid_exclusions WHERE auction_id='${AUCTION_ID}' AND student_id='${a}';")"
    bid "${cohort}" "${AUCTION_ID}" "${a}" 60 wd-a-2
    expect_eq "withdrawn bidder cannot re-bid (403)" "403" "${HTTP_CODE}"
    expect_eq "rebid is rejected for the persisted exclusion" "MARKET_AUCTION_BID_STUDENT_EXCLUDED" "$(echo "${HTTP_BODY}" | jq -r '.code // empty')"
    http_json DELETE "${MARKET_URL}/api/market/courses/${cohort}/auctions/${AUCTION_ID}/bids" "${a}" STUDENT
    expect_eq "repeating the withdrawal answers the same bid (200)" "200" "${HTTP_CODE}"
    sleep 4
    events="$(kafka_dump accounting.events)"
    expect_eq "exactly one HOLD_RELEASE_REQUESTED command for the withdrawn hold" "1" "$(hold_events "${events}" "${hold_a}" HOLD_RELEASE_REQUESTED)"
    expect_eq "Accounting: still no debit for A" "0" "$(debits "${cohort}" "${a}")"
    expire_now "${AUCTION_ID}"
    # B is the only remaining bidder: wins at 20, and A, which withdrew, has no settlement step.
    assert_settlement "${cohort}" "${AUCTION_ID}" "${b}" 20
    expect_eq "the withdrawn bidder has no settlement step" "0" "$(pg "SELECT COUNT(*) FROM auction_settlement_steps s JOIN auction_bids bd ON bd.id=s.bid_id WHERE s.auction_id='${AUCTION_ID}' AND bd.student_id='${a}';")"
}

scn_cancel() {
    local cohort a b events ha hb
    cohort="$(new_cohort 6)"; a="e2e-student-can-a"; b="e2e-student-can-b"
    for s in "${a}" "${b}"; do seed_student "${cohort}" "${s}"; done
    launch "${cohort}" VISIBLE 5 10 1
    bid "${cohort}" "${AUCTION_ID}" "${a}" 20 can-a-1
    bid "${cohort}" "${AUCTION_ID}" "${b}" 30 can-b-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 20
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${b}" 30
    ha="$(hold_of "${AUCTION_ID}" "${a}")"; hb="$(hold_of "${AUCTION_ID}" "${b}")"
    AUCTION_VERSION="$(pg "SELECT version FROM auctions WHERE id='${AUCTION_ID}';")"
    http_json POST "${MARKET_URL}/api/market/courses/${cohort}/auctions/${AUCTION_ID}/cancel" "${PROFESSOR_ID}" PROFESSOR "{\"version\":${AUCTION_VERSION}}"
    note "**Cancel** at $(ts): \`POST .../auctions/${AUCTION_ID}/cancel\` as professor, version ${AUCTION_VERSION} -> HTTP ${HTTP_CODE}"; fence json "$(pretty "${HTTP_BODY}")"
    expect_eq "cancel accepted (200)" "200" "${HTTP_CODE}"
    expect_eq "auction status CANCELLED" "CANCELLED" "$(astatus "${AUCTION_ID}")"
    both_released() { [[ "$(hold_state "${ha}")" =~ ^RELEASED ]] && [[ "$(hold_state "${hb}")" =~ ^RELEASED ]]; }
    poll "both holds released" 45 1 both_released || true
    expect_match "Accounting: A's hold released AUCTION_CANCELLED" '^RELEASED AUCTION_CANCELLED ' "$(hold_state "${ha}")"
    expect_match "Accounting: B's hold released AUCTION_CANCELLED" '^RELEASED AUCTION_CANCELLED ' "$(hold_state "${hb}")"
    expect_eq "Accounting: A balance restored" "${INITIAL_BALANCE} 0.00" "$(balance "${cohort}" "${a}")"
    expect_eq "Accounting: B balance restored" "${INITIAL_BALANCE} 0.00" "$(balance "${cohort}" "${b}")"
    sleep 4
    events="$(kafka_dump accounting.events)"
    expect_eq "exactly ONE HOLD_RELEASE_REQUESTED per bidder (A)" "1" "$(hold_events "${events}" "${ha}" HOLD_RELEASE_REQUESTED)"
    expect_eq "exactly ONE HOLD_RELEASE_REQUESTED per bidder (B)" "1" "$(hold_events "${events}" "${hb}" HOLD_RELEASE_REQUESTED)"
    expect_eq "no item credited, no debit" "0 0" "$(cohort_items "${cohort}") $(cohort_ledger_rows "${cohort}")"
    expect_eq "no settlement steps were created" "0" "$(pg "SELECT COUNT(*) FROM auction_settlement_steps WHERE auction_id='${AUCTION_ID}';")"
    sleep 4
    expect_eq "the cancelled auction stays CANCELLED after more job ticks" "CANCELLED" "$(astatus "${AUCTION_ID}")"
    detail "${cohort}" "${AUCTION_ID}" "${a}" STUDENT
    note "Detail of the cancelled auction as bidder \`${a}\`:"; fence json "$(pretty "${HTTP_BODY}")"
    expect_eq "detail result state CANCELLED" "CANCELLED" "$(echo "${HTTP_BODY}" | jq -r '.result.state // empty')"
    market_snapshot "${AUCTION_ID}" "after the cancellation"
    acct_snapshot "${cohort}" "after the cancellation"
}

# publish_course_event <type> <payload-json>: canonical snake_case contract, including test-produced events.
publish_course_event() {
    local type="$1" payload="$2" id now msg
    id="$(uuid)"; now="$(ts)"
    msg="$(jq -nc --arg id "${id}" --arg t "${type}" --arg now "${now}" --argjson p "${payload}" \
        '{event_id:$id,event_type:$t,event_version:1,timestamp:$now,producer:"courses-service",payload:($p | with_entries(select(.key | test("[A-Z]") | not)))}')"
    printf '%s\n' "${msg}" | compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 --topic courses.events >/dev/null
    note "**Published to \`courses.events\`** at ${now} (TEST publisher standing in for Cursos):"
    fence json "$(pretty "${msg}")"
    PUBLISHED_EVENT_ID="${id}"
}

scn_archived() {
    local cohort a b ha hb events
    cohort="$(new_cohort 7)"; a="e2e-student-arc-a"; b="e2e-student-arc-b"
    for s in "${a}" "${b}"; do seed_student "${cohort}" "${s}"; done
    launch "${cohort}" VISIBLE 5 10 1
    bid "${cohort}" "${AUCTION_ID}" "${a}" 20 arc-a-1
    bid "${cohort}" "${AUCTION_ID}" "${b}" 30 arc-b-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 20
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${b}" 30
    ha="$(hold_of "${AUCTION_ID}" "${a}")"; hb="$(hold_of "${AUCTION_ID}" "${b}")"
    publish_course_event COURSE_COHORT_ARCHIVED "$(jq -nc --arg c "${cohort}" --arg now "$(ts)" \
        '{course_cohort_id:$c,course_base_id:"00000000-0000-4000-8000-0000000000aa",archived_at:$now}')"
    cancelled() { [ "$(astatus "${AUCTION_ID}")" = "CANCELLED" ]; }
    if poll "market to cancel the auction of the archived cohort" 60 1 cancelled; then
        check "market cancelled the open auction of the archived cohort" PASS "CANCELLED"
    else
        check "market cancelled the open auction of the archived cohort" FAIL "status $(astatus "${AUCTION_ID}")"
    fi
    both_released() { [[ "$(hold_state "${ha}")" =~ ^RELEASED ]] && [[ "$(hold_state "${hb}")" =~ ^RELEASED ]]; }
    poll "both holds released" 90 2 both_released || true
    expect_match "Accounting: A's hold RELEASED (once)" '^RELEASED (AUCTION_CANCELLED|ACCOUNT_DEACTIVATED) ' "$(hold_state "${ha}")"
    expect_match "Accounting: B's hold RELEASED (once)" '^RELEASED (AUCTION_CANCELLED|ACCOUNT_DEACTIVATED) ' "$(hold_state "${hb}")"
    sleep 6
    expect_eq "Accounting: reserved balances back to 0, totals untouched (A, B)" "${INITIAL_BALANCE} 0.00|${INITIAL_BALANCE} 0.00" "$(balance "${cohort}" "${a}")|$(balance "${cohort}" "${b}")"
    events="$(kafka_dump accounting.events)"
    expect_eq "exactly ONE HOLD_RELEASED event for hold A (no double release)" "1" "$(hold_events "${events}" "${ha}" HOLD_RELEASED)"
    expect_eq "exactly ONE HOLD_RELEASED event for hold B (no double release)" "1" "$(hold_events "${events}" "${hb}" HOLD_RELEASED)"
    note "accounting.events lines for the holds (market commands and Accounting answers):"
    fence text "$(echo "${events}" | grep -E "${ha}|${hb}" | cut -c1-420)"
    expect_eq "no item credited, no debit" "0 0" "$(cohort_items "${cohort}") $(cohort_ledger_rows "${cohort}")"
    expect_eq "Accounting archived the accounts of the cohort" "0" "$(my "SELECT COUNT(*) FROM student_accounts WHERE course_cohort_id='${cohort}' AND is_active=1;")"
    market_snapshot "${AUCTION_ID}" "after the cohort was archived"
    acct_snapshot "${cohort}" "after the cohort was archived"
}

scn_unenrolled() {
    local cohort a b c hb ev
    # The unenrolled student has a UUID id (the courses.events payload types student_id as a UUID); the stub grants STUDENT to
    # ids that start with the registered prefixes, one of which is the UUID prefix below.
    cohort="$(new_cohort 8)"; a="e2e-student-une-a"; b="e2e5a1d0-0000-4000-8000-0000000000b8"; c="e2e-student-une-c"
    for s in "${a}" "${b}" "${c}"; do seed_student "${cohort}" "${s}"; done
    launch "${cohort}" VISIBLE 5 10 1
    bid "${cohort}" "${AUCTION_ID}" "${c}" 30 une-c-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${c}" 30
    bid "${cohort}" "${AUCTION_ID}" "${b}" 35 une-b-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${b}" 35
    bid "${cohort}" "${AUCTION_ID}" "${a}" 40 une-a-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 40
    hb="$(hold_of "${AUCTION_ID}" "${b}")"
    publish_course_event STUDENT_UNENROLLED "$(jq -nc --arg c "${cohort}" --arg s "${b}" --arg e "$(enrollment_id "${cohort}" "${b}")" --arg now "$(ts)" \
        '{enrollment_id:$e,course_cohort_id:$c,student_id:$s,reason:"E2E_TEST",unenrolled_at:$now}')"
    ev="${PUBLISHED_EVENT_ID}"
    sleep 6
    note "Market log lines about the unenrollment:"
    fence text "$(compose logs market 2>/dev/null | grep -E "STUDENT_UNENROLLED|${ev}|Malformed|malformed" | tail -n 8 | cut -c1-400 || true)"
    note "Accounting log lines about the unenrollment:"
    fence text "$(compose logs accounting 2>/dev/null | grep -E "${ev}|STUDENT_UNENROLLED" | tail -n 8 | cut -c1-400 || true)"
    released() { [[ "$(hold_state "${hb}")" =~ ^RELEASED ]]; }
    poll "unenrolled student's hold released" 60 2 released || true
    expect_match "Accounting: B's hold RELEASED with ACCOUNT_DEACTIVATED" '^RELEASED ACCOUNT_DEACTIVATED ' "$(hold_state "${hb}")"
    expect_eq "Accounting: B's balance restored (reserved 0)" "${INITIAL_BALANCE} 0.00" "$(balance "${cohort}" "${b}")"
    expect_eq "market: B's bid is RELEASED and B is excluded (UNENROLLED)" "RELEASED UNENROLLED" \
        "$(bid_status "${AUCTION_ID}" "${b}") $(pg "SELECT COALESCE(reason,'-') FROM auction_bid_exclusions WHERE auction_id='${AUCTION_ID}' AND student_id='${b}';")"
    expect_eq "the auction goes on for the others" "OPEN" "$(astatus "${AUCTION_ID}")"
    sleep 4
    events="$(kafka_dump accounting.events)"
    expect_eq "exactly ONE HOLD_RELEASED event for B's hold (no double release)" "1" "$(hold_events "${events}" "${hb}" HOLD_RELEASED)"
    expect_eq "the market sent NO release command for B (Accounting releases it, tpi-market#200)" "0" "$(hold_events "${events}" "${hb}" HOLD_RELEASE_REQUESTED)"
    expire_now "${AUCTION_ID}"
    # A (40) wins; C is the only loser; B (unenrolled) takes no part.
    assert_settlement "${cohort}" "${AUCTION_ID}" "${a}" 40 "${c}"
    expect_eq "unenrolled B has no settlement step and its balance is untouched" "0 ${INITIAL_BALANCE} 0.00" \
        "$(pg "SELECT COUNT(*) FROM auction_settlement_steps s JOIN auction_bids bd ON bd.id=s.bid_id WHERE s.auction_id='${AUCTION_ID}' AND bd.student_id='${b}';") $(balance "${cohort}" "${b}")"
}

scn_duplicates() {
    local cohort a b code1 code2 body1 body2 id1 id2 n
    cohort="$(new_cohort 9)"; a="e2e-student-dup-a"; b="e2e-student-dup-b"
    for s in "${a}" "${b}"; do seed_student "${cohort}" "${s}"; done
    launch "${cohort}" VISIBLE 5 10 1
    local payload url out1 out2
    payload='{"amount":25,"idempotency_key":"dup-a-1"}'
    url="${MARKET_URL}/api/market/courses/${cohort}/auctions/${AUCTION_ID}/bids"
    out1="$(mktemp)"; out2="$(mktemp)"
    curl -sS --connect-timeout 3 --max-time 20 -X POST -H "X-Principal-Type: user" -H "X-User-Id: ${a}" -H "X-User-Roles: STUDENT" -H "Content-Type: application/json" -d "${payload}" -w $'\n%{http_code}' "${url}" > "${out1}" &
    curl -sS --connect-timeout 3 --max-time 20 -X POST -H "X-Principal-Type: user" -H "X-User-Id: ${a}" -H "X-User-Roles: STUDENT" -H "Content-Type: application/json" -d "${payload}" -w $'\n%{http_code}' "${url}" > "${out2}" &
    wait
    code1="$(tail -n1 "${out1}")"; code2="$(tail -n1 "${out2}")"; body1="$(sed '$d' "${out1}")"; body2="$(sed '$d' "${out2}")"
    rm -f "${out1}" "${out2}"
    note "**Two simultaneous identical bids** (same idempotency key \`dup-a-1\`) at $(ts): HTTP ${code1} / ${code2}"
    fence json "$(pretty "${body1}")"
    fence json "$(pretty "${body2}")"
    expect_eq "both duplicated requests are answered 202" "202 202" "${code1} ${code2}"
    id1="$(echo "${body1}" | jq -r '.attempt_id // empty')"; id2="$(echo "${body2}" | jq -r '.attempt_id // empty')"
    expect_eq "both answers carry the SAME attempt id" "${id1}" "${id2}"
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 25
    expect_eq "market: one attempt row for the key" "1" "$(pg "SELECT COUNT(*) FROM auction_bid_attempts WHERE auction_id='${AUCTION_ID}' AND student_id='${a}' AND idempotency_key='dup-a-1';")"
    expect_eq "market: one bid row for the student" "1" "$(pg "SELECT COUNT(*) FROM auction_bids WHERE auction_id='${AUCTION_ID}' AND student_id='${a}';")"
    expect_eq "Accounting: ONE hold of 25 for the student (not two)" "1 1000.00 25.00" \
        "$(my "SELECT COUNT(*) FROM coin_holds h JOIN student_accounts a ON a.id=h.account_id WHERE a.student_id='${a}' AND a.course_cohort_id='${cohort}';") $(balance "${cohort}" "${a}")"
    bid "${cohort}" "${AUCTION_ID}" "${a}" 25 dup-a-1
    note "Replay after confirmation: same key and amount."
    expect_eq "replay with the same key answers 202 with the same attempt id" "202 ${id1}" "${HTTP_CODE} $(echo "${HTTP_BODY}" | jq -r '.attempt_id // empty')"
    bid "${cohort}" "${AUCTION_ID}" "${a}" 27 dup-a-1
    expect_eq "same key with ANOTHER amount is an idempotency conflict (409)" "409" "${HTTP_CODE}"
    expect_eq "still ONE attempt and ONE hold after duplicated requests" "1 1000.00 25.00" \
        "$(pg "SELECT COUNT(*) FROM auction_bid_attempts WHERE auction_id='${AUCTION_ID}' AND student_id='${a}';") $(balance "${cohort}" "${a}")"
    market_snapshot "${AUCTION_ID}" "after the duplicates"
    acct_snapshot "${cohort}" "after the duplicates"
    n="$(pg "SELECT COUNT(*) FROM auction_bids WHERE auction_id='${AUCTION_ID}';")"
    expect_eq "no other bid exists" "1" "${n}"
}

scn_concurrency() {
    local cohort a b auctions=() i total_before total_after m1 m2 id ids
    cohort="$(new_cohort 10)"; a="e2e-student-con-a"; b="e2e-student-con-b"
    for s in "${a}" "${b}"; do seed_student "${cohort}" "${s}"; done
    note "Starting a SECOND market instance (\`${C_MARKET2}\`, profile second-market) on the same PostgreSQL and Kafka."
    compose --profile second-market up -d market-2 >/dev/null
    market2_ready() { http -s "${MARKET2_MGMT_URL}/actuator/health" | grep -q UP; }
    wait_for "Market 2 health" "${WAIT_MARKET_SECONDS}" market2_ready || { check "second market instance up" FAIL "not healthy"; compose logs market-2 | tail -n 30; return 1; }
    check "second market instance up" PASS "both instances share the database"
    for i in 1 2 3; do
        launch "${cohort}" VISIBLE 5 10 1
        auctions+=("${AUCTION_ID}")
        bid "${cohort}" "${AUCTION_ID}" "${a}" "$((10 + i))" "con-a-${i}"
        bid "${cohort}" "${AUCTION_ID}" "${b}" "$((20 + i))" "con-b-${i}"
    done
    for id in "${auctions[@]}"; do
        wait_confirmed "${cohort}" "${id}" "${a}" ; wait_confirmed "${cohort}" "${id}" "${b}"
    done
    total_before="$(closure_total)"
    # One statement: all three auctions expire at once, so both instances compete for each of them.
    expire_now "${auctions[@]}"
    for id in "${auctions[@]}"; do
        wait_settled "${id}" 3 || true
    done
    total_after="$(closure_total)"
    m1="$(http -s "${MARKET_MGMT_URL}/actuator/prometheus" | grep '^market_auctions_closure_processed_total' || true)"
    m2="$(http -s "${MARKET2_MGMT_URL}/actuator/prometheus" | grep '^market_auctions_closure_processed_total' || true)"
    note "Closure counters, instance 1:"; fence text "${m1:-<none>}"
    note "Closure counters, instance 2:"; fence text "${m2:-<none>}"
    expect_eq "closure counters over both instances grew by exactly 3 (one result per auction)" "3" "$(awk -v a="${total_before}" -v b="${total_after}" 'BEGIN {print b - a}')"
    for id in "${auctions[@]}"; do
        expect_eq "auction ${id:0:8}: single winner resolution" "1" "$(pg "SELECT COUNT(*) FROM auction_winner_resolutions WHERE auction_id='${id}';")"
        expect_eq "auction ${id:0:8}: 3 steps (charge, item, one release), all confirmed" "3" "$(pg "SELECT COUNT(*) FROM auction_settlement_steps WHERE auction_id='${id}' AND status='CONFIRMED';")"
        expect_eq "auction ${id:0:8}: step uniqueness (no duplicated step type for the winner)" "0" \
            "$(pg "SELECT COUNT(*) FROM (SELECT step_type, bid_id FROM auction_settlement_steps WHERE auction_id='${id}' GROUP BY 1,2 HAVING COUNT(*) > 1) d;")"
        market_snapshot "${id}" "after the concurrent sweeps"
    done
    expect_eq "Accounting: exactly 3 AUCTION_WIN_DEBIT in the cohort (one per auction)" "3" \
        "$(my "SELECT COUNT(*) FROM coins_ledgers l JOIN student_accounts a ON a.id=l.account_id WHERE a.course_cohort_id='${cohort}' AND l.movement_type='AUCTION_WIN_DEBIT';")"
    expect_eq "Accounting: exactly 3 items in the cohort (one per auction)" "3" "$(cohort_items "${cohort}")"
    ids="$(printf "'%s'," "${auctions[@]}")"
    expect_eq "every auction has exactly one winner bid persisted" "3" "$(pg "SELECT COUNT(*) FROM auctions WHERE id IN (${ids%,}) AND winner_bid_id IS NOT NULL;")"
    expect_eq "Accounting: B (the higher bidder each time) paid 21+22+23 = 66" "934.00 0.00" "$(balance "${cohort}" "${b}")"
    expect_eq "Accounting: A (loser each time) is whole" "${INITIAL_BALANCE} 0.00" "$(balance "${cohort}" "${a}")"
    acct_snapshot "${cohort}" "after the concurrent sweeps"
    compose --profile second-market stop market-2 >/dev/null 2>&1 || true
}
closure_total() {
    local v1 v2
    v1="$(http -s "${MARKET_MGMT_URL}/actuator/prometheus" | grep '^market_auctions_closure_processed_total' | awk '{s+=$NF} END {print s+0}' || true)"
    v2="$(http -s "${MARKET2_MGMT_URL}/actuator/prometheus" 2>/dev/null | grep '^market_auctions_closure_processed_total' | awk '{s+=$NF} END {print s+0}' || true)"
    awk -v a="${v1:-0}" -v b="${v2:-0}" 'BEGIN {print a + b}'
}

scn_restart() {
    local cohort a b attempt caught=0 events hold_w
    a="e2e-student-rst-a"; b="e2e-student-rst-b"
    for attempt in 1 2 3 4 5; do
        cohort="$(new_cohort $((20 + attempt)))"
        for s in "${a}" "${b}"; do seed_student "${cohort}" "${s}"; done
        launch "${cohort}" VISIBLE 5 10 1
        bid "${cohort}" "${AUCTION_ID}" "${a}" 40 rst-a-1
        bid "${cohort}" "${AUCTION_ID}" "${b}" 30 rst-b-1
        wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 40
        wait_confirmed "${cohort}" "${AUCTION_ID}" "${b}" 30
        expire_now "${AUCTION_ID}"
        # Freeze Accounting the moment the charge is confirmed (CREDITING_ITEM): the item credit cannot be processed.
        crediting() { [ "$(astatus "${AUCTION_ID}")" = "CREDITING_ITEM" ]; }
        poll "auction to reach CREDITING_ITEM" 60 0.1 crediting || { note "attempt ${attempt}: never reached CREDITING_ITEM"; continue; }
        timeout "${OP_TIMEOUT}" "${CONTAINER_CLI}" pause "${C_ACCOUNTING}" >/dev/null
        # the DB is read from MySQL, which is not frozen: if the item already exists the window was missed
        if [ "$(items "${cohort}" "${a}")" != "0" ]; then
            note "attempt ${attempt}: the item was already credited when Accounting was frozen; retrying with a fresh auction."
            timeout "${OP_TIMEOUT}" "${CONTAINER_CLI}" unpause "${C_ACCOUNTING}" >/dev/null
            wait_settled "${AUCTION_ID}" 3 || true
            continue
        fi
        caught=1
        break
    done
    if [ "${caught}" -ne 1 ]; then
        check "caught the window between the charge and the item credit" FAIL "5 attempts missed it"
        return 1
    fi
    hold_w="$(hold_of "${AUCTION_ID}" "${a}")"
    check "caught the window between the charge and the item credit (attempt ${attempt})" PASS "market CREDITING_ITEM, Accounting frozen, items=0"
    note "State at the kill ($(ts)): market status \`$(astatus "${AUCTION_ID}")\`; Accounting ledger rows in the cohort: $(cohort_ledger_rows "${cohort}") debit(s), $(items "${cohort}" "${a}") item(s); winner hold: $(hold_state "${hold_w}")."
    market_snapshot "${AUCTION_ID}" "at the kill"
    expect_eq "at the kill: the charge is already in the ledger (1 debit)" "1" "$(debits "${cohort}" "${a}")"
    expect_eq "at the kill: the item is not credited yet" "0" "$(items "${cohort}" "${a}")"
    timeout "${OP_TIMEOUT}" "${CONTAINER_CLI}" kill "${C_MARKET}" >/dev/null
    check "market killed (SIGKILL) while the item credit is pending" PASS "$(ts)"
    timeout "${UP_TIMEOUT}" "${CONTAINER_CLI}" start "${C_MARKET}" >/dev/null
    wait_for "Market health after the restart" "${WAIT_MARKET_SECONDS}" market_ready || { check "market restarted" FAIL "not healthy"; return 1; }
    check "market restarted" PASS "$(ts)"
    timeout "${OP_TIMEOUT}" "${CONTAINER_CLI}" unpause "${C_ACCOUNTING}" >/dev/null
    if wait_settled "${AUCTION_ID}" 3; then
        check "the settlement resumes and every step resolves" PASS "status $(astatus "${AUCTION_ID}")"
    else
        check "the settlement resumes and every step resolves" FAIL "status $(astatus "${AUCTION_ID}")"
        market_snapshot "${AUCTION_ID}" "after the restart (stuck)"
    fi
    sleep 6
    expect_eq "Accounting: still exactly ONE debit after the restart" "1" "$(debits "${cohort}" "${a}")"
    expect_eq "Accounting: exactly ONE item after the restart" "1" "$(items "${cohort}" "${a}")"
    expect_eq "Accounting: winner balance 960.00 / 0.00 (charged once)" "960.00 0.00" "$(balance "${cohort}" "${a}")"
    expect_eq "Accounting: loser whole" "${INITIAL_BALANCE} 0.00" "$(balance "${cohort}" "${b}")"
    events="$(kafka_dump accounting.events)"
    note "ITEM_CONFIRMED commands for the auction: $(echo "${events}" | grep "${AUCTION_ID}" | grep -c 'ITEM_CONFIRMED' || true); ITEM_CREDITED answers: $(echo "${events}" | grep "${AUCTION_ID}" | grep -c 'ITEM_CREDITED' || true); HOLD_CONFIRM_REQUESTED commands: $(hold_events "${events}" "${hold_w}" HOLD_CONFIRM_REQUESTED)"
    expect_eq "one ITEM_CREDIT step and one LEDGER_CONFIRM step in the market" "1 1" \
        "$(pg "SELECT COUNT(*) FROM auction_settlement_steps WHERE auction_id='${AUCTION_ID}' AND step_type='ITEM_CREDIT';") $(pg "SELECT COUNT(*) FROM auction_settlement_steps WHERE auction_id='${AUCTION_ID}' AND step_type='LEDGER_CONFIRM';")"
    market_snapshot "${AUCTION_ID}" "after the restart"
    acct_snapshot "${cohort}" "after the restart"
}

scn_acct_down() {
    local cohort a b c t0 st
    cohort="$(new_cohort 30)"; a="e2e-student-dwn-a"; b="e2e-student-dwn-b"; c="e2e-student-dwn-c"
    for s in "${a}" "${b}" "${c}"; do seed_student "${cohort}" "${s}"; done
    launch "${cohort}" VISIBLE 5 10 1
    bid "${cohort}" "${AUCTION_ID}" "${a}" 20 dwn-a-1
    bid "${cohort}" "${AUCTION_ID}" "${b}" 30 dwn-b-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 20
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${b}" 30
    compose stop accounting >/dev/null
    t0="$(ts)"
    check "Accounting stopped" PASS "${t0}"
    bid "${cohort}" "${AUCTION_ID}" "${c}" 50 dwn-c-1
    expect_eq "bid while Accounting is down is accepted as pending (202)" "202" "${HTTP_CODE}"
    sleep 10
    expect_eq "the bid stays PENDING while Accounting is down" "PENDING" "$(pg "SELECT status FROM auction_bid_attempts WHERE auction_id='${AUCTION_ID}' AND student_id='${c}';")"
    expire_now "${AUCTION_ID}"
    sleep 12
    st="$(astatus "${AUCTION_ID}")"
    note "State with Accounting down ($(ts)), 12 s after the expiry: auction \`${st}\`."
    market_snapshot "${AUCTION_ID}" "Accounting down, after the expiry"
    check "observed with Accounting down (develop has no retries; the retry part waits for #8419)" INFO "auction status ${st}"
    compose start accounting >/dev/null
    wait_for "Accounting health after the restart" "${WAIT_ACCOUNTING_SECONDS}" accounting_ready || { check "Accounting back" FAIL "not healthy"; return 1; }
    check "Accounting started again" PASS "$(ts)"
    st="$(pg "SELECT status FROM auction_bid_attempts WHERE auction_id='${AUCTION_ID}' AND student_id='${c}';")"
    note "After Accounting returned: attempt of C is \`${st}\`."
    # C cannot enter the confirmed snapshot: its first hold arrived after closing.
    # Its late reservation must be returned without changing the audited winner.
    if wait_settled "${AUCTION_ID}" 3; then
        check "recovery: the auction settles once Accounting is back" PASS "status $(astatus "${AUCTION_ID}")"
    else
        check "recovery: the auction settles once Accounting is back" FAIL "status $(astatus "${AUCTION_ID}")"
        market_snapshot "${AUCTION_ID}" "stuck after recovery"
        return 1
    fi
    late_hold_returned() { [ "$(bid_status "${AUCTION_ID}" "${c}")" = RELEASED ]; }
    if poll "late hold to be released" "${SETTLE_TIMEOUT_SECONDS}" 2 late_hold_returned; then
        check "late bid is released after Accounting acknowledges its refund" PASS "RELEASED"
    else
        check "late bid is released after Accounting acknowledges its refund" FAIL "$(bid_status "${AUCTION_ID}" "${c}")"
    fi
    expect_eq "late attempt is rejected without entering the winner snapshot" REJECTED \
        "$(pg "SELECT status FROM auction_bid_attempts WHERE auction_id='${AUCTION_ID}' AND student_id='${c}';")"
    expect_eq "late bidder recovers its complete balance" "${INITIAL_BALANCE} 0.00" "$(balance "${cohort}" "${c}")"
    local steps ndebit nitems winner
    steps="$(pg "SELECT COUNT(*) || '/' || COUNT(*) FILTER (WHERE status='CONFIRMED') FROM auction_settlement_steps WHERE auction_id='${AUCTION_ID}';")"
    winner="$(pg "SELECT b.student_id FROM auctions a JOIN auction_bids b ON b.id=a.winner_bid_id WHERE a.id='${AUCTION_ID}';")"
    ndebit="$(cohort_ledger_rows "${cohort}")"; nitems="$(cohort_items "${cohort}")"
    note "After recovery: winner \`${winner}\`, steps (total/confirmed) ${steps}, ledger rows ${ndebit}, items ${nitems}, C's bid: $(bid_status "${AUCTION_ID}" "${c}"), C's attempt: $(pg "SELECT status FROM auction_bid_attempts WHERE auction_id='${AUCTION_ID}' AND student_id='${c}';")."
    expect_match "every step of the recovered settlement is CONFIRMED" '^([0-9]+)/\1$' "${steps}"
    expect_eq "Accounting: exactly one debit and one item after the recovery" "1 1" "${ndebit} ${nitems}"
    expect_eq "Accounting: no reserved coin is left dangling after the settlement (sum of reserved of non-winners = 0)" "0.00" \
        "$(my "SELECT COALESCE(SUM(reserved_balance),0) FROM student_accounts WHERE course_cohort_id='${cohort}' AND student_id<>'${winner}';")"
    market_snapshot "${AUCTION_ID}" "after the recovery"
    acct_snapshot "${cohort}" "after the recovery"
}

scn_item_reply_lost() {
    local cohort a b command reply retry_command retry_reply before_hash after_hash events command_events count attempts
    cohort="$(new_cohort 40)"; a="e2e-student-reply-a"; b="e2e-student-reply-b"
    seed_student "${cohort}" "${a}"; seed_student "${cohort}" "${b}"
    launch "${cohort}" VISIBLE 5 10 1
    bid "${cohort}" "${AUCTION_ID}" "${b}" 20 reply-b-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${b}" 20
    bid "${cohort}" "${AUCTION_ID}" "${a}" 40 reply-a-1
    wait_confirmed "${cohort}" "${AUCTION_ID}" "${a}" 40

    # TEST ONLY: commit the real credit and its outbox response, but prevent the
    # relay from publishing the initial reply. No business row is fabricated.
    trap 'my "DROP TRIGGER IF EXISTS e2e_drop_item_reply;" >/dev/null || true' EXIT
    my "CREATE TRIGGER e2e_drop_item_reply BEFORE INSERT ON outbox_events FOR EACH ROW
SET NEW.published_at = IF(NEW.event_type='ITEM_CREDITED'
AND COALESCE(JSON_UNQUOTE(JSON_EXTRACT(NEW.payload,'\$.source_reference_id')),
JSON_UNQUOTE(JSON_EXTRACT(NEW.payload,'\$.sourceReferenceId')))='${AUCTION_ID}',
UTC_TIMESTAMP(6), NEW.published_at);" >/dev/null
    note "**TEST-ONLY lost reply injection:** a scoped MySQL BEFORE INSERT trigger marks the first ITEM_CREDITED for auction ${AUCTION_ID} as already published. Accounting executes its real credit transaction. The trigger is removed before restarting Mercado; the new command and the business-idempotent response use production code, without Accounting #388."
    expire_now "${AUCTION_ID}"
    withheld_reply_exists() {
        [ "$(my "SELECT COUNT(*) FROM outbox_events WHERE event_type='ITEM_CREDITED'
AND COALESCE(JSON_UNQUOTE(JSON_EXTRACT(payload,'\$.source_reference_id')),
JSON_UNQUOTE(JSON_EXTRACT(payload,'\$.sourceReferenceId')))='${AUCTION_ID}' AND published_at IS NOT NULL;")" = 1 ]
    }
    poll "real credit committed with first reply withheld" 90 1 withheld_reply_exists
    command="$(pg "SELECT command_event_id FROM auction_settlement_steps WHERE auction_id='${AUCTION_ID}' AND step_type='ITEM_CREDIT';")"
    reply="$(my "SELECT event_id FROM outbox_events WHERE event_type='ITEM_CREDITED'
AND COALESCE(JSON_UNQUOTE(JSON_EXTRACT(payload,'\$.source_reference_id')),
JSON_UNQUOTE(JSON_EXTRACT(payload,'\$.sourceReferenceId')))='${AUCTION_ID}';")"
    before_hash="$(my "SELECT SHA2(payload,256) FROM outbox_events WHERE event_id='${reply}';")"
    expect_eq "Accounting processed the first command once" 1 \
        "$(my "SELECT COUNT(*) FROM processed_events WHERE event_id='${command}';")"
    expect_eq "one real inventory item exists while Mercado still awaits the reply" 1 "$(items "${cohort}" "${a}")"
    expect_eq "item step awaits the withheld answer" IN_FLIGHT \
        "$(pg "SELECT status FROM auction_settlement_steps WHERE auction_id='${AUCTION_ID}' AND step_type='ITEM_CREDIT';")"
    events="$(kafka_dump accounting.events)"
    count="$(echo "${events}" | jq -c --arg id "${reply}" 'select(.event_id == $id and .event_type == "ITEM_CREDITED")' | wc -l | tr -d ' ')"
    expect_eq "the initial ITEM_CREDITED never reached Kafka" 0 "${count}"
    note "Original command event_id: ${command}; original reply event_id: ${reply}; payload SHA-256: ${before_hash}."
    market_snapshot "${AUCTION_ID}" "credit committed, reply lost, before restart"
    acct_snapshot "${cohort}" "credit committed, reply lost, before restart"
    my "DROP TRIGGER e2e_drop_item_reply;" >/dev/null
    compose restart market >/dev/null
    wait_for "Market healthy after lost-reply restart" "${WAIT_MARKET_SECONDS}" market_ready
    closed_after_replay() { [ "$(astatus "${AUCTION_ID}")" = CLOSED ]; }
    poll "persisted retry recovers the reply and closes the auction" "${SETTLE_TIMEOUT_SECONDS}" 1 closed_after_replay
    check "auction reached CLOSED after restart and lost reply" PASS "$(astatus "${AUCTION_ID}")"
    assert_settlement "${cohort}" "${AUCTION_ID}" "${a}" 40 "${b}"
    retry_command="$(pg "SELECT command_event_id FROM auction_settlement_steps WHERE auction_id='${AUCTION_ID}' AND step_type='ITEM_CREDIT';")"
    retry_reply="$(pg "SELECT answer_event_id FROM auction_settlement_steps WHERE auction_id='${AUCTION_ID}' AND step_type='ITEM_CREDIT';")"
    if [ -n "${retry_command}" ] && [ "${retry_command}" != "${command}" ]; then check "item retry uses a new command event_id" PASS "${command} -> ${retry_command}"; else check "item retry uses a new command event_id" FAIL "${retry_command}"; fi
    if [ -n "${retry_reply}" ] && [ "${retry_reply}" != "${reply}" ]; then check "Accounting answers the new command with a new reply id" PASS "${reply} -> ${retry_reply}"; else check "Accounting answers the new command with a new reply id" FAIL "${retry_reply}"; fi
    expect_eq "every item command preserves the same order and frozen payload" 1 \
        "$(pg "SELECT COUNT(DISTINCT (payload::jsonb->'payload')) FROM outbox_events WHERE event_type='ITEM_CONFIRMED' AND payload::jsonb->'payload'->>'order_id'='${AUCTION_ID}';")"
    attempts="$(pg "SELECT attempts FROM auction_settlement_steps WHERE auction_id='${AUCTION_ID}' AND step_type='ITEM_CREDIT';")"
    if [ "${attempts}" -ge 2 ]; then check "item delivery retried from persisted state" PASS "${attempts} attempts"; else check "item delivery retried from persisted state" FAIL "${attempts} attempts"; fi
    after_hash="$(my "SELECT SHA2(payload,256) FROM outbox_events WHERE event_id='${retry_reply}';")"
    expect_eq "the new reply describes the original item instance" "${before_hash}" "${after_hash}"
    expect_eq "Accounting processed both command identities" 2 "$(my "SELECT COUNT(*) FROM processed_events WHERE event_id IN ('${command}','${retry_command}');")"
    events="$(kafka_dump accounting.events)"
    command_events="$(kafka_dump market.events)"
    count="$(echo "${command_events}" | jq -sc --arg first "${command}" --arg retry "${retry_command}" '[.[] | select(.event_type == "ITEM_CONFIRMED" and (.event_id == $first or .event_id == $retry)) | .event_id] | unique | length')"
    expect_eq "Kafka received two distinct commands for the same order" 2 "${count}"
    count="$(echo "${events}" | jq -c --arg id "${retry_reply}" 'select(.event_id == $id and .event_type == "ITEM_CREDITED")' | wc -l | tr -d ' ')"
    if [ "${count}" -ge 1 ]; then check "Accounting response to the retry reached Kafka" PASS "${count} deliveries, id ${retry_reply}"; else check "Accounting response to the retry reached Kafka" FAIL "${count} deliveries"; fi
    expect_eq "the suppressed original reply remains absent from Kafka" 0 \
        "$(echo "${events}" | jq -c --arg id "${reply}" 'select(.event_id == $id and .event_type == "ITEM_CREDITED")' | wc -l | tr -d ' ')"
    fence json "$(printf '%s\n%s\n' "${command_events}" "${events}" | jq -c --arg first "${command}" --arg retry "${retry_command}" --arg reply "${retry_reply}" 'select(.event_id == $first or .event_id == $retry or .event_id == $reply)')"
}

run_scenario() { # run_scenario <NAME> <function> <title>
    local name="$1" fn="$2" title="$3" rc
    case ",${SCENARIOS}," in *,all,*|*",${name},"*) ;; *) say "==> [SKIP] ${name}"; return 0 ;; esac
    CURRENT_SCN="${name}"
    say ""
    say "==> [${name}] ${title}"
    note "## Scenario ${name}: ${title}"
    note ""
    note "Started at $(ts)."
    set +e
    ( set -e; "${fn}" )
    rc=$?
    set -e
    if [ "${rc}" -ne 0 ]; then check "scenario aborted by an unexpected error" FAIL "exit code ${rc}"; fi
    note ""
    ensure_stack
}

# Image provenance is explicit: a sibling checkout's HEAD does not identify a prebuilt JAR.
img() { "${CONTAINER_CLI}" image inspect --format "$2" "$1" 2>/dev/null || echo unknown; }
image_revision() { img "$1" '{{ index .Config.Labels "org.opencontainers.image.revision" }}'; }
verify_image_revision() {
    local name="$1" expected="$2" revision
    revision="$(image_revision "${name}")"
    if [[ ! "${revision}" =~ ^[a-f0-9]{40}$ ]]; then
        check "source revision of ${name}" FAIL "missing OCI revision label; rebuild from pinned sources using the runbook"
        return 1
    fi
    check "source revision of ${name}" PASS "${revision}"
    if [ -n "${expected}" ]; then
        expect_eq "requested source revision of ${name}" "${expected}" "${revision}"
        [ "${expected}" = "${revision}" ] || return 1
    fi
}

# =============================================================================================
say "========================================================================"
say "US-8397 / Task-11467: auction acceptance matrix"
say "Container runtime: ${CONTAINER_CLI} | Compose tool: ${COMPOSE_CMD} | Scenarios: ${SCENARIOS}"
say "========================================================================"
if [ "${SKIP_STACK}" = "true" ]; then
    say "==> E2E_SKIP_STACK=true: using the stack that is already running."
    verify_image_revision "${MARKET_IMAGE}" "${EXPECTED_MARKET_REVISION}"
    verify_image_revision "${ACCOUNTING_IMAGE}" "${EXPECTED_ACCOUNTING_REVISION}"
else
    say "==> [1/4] Checking local images..."
    if ! ${CONTAINER_CLI} image inspect "${MARKET_IMAGE}" >/dev/null 2>&1; then
        if [ -n "$(git -C "${REPO_DIR}" status --porcelain -- src pom.xml Dockerfile .dockerignore)" ]; then
            echo "ERROR: commit Market build inputs before assigning a source revision to the image." >&2
            exit 1
        fi
        say "Building ${MARKET_IMAGE} from ${REPO_DIR}..."
        ${CONTAINER_CLI} build --label "org.opencontainers.image.revision=$(git -C "${REPO_DIR}" rev-parse HEAD)" -t "${MARKET_IMAGE}" -f "${REPO_DIR}/Dockerfile" "${REPO_DIR}"
    fi
    if ! ${CONTAINER_CLI} image inspect "${ACCOUNTING_IMAGE}" >/dev/null 2>&1; then
        echo "ERROR: ${ACCOUNTING_IMAGE} is missing. Build Accounting from a pinned revision as documented in README-auction-e2e.md; an existing target/*.jar may be stale." >&2
        exit 1
    fi
    verify_image_revision "${MARKET_IMAGE}" "${EXPECTED_MARKET_REVISION}"
    verify_image_revision "${ACCOUNTING_IMAGE}" "${EXPECTED_ACCOUNTING_REVISION}"
    STACK_STARTED=true
    say "==> [2/4] Starting the stack..."
    if [ "${RESET_VOLUMES}" = "true" ]; then
        compose --profile second-market down -v --remove-orphans >/dev/null 2>&1 || true
    else
        compose --profile second-market down --remove-orphans >/dev/null 2>&1 || true
    fi
    compose up -d
    wait_for "Kafka topics" "${WAIT_KAFKA_SECONDS}" kafka_ready || { compose logs kafka | tail -n 30; exit 1; }
    wait_for "Accounting health" "${WAIT_ACCOUNTING_SECONDS}" accounting_ready || { compose logs accounting | tail -n 40; exit 1; }
    wait_for "Accounting seed" "${WAIT_SEED_SECONDS}" seed_ready || exit 1
    wait_for "Market health" "${WAIT_MARKET_SECONDS}" market_ready || { compose logs market | tail -n 60; exit 1; }
fi

say "==> [4/4] Recording versions..."
CURRENT_SCN="SETUP"
MARKET_COMMIT="$(git -C "${REPO_DIR}" rev-parse HEAD)"
MARKET_DIRTY="clean"
[ -z "$(git -C "${REPO_DIR}" status --porcelain -- . ':!docs/e2e')" ] || MARKET_DIRTY="DIRTY (uncommitted changes present)"
MARKET_IMAGE_REVISION="$(image_revision "${MARKET_IMAGE}")"
ACC_COMMIT="$(image_revision "${ACCOUNTING_IMAGE}")"
MARKET_RUNNING_ID="$("${CONTAINER_CLI}" inspect --format '{{.Image}}' "${C_MARKET}" 2>/dev/null || echo unknown)"
ACC_RUNNING_ID="$("${CONTAINER_CLI}" inspect --format '{{.Image}}' "${C_ACCOUNTING}" 2>/dev/null || echo unknown)"
note "## Environment and versions"
note ""
note "| Service | Commit / image | Health |"
note "|---|---|---|"
note "| tpi-market | script checkout \`${MARKET_COMMIT}\` (${MARKET_DIRTY}); image source \`${MARKET_IMAGE_REVISION}\`; image \`${MARKET_IMAGE}\` id \`$(img "${MARKET_IMAGE}" '{{.Id}}')\` created $(img "${MARKET_IMAGE}" '{{.Created}}'); running container id \`${MARKET_RUNNING_ID}\` | \`$(http -s "${MARKET_MGMT_URL}/actuator/health")\` |"
note "| tpi-accounting | image source revision \`${ACC_COMMIT}\`; image \`${ACCOUNTING_IMAGE}\` id \`$(img "${ACCOUNTING_IMAGE}" '{{.Id}}')\` created $(img "${ACCOUNTING_IMAGE}" '{{.Created}}'); running container id \`${ACC_RUNNING_ID}\` | \`$(http -s "${ACCOUNTING_MGMT_URL}/actuator/health")\` |"
note "| PostgreSQL (market-db) | server $(pg 'SHOW server_version;' | head -n1); last Flyway migration: $(pg "SELECT version || ' ' || description FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1;") | n/a |"
note "| Kafka / MySQL | pinned by the compose file (\`apache/kafka:3.7.0\`, \`mysql:8.4\`) | n/a |"
note ""
note "Non-secret test configuration (\`.compose/docker-compose.auction-e2e.yml\`): every auction job sweeps every ${CLOSURE_INTERVAL_MS} ms (production default 1000 ms), \`MARKET_ACCOUNTING_CLIENT=gateway\`, \`GATEWAY_URL=http://platform-stub:8080\`, \`MARKET_MESSAGING_TRANSPORT=kafka\`; each scenario has its own cohort UUID and funded Accounting accounts (INSERT in the throwaway MySQL); professor \`${PROFESSOR_ID}\`."
note ""
expect_eq "running market container uses the requested image" "$(img "${MARKET_IMAGE}" '{{.Id}}' | sed 's/^sha256://')" "${MARKET_RUNNING_ID#sha256:}"
expect_eq "running accounting container uses the requested image" "$(img "${ACCOUNTING_IMAGE}" '{{.Id}}' | sed 's/^sha256://')" "${ACC_RUNNING_ID#sha256:}"
expect_eq "market health UP" "UP" "$(http -s "${MARKET_MGMT_URL}/actuator/health" | jq -r '.status // empty')"
expect_eq "accounting health UP" "UP" "$(http -s "${ACCOUNTING_MGMT_URL}/actuator/health" | jq -r '.status // empty')"

# DESERTED first: it asserts that nothing reaches Accounting/Kafka, so the stack must still be quiet.
if [[ ",${SCENARIOS}," == *",all,"* || ",${SCENARIOS}," == *",DESERTED,"* ]]; then
    CURRENT_SCN="DESERTED"
    say ""
    say "==> [DESERTED] existing deserted-auction E2E against this stack"
    DESERTED_EVIDENCE="$(mktemp)"
    set +e
    E2E_SKIP_STACK=true EVIDENCE_FILE="${DESERTED_EVIDENCE}" \
        "${SCRIPT_DIR}/verify-auction-deserted-e2e.sh" 2>&1 | sed 's/^/    | /'
    rc=${PIPESTATUS[0]}
    set -e
    note "## Scenario DESERTED: existing script \`scripts/verify-auction-deserted-e2e.sh\` (E2E_SKIP_STACK=true)"
    note ""
    note "Exit code ${rc}. Its own evidence, verbatim:"
    note ""
    note "$(sed 's/^# /### /;s/^## /#### /' "${DESERTED_EVIDENCE}" 2>/dev/null || true)"
    note ""
    # Fold its check table into the summary.
    grep -E '^\| .* \| (PASS|FAIL) \| ' "${DESERTED_EVIDENCE}" 2>/dev/null | grep -v '^| Check ' \
        | sed 's/^| /| DESERTED | /' >> "${CHECK_LINES}" || true
    if [ "${rc}" -eq 0 ]; then say "    DESERTED: PASS"; else check "deserted script exit code" FAIL "exit ${rc}"; fi
    rm -f "${DESERTED_EVIDENCE}"
fi

run_scenario VISIBLE scn_visible "VISIBLE auction: bids, improvement, settlement, one debit, one item, loser released, result per role"
run_scenario FINAL scn_final "VISIBLE auction with final blind minutes"
run_scenario BLIND scn_blind "BLIND auction"
run_scenario TIE scn_tie "Tie per DEC-014: one persisted draw, repeated job sweeps do not redraw"
run_scenario WITHDRAW scn_withdraw "Withdrawal (#8413): released, cannot re-bid"
run_scenario CANCEL scn_cancel "Cancellation by the professor with bids"
run_scenario ARCHIVED scn_archived "Cohort archived with an open auction"
run_scenario UNENROLLED scn_unenrolled "Student unenrolled (ACCOUNT_DEACTIVATED, null correlation)"
run_scenario DUPLICATES scn_duplicates "Duplicated HTTP bid with the same idempotency key"
run_scenario CONCURRENCY scn_concurrency "Two market instances sweeping the same expired auctions"
run_scenario RESTART scn_restart "Market restarted after the charge and before the item credit"
run_scenario ACCT_DOWN scn_acct_down "Accounting unavailable for a while"
# Opt-in only: it injects a lost reply in MySQL and restarts Mercado, so `all` keeps the base matrix.
if [[ ",${SCENARIOS}," == *",ITEM_REPLY_LOST,"* ]]; then
    run_scenario ITEM_REPLY_LOST scn_item_reply_lost "Lost item reply, restart and persistent retry (#8419)"
fi

CURRENT_SCN="SETUP"
note "## Omitted and simulated checks"
note ""
note "| Item | Status | Reason |"
note "|---|---|---|"
note "| Real Gateway / Identity (JWT, JWKS, \`client_credentials\` token) | OMITTED | Not part of the local compose; identity headers (\`X-Principal-Type\`, \`X-User-Id\`, \`X-User-Roles\`) are sent directly. The token endpoint is answered by the stub. |"
note "| Real Cursos (membership, cohort ACTIVE) | SIMULATED | \`.compose/platform-stub\` answers \`GET /api/course/course-cohorts/{id}/membership\`: the professor is PROFESSOR and any \`e2e-student-*\` user is a STUDENT of every cohort. It is test-only, outside tpi-market code (DEC-023) and logged as \`[PLATFORM-STUB]\`. The real roster, enrollment states and cohort end dates are not exercised. |"
note "| \`courses.events\` (COURSE_COHORT_ARCHIVED, STUDENT_UNENROLLED) | SIMULATED | Published by the script with \`kafka-console-producer\`; the envelope and payload use canonical snake_case keys (contract v8); incompatible consumers are reported as integration failures. Real Cursos is not running. |"
note "| Frontend (SSE/UI, countdowns, bid forms) | OMITTED | Not part of this stack; only the HTTP API is exercised. |"
note "| Expiry of the auction | ACCELERATED | Test-only SQL on \`auctions.ends_at\` (and a timeline shift in FINAL); the API minimum of 60 minutes is never relaxed. |"
note "| TIE duplicate scheduler passes | REAL JOBS | The persisted winner, candidates, draw, registration and step set are checked again after repeated real job ticks; committed state is not rewritten to fabricate a partial transaction. |"
if [[ ",${SCENARIOS}," == *",ITEM_REPLY_LOST,"* ]]; then
    note "| CLOSED and persisted retry after a lost ITEM_CREDITED | REAL | ITEM_REPLY_LOST requires #8419, with unmodified Accounting develop. It verifies CLOSED after restart, new command identity with the same order/snapshot, one debit/item and loser release. Max-attempt exhaustion and ADMIN actions are outside this scenario. |"
else
    note "| Lost-reply retry, max-attempt exhaustion, admin retry/cancel (FAILED_SETTLEMENT) | OMITTED | #8419 is on develop. The default matrix accepts RELEASING_LOSERS with every step CONFIRMED, since the closer job moves it to CLOSED on its next pass. The opt-in ITEM_REPLY_LOST scenario verifies CLOSED and lost-reply retry; max-attempts and ADMIN actions are covered by the Java tests, not by this matrix. |"
fi
note "| JWKS canary (\`users-service:8082\`) | OMITTED | Identity is not in the local compose; the market logs a WARN on every refresh. |"
say ""
say "Matrix finished."
