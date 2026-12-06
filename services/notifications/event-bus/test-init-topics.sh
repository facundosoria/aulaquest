#!/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INIT_SCRIPT="${SCRIPT_DIR}/init-topics.sh"

expected_topics=(
  "courses.events"
  "courses.events.DLT"
  "challenges.events"
  "challenges.events.DLT"
  "llm.events"
  "llm.events.DLT"
  "chat.events"
  "chat.events.DLT"
  "notifications.events"
  "notifications.events.DLT"
  "market.events"
  "market.events.DLT"
  "sandbox.events"
  "sandbox.events.DLT"
  "users.events"
  "users.events.DLT"
  "identity.audit.events"
  "identity.audit.events.DLT"
  "administration.events"
  "administration.events.DLT"
  "accounting.events"
  "accounting.events.DLT"
  "roadmap.events"
  "roadmap.events.DLT"
  "community.events"
  "community.events.DLT"
  "privacy.events"
  "privacy.events.DLT"
  "mail.events.retry.short"
  "mail.events.retry.standard"
  "mail.events.retry.quota"
  "mail.events.dlt"
)

fail() {
  echo "FAIL: $1" >&2
  exit 1
}

assert_eq() {
  local expected="$1" actual="$2" message="$3"
  [ "${expected}" = "${actual}" ] || fail "${message}: expected '${expected}', got '${actual}'"
}

run_case() {
  local name="$1"
  local existing="$2"
  local down="${3:-false}"
  local workdir
  workdir="$(mktemp -d)"

  printf '%s\n' "${existing}" > "${workdir}/existing-topics"
  : > "${workdir}/created-topics"
  : > "${workdir}/created-configs"
  : > "${workdir}/altered-configs"

  cat > "${workdir}/kafka-topics.sh" <<'EOF'
#!/bin/bash
set -euo pipefail

if [ "${BROKER_DOWN:-false}" = "true" ]; then
  echo "broker unavailable" >&2
  exit 1
fi

case " $* " in
  *" --list "*)
    cat "${FAKE_EXISTING_TOPICS}"
    ;;
  *" --create "*)
    topic=""
    config=""
    while [ "$#" -gt 0 ]; do
      if [ "$1" = "--topic" ]; then
        topic="$2"
      elif [ "$1" = "--config" ]; then
        config="$2"
      fi
      shift
    done
    [ -n "${topic}" ] || exit 2
    echo "${topic}" >> "${FAKE_CREATED_TOPICS}"
    if [ -n "${config}" ]; then
      echo "${topic}:${config}" >> "${FAKE_CREATED_CONFIGS}"
    fi
    ;;
  *)
    echo "unsupported fake kafka-topics call: $*" >&2
    exit 2
    ;;
esac
EOF
  chmod +x "${workdir}/kafka-topics.sh"

  cat > "${workdir}/kafka-configs.sh" <<'EOF'
#!/bin/bash
set -euo pipefail

if [ "${BROKER_DOWN:-false}" = "true" ]; then
  echo "broker unavailable" >&2
  exit 1
fi

case " $* " in
  *" --alter "*)
    echo "$*" >> "${FAKE_ALTERED_CONFIGS}"
    ;;
  *)
    echo "unsupported fake kafka-configs call: $*" >&2
    exit 2
    ;;
esac
EOF
  chmod +x "${workdir}/kafka-configs.sh"

  set +e
  output="$(FAKE_EXISTING_TOPICS="${workdir}/existing-topics" \
    FAKE_CREATED_TOPICS="${workdir}/created-topics" \
    FAKE_CREATED_CONFIGS="${workdir}/created-configs" \
    FAKE_ALTERED_CONFIGS="${workdir}/altered-configs" \
    BROKER_DOWN="${down}" \
    KAFKA_TOPICS_BIN="${workdir}/kafka-topics.sh" \
    KAFKA_CONFIGS_BIN="${workdir}/kafka-configs.sh" \
    KAFKA_BOOTSTRAP="fake:29092" \
    KAFKA_WAIT_ATTEMPTS="1" \
    "${INIT_SCRIPT}" 2>&1)"
  status=$?
  set -e

  created="$(cat "${workdir}/created-topics")"
  created_configs="$(cat "${workdir}/created-configs")"
  altered="$(cat "${workdir}/altered-configs")"
  rm -rf "${workdir}"

  case "${name}" in
    all-exist)
      assert_eq 0 "${status}" "${name} status"
      assert_eq "" "${created}" "${name} created topics"
      printf '%s\n' "${output}" | grep -Fq "All event bus topics already exist." \
        || fail "${name} missing all-exist message"
      printf '%s\n' "${altered}" | grep -Fq -- "--entity-name llm.events.DLT" \
        || fail "${name} missing altered entity llm.events.DLT"
      printf '%s\n' "${altered}" | grep -Fq -- "retention.ms=86400000" \
        || fail "${name} missing altered retention.ms config"
      ;;
    only-missing)
      assert_eq 0 "${status}" "${name} status"
      assert_eq $'market.events\nmarket.events.DLT' "${created}" "${name} created topics"
      printf '%s\n' "${altered}" | grep -Fq -- "--entity-name llm.events.DLT" \
        || fail "${name} missing altered entity llm.events.DLT"
      printf '%s\n' "${altered}" | grep -Fq -- "retention.ms=86400000" \
        || fail "${name} missing altered retention.ms config"
      ;;
    empty-cluster)
      assert_eq 0 "${status}" "${name} status"
      assert_eq "$(printf '%s\n' "${expected_topics[@]}")" "${created}" "${name} created topics"
      printf '%s\n' "${created_configs}" | grep -Fq "llm.events.DLT:retention.ms=86400000" \
        || fail "${name} missing creation config for llm.events.DLT"
      printf '%s\n' "${altered}" | grep -Fq -- "--entity-name llm.events.DLT" \
        || fail "${name} missing altered entity llm.events.DLT"
      printf '%s\n' "${altered}" | grep -Fq -- "retention.ms=86400000" \
        || fail "${name} missing altered retention.ms config"
      ;;
    dlt-prefix)
      assert_eq 0 "${status}" "${name} status"
      assert_eq "market.events" "${created}" "${name} created topics"
      printf '%s\n' "${altered}" | grep -Fq -- "--entity-name llm.events.DLT" \
        || fail "${name} missing altered entity llm.events.DLT"
      printf '%s\n' "${altered}" | grep -Fq -- "retention.ms=86400000" \
        || fail "${name} missing altered retention.ms config"
      ;;
    broker-down)
      assert_eq 1 "${status}" "${name} status"
      printf '%s\n' "${output}" | grep -Fq "Kafka unreachable at fake:29092" \
        || fail "${name} missing unreachable message"
      assert_eq "" "${altered}" "${name} altered configs on broker down"
      ;;
    *)
      fail "unknown test case ${name}"
      ;;
  esac

  echo "PASS: ${name}"
}

all_existing="$(printf '%s\n' "${expected_topics[@]}")"
without_market="$(printf '%s\n' "${expected_topics[@]}" | grep -Fxv 'market.events' | grep -Fxv 'market.events.DLT')"
dlt_prefix_case="$(printf '%s\n' "${expected_topics[@]}" | grep -Fxv 'market.events')"

run_case all-exist "${all_existing}"
run_case only-missing "${without_market}"
run_case empty-cluster ""
run_case dlt-prefix "${dlt_prefix_case}"
run_case broker-down "" true

echo "All init-topics tests passed."
