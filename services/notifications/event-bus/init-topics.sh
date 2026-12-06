#!/bin/bash
set -euo pipefail

BOOTSTRAP="${KAFKA_BOOTSTRAP:-event-bus:29092}"
KAFKA_TOPICS_BIN="${KAFKA_TOPICS_BIN:-/opt/kafka/bin/kafka-topics.sh}"
KAFKA_CONFIGS_BIN="${KAFKA_CONFIGS_BIN:-/opt/kafka/bin/kafka-configs.sh}"

topics=(
  # Official domain topics. See docs/contratos-kafka.md section 3.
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

  # Internal mail lanes. Fatal mail failures use the lowercase letterbox.
  "mail.events.retry.short"
  "mail.events.retry.standard"
  "mail.events.retry.quota"
  "mail.events.dlt"
)
echo "Listing Kafka topics at ${BOOTSTRAP}..."
existing_topics=""
ready=false
attempts="${KAFKA_WAIT_ATTEMPTS:-30}"
attempt=1
while [ "${attempt}" -le "${attempts}" ]; do
  if existing_topics="$(${KAFKA_TOPICS_BIN} --bootstrap-server "${BOOTSTRAP}" --list)"; then
    ready=true
    break
  fi
  if [ "${attempt}" -lt "${attempts}" ]; then
    sleep 2
  fi
  attempt=$((attempt + 1))
done

if [ "${ready}" != true ]; then
  echo "Kafka unreachable at ${BOOTSTRAP}; topic reconciliation skipped" >&2
  exit 1
fi

created=0
for topic in "${topics[@]}"; do
  if printf '%s\n' "${existing_topics}" | grep -Fxq -- "${topic}"; then
    continue
  fi

  create_args=(
    --bootstrap-server "${BOOTSTRAP}"
    --topic "${topic}"
    --partitions 3
    --replication-factor 1
  )

  if [ "${topic}" = "llm.events.DLT" ]; then
    create_args+=(--config retention.ms=86400000)
  fi

  ${KAFKA_TOPICS_BIN} --create --if-not-exists "${create_args[@]}"
  echo "Created topic ${topic}"
  created=$((created + 1))
done

if [ "${created}" -eq 0 ]; then
  echo "All event bus topics already exist."
else
  echo "Created ${created} missing event bus topics."
fi

echo "Reconciling dynamic configuration for llm.events.DLT..."
${KAFKA_CONFIGS_BIN} --bootstrap-server "${BOOTSTRAP}" \
  --entity-type topics --entity-name "llm.events.DLT" \
  --alter --add-config retention.ms=86400000

