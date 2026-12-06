#!/usr/bin/env bash
# Paso 16 del guion de la demo (slice S7, ingesta y frescura).
#
# Publica en challenges.events un CHALLENGE_COMPLETED, lo reenvía con el mismo
# eventId y manda un mensaje mal formado. Después compara los contadores de T03
# antes y después: tienen que subir procesados +1, duplicados +1 y DLT +1, y T03
# tiene que quedar "al día".
#
# Requisitos:
#   - docker compose -f .compose/docker-compose.yml up -d  (postgres, kafka y backoffice-service)
#   - curl y node en el PATH (node solo para leer el JSON de las respuestas)
#
# Uso (desde la raíz del repo, en Git Bash o cualquier bash):
#   scripts/demo/s7-ingestion-demo.sh
#
# Variables opcionales:
#   BASE_URL               URL del backoffice             (default http://localhost:8080)
#   KAFKA_CONTAINER        contenedor de Kafka             (default backoffice-kafka)
#   TOPIC                  topic de T03                    (default challenges.events)
#   WAIT_SECONDS           espera para que consuma         (default 5)
#   GATEWAY_SHARED_SECRET  secreto del Gateway, si el backoffice tiene uno configurado

set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
KAFKA_CONTAINER="${KAFKA_CONTAINER:-backoffice-kafka}"
TOPIC="${TOPIC:-challenges.events}"
WAIT_SECONDS="${WAIT_SECONDS:-5}"
SOURCE_TEAM="T03"

# Headers que en producción inyecta el Gateway (T01).
HEADERS=(-H "X-Principal-Type: user" -H "X-User-Id: demo-admin" -H "X-User-Roles: ADMIN")
if [ -n "${GATEWAY_SHARED_SECRET:-}" ]; then
    HEADERS+=(-H "X-Gateway-Auth: ${GATEWAY_SHARED_SECRET}")
fi

# UUID v4 aleatorio sin depender de uuidgen (no viene en Git Bash).
uuid() {
    local hex
    hex=$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')
    printf '%s-%s-4%s-%x%s-%s\n' "${hex:0:8}" "${hex:8:4}" "${hex:13:3}" \
        $(( (0x${hex:16:1} & 0x3) | 0x8 )) "${hex:17:3}" "${hex:20:12}"
}

# Imprime "procesados duplicados dlt stale" de T03 a partir del JSON de frescura.
# Un tema que todavía no aparece cuenta como 0 0 0 true.
t03_counters() {
    node -e '
        let raw = "";
        process.stdin.on("data", chunk => raw += chunk).on("end", () => {
            const stats = JSON.parse(raw).find(s => s.sourceTeam === process.argv[1]);
            const s = stats || { eventsProcessed: 0, duplicatesDiscarded: 0, deadLettered: 0, stale: true };
            console.log(`${s.eventsProcessed} ${s.duplicatesDiscarded} ${s.deadLettered} ${s.stale}`);
        });' "$SOURCE_TEAM"
}

freshness() {
    curl -fsS "${HEADERS[@]}" "${BASE_URL}/api/reports/health/freshness"
}

# Publica un registro "key|value" en el topic de T03.
publish() {
    printf '%s\n' "$1" | docker exec -i "$KAFKA_CONTAINER" kafka-console-producer \
        --bootstrap-server localhost:9092 --topic "$TOPIC" \
        --property parse.key=true --property key.separator='|' > /dev/null
}

step() {
    printf '\n== %s\n' "$1"
}

step "Chequeos previos"
docker inspect -f '{{.State.Running}}' "$KAFKA_CONTAINER" > /dev/null \
    || { echo "No encuentro el contenedor ${KAFKA_CONTAINER}. ¿Levantaste el docker compose?"; exit 1; }
freshness > /dev/null \
    || { echo "El backoffice no responde en ${BASE_URL}/api/reports/health/freshness."; exit 1; }
for topic in "$TOPIC" "${TOPIC}.DLT"; do
    docker exec "$KAFKA_CONTAINER" kafka-topics --bootstrap-server localhost:9092 \
        --create --if-not-exists --topic "$topic" --partitions 1 --replication-factor 1 > /dev/null
done
echo "Kafka, backoffice y topics listos."

read -r before_processed before_duplicates before_dlt _ <<< "$(freshness | t03_counters)"
echo "Antes: procesados=${before_processed} duplicados=${before_duplicates} dlt=${before_dlt}"

EVENT_ID="$(uuid)"
NOW="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
VALID_EVENT="{\"eventId\":\"${EVENT_ID}\",\"eventType\":\"CHALLENGE_COMPLETED\",\"eventVersion\":1,\
\"timestamp\":\"${NOW}\",\"producer\":\"tema-03-desafios\",\"payload\":{\"intentoId\":\"int-demo\",\
\"desafioId\":\"des-demo\",\"studentId\":\"alu-demo\",\"courseId\":\"cur-demo\",\"resultado\":\"APROBADO\",\
\"xpGanada\":240}}"

step "1. Publico CHALLENGE_COMPLETED (eventId ${EVENT_ID})"
publish "alu-demo|${VALID_EVENT}"

step "2. Reenvío el mismo evento (mismo eventId)"
publish "alu-demo|${VALID_EVENT}"

step "3. Publico un mensaje mal formado"
publish "alu-demo|{ esto no es json }"

step "Espero ${WAIT_SECONDS} s a que el backoffice consuma"
sleep "$WAIT_SECONDS"

read -r after_processed after_duplicates after_dlt after_stale <<< "$(freshness | t03_counters)"
delta_processed=$(( after_processed - before_processed ))
delta_duplicates=$(( after_duplicates - before_duplicates ))
delta_dlt=$(( after_dlt - before_dlt ))

step "Resultado de ${SOURCE_TEAM}"
echo "Procesados: ${before_processed} -> ${after_processed} (+${delta_processed})"
echo "Duplicados: ${before_duplicates} -> ${after_duplicates} (+${delta_duplicates})"
echo "DLT:        ${before_dlt} -> ${after_dlt} (+${delta_dlt})"
if [ "$after_stale" = "false" ]; then
    echo "Frescura:   al día"
else
    echo "Frescura:   desactualizado"
fi

if [ "$delta_processed" -eq 1 ] && [ "$delta_duplicates" -eq 1 ] && [ "$delta_dlt" -eq 1 ] \
        && [ "$after_stale" = "false" ]; then
    printf '\nOK: procesados +1, duplicados +1, DLT +1 y T03 al día.\n'
else
    printf '\nNO COINCIDE con lo esperado (+1, +1, +1 y al día). Si el backoffice tarda, probá con WAIT_SECONDS=15.\n'
    exit 1
fi
