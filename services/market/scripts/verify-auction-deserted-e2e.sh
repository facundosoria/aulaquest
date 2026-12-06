#!/usr/bin/env bash
# =============================================================================
# US-8397 / Task-11467: E2E of the "deserted auction" scenario against real
# tpi-market + Kafka + PostgreSQL + Accounting (compose stack).
#
# Flow: a professor launches a VISIBLE auction (60 min, the API minimum), nobody
# bids, the expiry is accelerated with a TEST-ONLY SQL update, and the closing
# job must leave it MARKED_DESERTED without any hold command reaching Accounting.
#
# Gateway/Identity are not part of the local compose (the precedent script also
# sends the gateway headers directly) and Cursos is SIMULATED by the test-only
# .compose/platform-stub. Both are listed as omitted/simulated in the evidence.
#
# Exit code: 0 when every check passes, 1 otherwise. See .compose/README-auction-e2e.md.
# =============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
COMPOSE_FILES=(-f "${REPO_DIR}/.compose/docker-compose.accounting.yml" -f "${REPO_DIR}/.compose/docker-compose.auction-e2e.yml")
# In a git worktree ${REPO_DIR}/.. is not the folder that holds the sibling repos, so the main checkout is used too.
MAIN_CHECKOUT="$(cd "$(git -C "${REPO_DIR}" rev-parse --path-format=absolute --git-common-dir)/.." && pwd)"
ACCOUNTING_DIR="${ACCOUNTING_DIR:-${REPO_DIR}/../tpi-accounting}"
if [ ! -d "${ACCOUNTING_DIR}" ] && [ -d "${MAIN_CHECKOUT}/../tpi-accounting" ]; then
    ACCOUNTING_DIR="${MAIN_CHECKOUT}/../tpi-accounting"
fi
MARKET_IMAGE="${MARKET_IMAGE:-tpi-market:latest}"
ACCOUNTING_IMAGE="${ACCOUNTING_IMAGE:-tpi-accounting:latest}"
CLEANUP_VOLUMES="${CLEANUP_VOLUMES:-true}"
# Volume policy at start: by default the same as at the end (true wipes PostgreSQL and MySQL data, false keeps it).
RESET_VOLUMES="${E2E_RESET_VOLUMES:-${CLEANUP_VOLUMES}}"
# Bounds (seconds) for every HTTP call and infrastructure operation, so a service that accepts but never answers
# cannot block the run: curl connect/total, compose exec/logs/ps, compose up, compose down and each wait loop.
CURL_CONNECT_TIMEOUT="${E2E_CURL_CONNECT_TIMEOUT:-3}"
CURL_MAX_TIME="${E2E_CURL_MAX_TIME:-15}"
OP_TIMEOUT="${E2E_OP_TIMEOUT:-30}"
UP_TIMEOUT="${E2E_UP_TIMEOUT:-600}"
DOWN_TIMEOUT="${E2E_DOWN_TIMEOUT:-180}"
WAIT_KAFKA_SECONDS="${E2E_WAIT_KAFKA_SECONDS:-120}"
WAIT_ACCOUNTING_SECONDS="${E2E_WAIT_ACCOUNTING_SECONDS:-180}"
WAIT_SEED_SECONDS="${E2E_WAIT_SEED_SECONDS:-90}"
WAIT_MARKET_SECONDS="${E2E_WAIT_MARKET_SECONDS:-240}"
COURSE_ID="${COURSE_ID:-COURSE_PROG4_2026}"
PROFESSOR_ID="${E2E_PROFESSOR_ID:-e2e-professor-1}"
# Organization the gateway would inject as X-Organization-Id. Market answers 404 route-not-found to a person without it.
# A test organization must be supplied explicitly for the seeded fixture.
ORGANIZATION_ID="${E2E_ORGANIZATION_ID:?Set E2E_ORGANIZATION_ID to a test organization UUID}"
TEMPLATE_ID="${E2E_TEMPLATE_ID:-tpl-shield-base}"
CLOSURE_INTERVAL_MS="${E2E_CLOSURE_INTERVAL_MS:-2000}"
CLOSE_TIMEOUT_SECONDS="${E2E_CLOSE_TIMEOUT_SECONDS:-90}"
MARKET_URL="${MARKET_URL:-http://localhost:8084}"
MARKET_MGMT_URL="${MARKET_MGMT_URL:-http://localhost:8085}"
ACCOUNTING_MGMT_URL="${ACCOUNTING_MGMT_URL:-http://localhost:8091}"
# E2E_SKIP_STACK=true: the stack is already up (used by scripts/verify-auction-e2e.sh); do not build, start or stop it.
SKIP_STACK="${E2E_SKIP_STACK:-false}"
EVIDENCE_FILE="${EVIDENCE_FILE:-${REPO_DIR}/docs/e2e/us-8397-11467-deserted-$(date -u +%Y%m%d).md}"

export MARKET_IMAGE ACCOUNTING_IMAGE E2E_PROFESSOR_ID="${PROFESSOR_ID}" E2E_CLOSURE_INTERVAL_MS="${CLOSURE_INTERVAL_MS}"

if [ -z "${DOCKER_HOST:-}" ] && [ -S "/run/user/$(id -u)/podman/podman.sock" ]; then
    export DOCKER_HOST="unix:///run/user/$(id -u)/podman/podman.sock"
fi

CONTAINER_CLI="${CONTAINER_CLI:-}"
if [ -z "${CONTAINER_CLI}" ]; then
    if command -v docker >/dev/null 2>&1; then
        CONTAINER_CLI="docker"
    elif command -v podman >/dev/null 2>&1; then
        CONTAINER_CLI="podman"
    else
        echo "ERROR: neither docker nor podman found in PATH." >&2
        exit 1
    fi
fi

COMPOSE_CMD="${COMPOSE_CMD:-}"
if [ -z "${COMPOSE_CMD}" ]; then
    if command -v docker >/dev/null 2>&1 && docker compose version >/dev/null 2>&1; then
        COMPOSE_CMD="docker compose"
    elif command -v docker-compose >/dev/null 2>&1; then
        COMPOSE_CMD="docker-compose"
    elif command -v podman-compose >/dev/null 2>&1; then
        COMPOSE_CMD="podman-compose"
    else
        echo "ERROR: neither docker compose nor docker-compose nor podman-compose found in PATH." >&2
        exit 1
    fi
fi

for tool in curl jq git sed awk; do
    command -v "${tool}" >/dev/null 2>&1 || { echo "ERROR: ${tool} is required." >&2; exit 1; }
done

# shellcheck disable=SC2086 # COMPOSE_CMD may hold two words ("docker compose")
TIMEOUT_BIN=""
command -v timeout >/dev/null 2>&1 && TIMEOUT_BIN="timeout"
[ -n "${TIMEOUT_BIN}" ] || echo "WARN: 'timeout' not found; compose operations are not time-bounded (curl still is)." >&2

# Elapsed-time budget of the wait in progress: DEADLINE_AT is the value of $SECONDS at which it ends (empty = no wait).
# Every inner call is capped to what is left of it, so slow calls cannot stretch a wait past its deadline.
DEADLINE_AT=""
# capped <limit>: prints min(limit, remaining budget), never less than 1 second.
capped() {
    local limit="$1" left
    if [ -n "${DEADLINE_AT}" ]; then
        left=$((DEADLINE_AT - SECONDS))
        [ "${left}" -ge 1 ] || left=1
        [ "${left}" -lt "${limit}" ] && limit="${left}"
    fi
    echo "${limit}"
}

# curl with bounded connect and total time (total capped to the remaining wait budget).
http() { curl --connect-timeout "$(capped "${CURL_CONNECT_TIMEOUT}")" --max-time "$(capped "${CURL_MAX_TIME}")" "$@"; }

# The compose provider prints an ANSI reset (ESC[0m) on stdout and a banner on stderr; both would pollute the
# values captured with $(...), so stdout is stripped of escape sequences (exit code kept by pipefail).
# exec/logs/ps, up and down run under a deadline; an expired deadline is a non-zero status like any failure.
compose() {
    local limit=""
    case "${1:-}" in
        exec|logs|ps) limit="${OP_TIMEOUT}" ;;
        up) limit="${UP_TIMEOUT}" ;;
        down) limit="${DOWN_TIMEOUT}" ;;
    esac
    if [ -n "${limit}" ] && [ -n "${TIMEOUT_BIN}" ]; then
        limit="$(capped "${limit}")"
        # shellcheck disable=SC2086 # COMPOSE_CMD may hold two words ("docker compose")
        ${TIMEOUT_BIN} "${limit}" ${COMPOSE_CMD} "${COMPOSE_FILES[@]}" "$@" | sed 's/\x1b\[[0-9;]*m//g'
    else
        # shellcheck disable=SC2086
        ${COMPOSE_CMD} "${COMPOSE_FILES[@]}" "$@" | sed 's/\x1b\[[0-9;]*m//g'
    fi
}
psql_market() { compose exec -T market-db psql -U market_user -d market_db -At -c "$1"; }
mysql_acc() { compose exec -T accounting-db mysql -N -s -u accounting -paccounting accounting -e "$1" 2>/dev/null; }

EVIDENCE_BODY="$(mktemp)"
CHECK_LINES="$(mktemp)"
FAILED=0
STARTED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
SUMMARY_WRITTEN=0

say() { echo "$*"; }
note() { printf '%s\n' "$*" >> "${EVIDENCE_BODY}"; }
# fence <lang> <text>: writes a fenced block to the evidence.
fence() { note '```'"$1"; note "$2"; note '```'; }

# check <name> <PASS|FAIL> <detail>
check() {
    local name="$1" result="$2" detail="$3"
    printf '| %s | %s | %s |\n' "${name}" "${result}" "${detail}" >> "${CHECK_LINES}"
    if [ "${result}" = "PASS" ]; then
        say "    [PASS] ${name} - ${detail}"
    else
        say "    [FAIL] ${name} - ${detail}"
        FAILED=1
    fi
}

# expect_eq <name> <expected> <actual>
expect_eq() {
    if [ "$2" = "$3" ]; then check "$1" PASS "expected '$2', got '$3'"; else check "$1" FAIL "expected '$2', got '$3'"; fi
}

finish() {
    local code=$?
    set +e   # the cleanup must run to the end whatever fails here
    if [ "${SUMMARY_WRITTEN}" -eq 0 ]; then
        SUMMARY_WRITTEN=1
        if [ "${code}" -ne 0 ] && [ "${FAILED}" -eq 0 ]; then
            check "script aborted before completing the scenario" FAIL "exit code ${code}"
        fi
        if ! write_evidence; then
            FAILED=1
            say "ERROR: could not write the evidence file ${EVIDENCE_FILE} (permissions or disk space)." >&2
        fi
    fi
    say ""
    if [ "${SKIP_STACK}" = "true" ]; then
        say "==> [CLEANUP] E2E_SKIP_STACK=true: the stack belongs to the caller, left running."
    else
        say "==> [CLEANUP] Stopping the stack..."
        if [ "${CLEANUP_VOLUMES}" = "true" ]; then
            compose down -v --remove-orphans >/dev/null 2>&1 || true
        else
            compose down --remove-orphans >/dev/null 2>&1 || true
        fi
        say "==> [CLEANUP] Done (volumes removed: ${CLEANUP_VOLUMES})."
    fi
    rm -f "${EVIDENCE_BODY}" "${CHECK_LINES}"
    say ""
    say "========================================================================"
    if [ "${FAILED}" -eq 0 ] && [ "${code}" -eq 0 ]; then
        say "RESULT: PASS - deserted auction E2E. Evidence: ${EVIDENCE_FILE}"
        say "========================================================================"
        exit 0
    fi
    say "RESULT: FAIL - see the [FAIL] lines above. Evidence: ${EVIDENCE_FILE}"
    say "========================================================================"
    exit 1
}
trap finish EXIT

write_evidence() { # every step is checked explicitly: errexit does not apply inside "if ! write_evidence"
    local tmp="${EVIDENCE_FILE}.tmp"
    mkdir -p "$(dirname "${EVIDENCE_FILE}")" || return 1
    local verdict="PASS"
    [ "${FAILED}" -eq 0 ] || verdict="FAIL"
    {
        echo "# E2E evidence: deserted auction (US-8397 / Task-11467)"
        echo ""
        echo "- **Run started (UTC)**: ${STARTED_AT}"
        echo "- **Run finished (UTC)**: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
        echo "- **Verdict**: ${verdict}"
        echo "- **Script**: \`scripts/verify-auction-deserted-e2e.sh\` (runbook: \`.compose/README-auction-e2e.md\`)"
        echo ""
        echo "## Checks"
        echo ""
        echo "| Check | Result | Detail |"
        echo "|---|:---:|---|"
        cat "${CHECK_LINES}"
        echo ""
        cat "${EVIDENCE_BODY}"
    } > "${tmp}" || { rm -f "${tmp}"; return 1; }
    mv "${tmp}" "${EVIDENCE_FILE}" || return 1
}

wait_for() { # wait_for <label> <deadline-seconds> <command...>: retries until the elapsed-time deadline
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

http_json() { # http_json <method> <url> <user> <roles> [body] -> sets HTTP_CODE and HTTP_BODY
    local method="$1" url="$2" user="$3" roles="$4" body="${5:-}" out
    local args=(-sS -X "${method}" -H "X-Principal-Type: user" -H "X-User-Id: ${user}" -H "X-Organization-Id: ${ORGANIZATION_ID}" -H "X-User-Roles: ${roles}" -w $'\n%{http_code}')
    if [ -n "${body}" ]; then args+=(-H "Content-Type: application/json" -d "${body}"); fi
    out="$(http "${args[@]}" "${url}")"
    HTTP_CODE="${out##*$'\n'}"
    HTTP_BODY="${out%$'\n'*}"
}

metric_desert() { # current value of market_auctions_closure_processed_total{outcome="DESERTED"}
    local value
    value="$(http -s "${MARKET_MGMT_URL}/actuator/prometheus" \
        | grep '^market_auctions_closure_processed_total' | grep 'outcome="DESERTED"' | awk '{print $NF}' | head -n1 || true)"
    echo "${value:-0}"
}

kafka_end_offset() { # sum of end offsets of accounting.events, or "unavailable" when the broker tool prints nothing
    local out
    out="$(compose exec -T kafka /opt/kafka/bin/kafka-get-offsets.sh \
        --bootstrap-server localhost:9092 --topic accounting.events 2>/dev/null || true)"
    if [ -z "${out}" ]; then echo "unavailable"; return 0; fi
    echo "${out}" | awk -F: '{s+=$3} END {print s+0}'
}

acc_snapshot() { # row counts of the Accounting tables a hold would touch
    mysql_acc "SELECT CONCAT('coin_holds=', (SELECT COUNT(*) FROM coin_holds), ' coins_ledgers=', (SELECT COUNT(*) FROM coins_ledgers), ' outbox_events=', (SELECT COUNT(*) FROM outbox_events), ' processed_events=', (SELECT COUNT(*) FROM processed_events));"
}

say "========================================================================"
say "US-8397 / Task-11467: deserted auction E2E"
say "Container runtime: ${CONTAINER_CLI} | Compose tool: ${COMPOSE_CMD}"
say "========================================================================"

kafka_ready() { compose exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list | grep -q accounting.events; }
accounting_ready() { http -s "${ACCOUNTING_MGMT_URL}/actuator/health" | grep -q UP; }
seed_ready() { mysql_acc "SELECT 1 FROM student_accounts WHERE student_id='student-101'" | grep -q 1; }
market_ready() { http -s "${MARKET_MGMT_URL}/actuator/health" | grep -q UP; }

if [ "${SKIP_STACK}" = "true" ]; then
    say "==> [1/8..3/8] E2E_SKIP_STACK=true: using the stack that is already running."
else
    # --- [1/8] images -----------------------------------------------------------
    say "==> [1/8] Checking local images..."
    if ! ${CONTAINER_CLI} image inspect "${MARKET_IMAGE}" >/dev/null 2>&1; then
        say "Building ${MARKET_IMAGE} from ${REPO_DIR}..."
        ${CONTAINER_CLI} build -t "${MARKET_IMAGE}" -f "${REPO_DIR}/Dockerfile" "${REPO_DIR}"
    fi
    if ! ${CONTAINER_CLI} image inspect "${ACCOUNTING_IMAGE}" >/dev/null 2>&1; then
        if [ -d "${ACCOUNTING_DIR}" ]; then
            say "Building ${ACCOUNTING_IMAGE} from ${ACCOUNTING_DIR} (needs target/*.jar)..."
            ${CONTAINER_CLI} build -t "${ACCOUNTING_IMAGE}" -f "${ACCOUNTING_DIR}/Dockerfile" "${ACCOUNTING_DIR}"
        else
            echo "ERROR: ${ACCOUNTING_IMAGE} not found and ${ACCOUNTING_DIR} does not exist. Build it or export ACCOUNTING_DIR." >&2
            exit 1
        fi
    fi
    export MARKET_IMAGE
    # The base compose names the market image tpi-market:latest; the override takes MARKET_IMAGE.

    # --- [2/8] stack ------------------------------------------------------------
    say "==> [2/8] Starting the stack (tpi-market + Kafka + Accounting real + PostgreSQL + platform stub)..."
    if [ "${RESET_VOLUMES}" = "true" ]; then
        compose down -v --remove-orphans >/dev/null 2>&1 || true
    else
        say "    E2E_RESET_VOLUMES=false: keeping existing PostgreSQL/MySQL volumes."
        compose down --remove-orphans >/dev/null 2>&1 || true
    fi
    compose up -d

    say "==> [3/8] Waiting for the services..."
    wait_for "Kafka topics" "${WAIT_KAFKA_SECONDS}" kafka_ready || { compose logs kafka | tail -n 30; exit 1; }
    wait_for "Accounting health" "${WAIT_ACCOUNTING_SECONDS}" accounting_ready || { compose logs accounting | tail -n 40; exit 1; }
    wait_for "Accounting seed" "${WAIT_SEED_SECONDS}" seed_ready || exit 1
    wait_for "Market health" "${WAIT_MARKET_SECONDS}" market_ready || { compose logs market | tail -n 60; exit 1; }
fi

# --- [4/8] versions and health ----------------------------------------------
say "==> [4/8] Recording versions and health..."
MARKET_COMMIT="$(git -C "${REPO_DIR}" rev-parse HEAD)"
MARKET_DIRTY="clean"
[ -z "$(git -C "${REPO_DIR}" status --porcelain -- . ':!docs/e2e')" ] || MARKET_DIRTY="DIRTY (uncommitted changes present)"
MARKET_IMAGE_ID="$(${CONTAINER_CLI} image inspect --format '{{.Id}}' "${MARKET_IMAGE}" 2>/dev/null || echo unknown)"
MARKET_IMAGE_CREATED="$(${CONTAINER_CLI} image inspect --format '{{.Created}}' "${MARKET_IMAGE}" 2>/dev/null || echo unknown)"
ACC_IMAGE_ID="$(${CONTAINER_CLI} image inspect --format '{{.Id}}' "${ACCOUNTING_IMAGE}" 2>/dev/null || echo unknown)"
# Image id of the containers that are actually running (not of the tag that was asked for).
ACC_RUNNING_ID="$(${CONTAINER_CLI} inspect --format '{{.Image}}' accounting-e2e-accounting 2>/dev/null || echo unknown)"
MARKET_RUNNING_ID="$(${CONTAINER_CLI} inspect --format '{{.Image}}' accounting-e2e-market 2>/dev/null || echo unknown)"
ACC_IMAGE_CREATED="$(${CONTAINER_CLI} image inspect --format '{{.Created}}' "${ACCOUNTING_IMAGE}" 2>/dev/null || echo unknown)"
ACC_COMMIT="n/a (sibling repo not found)"
if [ -d "${ACCOUNTING_DIR}/.git" ] || [ -f "${ACCOUNTING_DIR}/.git" ]; then
    ACC_COMMIT="$(git -C "${ACCOUNTING_DIR}" rev-parse HEAD) (HEAD of the sibling checkout; compare its commit date with the image creation date)"
fi
MARKET_HEALTH="$(http -s "${MARKET_MGMT_URL}/actuator/health")"
ACC_HEALTH="$(http -s "${ACCOUNTING_MGMT_URL}/actuator/health")"
PG_VERSION="$(psql_market 'SHOW server_version;' | head -n1)"
FLYWAY_LAST="$(psql_market "SELECT version || ' ' || description FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1;")"
note "## 1. Environment and versions"
note ""
note "| Service | Commit / image | Health |"
note "|---|---|---|"
note "| tpi-market | commit \`${MARKET_COMMIT}\` (${MARKET_DIRTY}); image \`${MARKET_IMAGE}\` id \`${MARKET_IMAGE_ID}\`, running container id \`${MARKET_RUNNING_ID}\`, created ${MARKET_IMAGE_CREATED} | \`${MARKET_HEALTH}\` |"
note "| tpi-accounting | commit ${ACC_COMMIT}; image \`${ACCOUNTING_IMAGE}\` id \`${ACC_IMAGE_ID}\`, running container id \`${ACC_RUNNING_ID}\`, created ${ACC_IMAGE_CREATED} | \`${ACC_HEALTH}\` |"
note "| PostgreSQL (market-db) | server ${PG_VERSION}; last Flyway migration: ${FLYWAY_LAST} | n/a |"
note "| Kafka / MySQL | images pinned by the compose file (\`apache/kafka:3.7.0\`, \`mysql:8.4\`) | n/a |"
note ""
note "Non-secret test configuration (from \`.compose/docker-compose.auction-e2e.yml\`): \`MARKET_AUCTIONS_CLOSURE_INTERVAL_MS=${CLOSURE_INTERVAL_MS}\` (production default 1000), \`MARKET_ACCOUNTING_CLIENT=gateway\`, \`GATEWAY_URL=http://platform-stub:8080\`, \`MARKET_MESSAGING_TRANSPORT=kafka\`, course \`${COURSE_ID}\`, professor \`${PROFESSOR_ID}\`."
note ""
expect_eq "running market container uses the requested image" "${MARKET_IMAGE_ID#sha256:}" "${MARKET_RUNNING_ID#sha256:}"
expect_eq "running accounting container uses the requested image" "${ACC_IMAGE_ID#sha256:}" "${ACC_RUNNING_ID#sha256:}"
expect_eq "market health UP" "UP" "$(echo "${MARKET_HEALTH}" | jq -r '.status // empty')"
expect_eq "accounting health UP" "UP" "$(echo "${ACC_HEALTH}" | jq -r '.status // empty')"

# --- baseline ----------------------------------------------------------------
OUTBOX_BEFORE="$(psql_market 'SELECT COUNT(*) FROM outbox_events;')"
ACC_BEFORE="$(acc_snapshot)"
KAFKA_BEFORE="$(kafka_end_offset)"
METRIC_BEFORE="$(metric_desert)"

# --- [5/8] launch ------------------------------------------------------------
say "==> [5/8] Professor launches a VISIBLE auction (60 min, API minimum)..."
LAUNCH_BODY="$(jq -nc --arg t "${TEMPLATE_ID}" '{lot:{template_id:$t},mode:"VISIBLE",duration_minutes:60,final_phase_minutes:5,min_increment:1,base_amount:10}')"
LAUNCH_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
http_json POST "${MARKET_URL}/api/market/courses/${COURSE_ID}/auctions" "${PROFESSOR_ID}" PROFESSOR "${LAUNCH_BODY}"
note "## 2. Launch"
note ""
note "Request at ${LAUNCH_AT}: \`POST /api/market/courses/${COURSE_ID}/auctions\` as \`${PROFESSOR_ID}\` (\`X-Organization-Id: ${ORGANIZATION_ID}\`, \`X-User-Roles: PROFESSOR\`)"
fence json "${LAUNCH_BODY}"
note "Response HTTP ${HTTP_CODE}:"
fence json "$(echo "${HTTP_BODY}" | jq . 2>/dev/null || echo "${HTTP_BODY}")"
expect_eq "launch HTTP status" "201" "${HTTP_CODE}"
AUCTION_ID="$(echo "${HTTP_BODY}" | jq -r '.id // empty')"
if [ -z "${AUCTION_ID}" ]; then
    check "launch returned an auction id" FAIL "body: ${HTTP_BODY}"
    compose logs market | tail -n 40
    exit 1
fi
check "launch returned an auction id" PASS "${AUCTION_ID}"
expect_eq "launched auction status" "OPEN" "$(echo "${HTTP_BODY}" | jq -r '.status')"
DURATION_CHECK="$(psql_market "SELECT (ends_at - starts_at) FROM auctions WHERE id = '${AUCTION_ID}';")"
expect_eq "duration is the API minimum (60 min, not relaxed)" "01:00:00" "${DURATION_CHECK}"

http_json GET "${MARKET_URL}/api/market/courses/${COURSE_ID}/auctions" "${PROFESSOR_ID}" PROFESSOR
if echo "${HTTP_BODY}" | jq -e --arg id "${AUCTION_ID}" 'any(.[]?; .id == $id)' >/dev/null 2>&1; then
    check "open list contains the auction before expiry" PASS "listed"
else
    check "open list contains the auction before expiry" FAIL "body: ${HTTP_BODY}"
fi

# --- [6/8] accelerate expiry (TEST ONLY) -------------------------------------
say "==> [6/8] TEST-ONLY: accelerating the expiry with SQL (the API 60 min minimum is untouched)..."
VERSION_BEFORE="$(psql_market "SELECT version FROM auctions WHERE id = '${AUCTION_ID}';")"
ACCEL_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
psql_market "UPDATE auctions SET ends_at = starts_at + interval '1 second' WHERE id = '${AUCTION_ID}' AND status = 'OPEN';" >/dev/null
note "## 3. Expiry acceleration (TEST ONLY)"
note ""
note "At ${ACCEL_AT}, directly in the local compose PostgreSQL (the API validation of 60 minutes was not touched, nothing in tpi-market was changed):"
fence sql "UPDATE auctions SET ends_at = starts_at + interval '1 second' WHERE id = '${AUCTION_ID}' AND status = 'OPEN';"
note "Version before the closing job: \`${VERSION_BEFORE}\`."
note ""

# --- [7/8] wait for the closing job ------------------------------------------
say "==> [7/8] Waiting for AuctionClosureJob (interval ${CLOSURE_INTERVAL_MS} ms, timeout ${CLOSE_TIMEOUT_SECONDS} s)..."
STATUS_NOW="OPEN"
WAIT_START="${SECONDS}"
DEADLINE_AT=$((SECONDS + CLOSE_TIMEOUT_SECONDS))
while [ "${SECONDS}" -lt "${DEADLINE_AT}" ]; do
    STATUS_NOW="$(psql_market "SELECT status FROM auctions WHERE id = '${AUCTION_ID}';" || echo UNKNOWN)"
    [ "${STATUS_NOW}" != "OPEN" ] && [ "${STATUS_NOW}" != "UNKNOWN" ] && break
    [ $((DEADLINE_AT - SECONDS)) -gt 0 ] || break
    sleep 1
done
DEADLINE_AT=""
WAITED=$((SECONDS - WAIT_START))
say "    status after ${WAITED} s: ${STATUS_NOW}"
sleep $(( (CLOSURE_INTERVAL_MS * 3) / 1000 + 1 ))   # let a few more ticks run: closing must be idempotent

# --- [8/8] verify -----------------------------------------------------------
say "==> [8/8] Verifying DB, API, Accounting and metrics..."
ROW="$(psql_market "SELECT status || '|' || COALESCE(closed_at::text, '') || '|' || COALESCE(version::text, '') || '|' || ends_at::text || '|' || COALESCE(winner_bid_id::text, '') || '|' || COALESCE(final_amount::text, '') FROM auctions WHERE id = '${AUCTION_ID}';")"
IFS='|' read -r DB_STATUS DB_CLOSED_AT DB_VERSION DB_ENDS_AT DB_WINNER DB_FINAL <<< "${ROW}"
BIDS="$(psql_market "SELECT COUNT(*) FROM auction_bids WHERE auction_id = '${AUCTION_ID}';")"
note "## 4. Database after the closing job"
note ""
fence text "auctions row: status=${DB_STATUS} closed_at=${DB_CLOSED_AT} version=${DB_VERSION} ends_at=${DB_ENDS_AT} winner_bid_id='${DB_WINNER}' final_amount='${DB_FINAL}'; bids=${BIDS}"
expect_eq "DB status" "MARKED_DESERTED" "${DB_STATUS}"
if [ -n "${DB_CLOSED_AT}" ]; then check "DB closed_at is set" PASS "${DB_CLOSED_AT}"; else check "DB closed_at is set" FAIL "empty"; fi
expect_eq "DB version incremented exactly once" "$((VERSION_BEFORE + 1))" "${DB_VERSION}"
expect_eq "no bids, winner or final amount" "0||" "${BIDS}|${DB_WINNER}|${DB_FINAL}"

http_json GET "${MARKET_URL}/api/market/courses/${COURSE_ID}/auctions/${AUCTION_ID}/detail" "${PROFESSOR_ID}" PROFESSOR
note "## 5. API"
note ""
note "\`GET /api/market/courses/${COURSE_ID}/auctions/${AUCTION_ID}/detail\` -> HTTP ${HTTP_CODE}"
fence json "$(echo "${HTTP_BODY}" | jq . 2>/dev/null || echo "${HTTP_BODY}")"
expect_eq "detail HTTP status" "200" "${HTTP_CODE}"
expect_eq "detail status" "MARKED_DESERTED" "$(echo "${HTTP_BODY}" | jq -r '.status // empty')"
expect_eq "detail result declares DESERTED" '{"state":"DESERTED"}' "$(echo "${HTTP_BODY}" | jq -c 'if has("result") then .result else "ABSENT" end')"

http_json GET "${MARKET_URL}/api/market/courses/${COURSE_ID}/auctions" "${PROFESSOR_ID}" PROFESSOR
note "\`GET /api/market/courses/${COURSE_ID}/auctions\` (open list) -> HTTP ${HTTP_CODE}"
fence json "$(echo "${HTTP_BODY}" | jq . 2>/dev/null || echo "${HTTP_BODY}")"
expect_eq "open list HTTP status" "200" "${HTTP_CODE}"
if echo "${HTTP_BODY}" | jq -e --arg id "${AUCTION_ID}" 'any(.[]?; .id == $id) | not' >/dev/null 2>&1; then
    check "auction is absent from the open list" PASS "not listed"
else
    check "auction is absent from the open list" FAIL "still listed"
fi

OUTBOX_AFTER="$(psql_market 'SELECT COUNT(*) FROM outbox_events;')"
OUTBOX_FOR_AUCTION="$(psql_market "SELECT COUNT(*) FROM outbox_events WHERE payload LIKE '%${AUCTION_ID}%' OR message_key LIKE '%${AUCTION_ID}%';")"
ACC_AFTER="$(acc_snapshot)"
KAFKA_AFTER="$(kafka_end_offset)"
KAFKA_HITS="$(compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
    --topic accounting.events --from-beginning --timeout-ms 8000 2>/dev/null | grep -c "${AUCTION_ID}" || true)"
note "## 6. Accounting and messaging (no hold commands)"
note ""
fence text "market outbox_events: before=${OUTBOX_BEFORE} after=${OUTBOX_AFTER} rows mentioning the auction id=${OUTBOX_FOR_AUCTION}
accounting.events end offset: before=${KAFKA_BEFORE} after=${KAFKA_AFTER}; messages mentioning the auction id=${KAFKA_HITS}
Accounting before: ${ACC_BEFORE}
Accounting after:  ${ACC_AFTER}"
expect_eq "market outbox_events unchanged by the closing" "${OUTBOX_BEFORE}" "${OUTBOX_AFTER}"
expect_eq "no outbox row mentions the auction" "0" "${OUTBOX_FOR_AUCTION}"
if [ "${KAFKA_BEFORE}" = "unavailable" ] || [ "${KAFKA_AFTER}" = "unavailable" ]; then
    check "no new message on accounting.events" FAIL "offsets unavailable (before=${KAFKA_BEFORE}, after=${KAFKA_AFTER})"
else
    expect_eq "no new message on accounting.events" "${KAFKA_BEFORE}" "${KAFKA_AFTER}"
fi
expect_eq "no message on accounting.events mentions the auction" "0" "${KAFKA_HITS}"
expect_eq "Accounting holds/ledger/outbox/processed events untouched" "${ACC_BEFORE}" "${ACC_AFTER}"

METRIC_AFTER="$(metric_desert)"
note "## 7. Metrics"
note ""
fence text "$(http -s "${MARKET_MGMT_URL}/actuator/prometheus" | grep -E '^market_auctions_closure_(processed|lag)' | head -n 12)
DESERTED counter: before=${METRIC_BEFORE} after=${METRIC_AFTER}"
expect_eq "market.auctions.closure.processed{outcome=DESERTED} incremented by 1" "$(awk -v v="${METRIC_BEFORE}" 'BEGIN {print v + 1}')" "$(awk -v v="${METRIC_AFTER}" 'BEGIN {print v + 0}')"

note "## 8. Market log lines of the closing"
note ""
fence text "$(compose logs market 2>/dev/null | grep -E "AuctionClosure|${AUCTION_ID}" | tail -n 15 || true)"
note "## 9. Platform stub activity (SIMULATED Gateway token and Cursos membership)"
note ""
fence text "$(compose logs platform-stub 2>/dev/null | grep 'PLATFORM-STUB' | tail -n 15 || true)"
note "## 10. Omitted and simulated checks"
note ""
note "| Item | Status | Reason |"
note "|---|---|---|"
note "| Real Gateway / Identity (JWT, JWKS, \`client_credentials\` token) | OMITTED | Not part of the local compose; the precedent script (US-5231 T04) also sends the gateway identity headers directly. The token endpoint is answered by the stub. |"
note "| Real Cursos (membership of the professor, cohort ACTIVE) | SIMULATED | Cursos is not available locally. \`.compose/platform-stub\` answers \`GET /api/course/course-cohorts/{id}/membership\` (test-only, outside tpi-market code, DEC-023); its activity is logged in section 9. |"
note "| JWKS canary (\`users-service:8082\`) | OMITTED | Identity is not in the local compose, so the market logs a WARN with a stack trace on every refresh. It is not part of the scenario. |"
note "| Bids, winner evaluation, settlement | OUT OF SCOPE | Criterion \"Desierta\" only; the other scenarios of #11467 are blocked by their own tasks. |"

say ""
say "Auction id: ${AUCTION_ID}"
