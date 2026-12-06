#!/usr/bin/env bash
# Publica un CHALLENGE_COMPLETED de prueba en Kafka local y valida el flujo de
# publicación/lectura de una resolución con una sesión real del gateway.
# Está limitado deliberadamente a un broker loopback para evitar datos falsos
# en entornos compartidos.
set -Eeuo pipefail

readonly SCRIPT_NAME="${0##*/}"
readonly EVENT_PRODUCER="tema-03-challenges-service"
readonly TOPIC="challenges.events"
readonly API_PREFIX="${API_PREFIX:-/api/community}"
readonly KAFKA_BOOTSTRAP_SERVERS="${KAFKA_SERVERS:-${KAFKA_BOOTSTRAP_SERVERS:-localhost:9094}}"
GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
readonly EVENT_TIMEOUT_SECONDS="${EVENT_TIMEOUT_SECONDS:-45}"

usage() {
    cat <<EOF
Uso:
  STUDENT_COOKIE_JAR=./alumno.txt COHORT_ID=<uuid> STUDENT_ID=<uuid> \\
  FORUM_ID=<uuid> CHALLENGE_ID=<uuid> $SCRIPT_NAME

Variables requeridas:
  STUDENT_COOKIE_JAR   Cookie jar fu_at de un alumno validado en la cohorte.
  COHORT_ID            UUID de la cohorte; se envía como id_course según contrato.
  STUDENT_ID           UUID del mismo alumno autenticado en el cookie jar.
  FORUM_ID             UUID de un foro activo de esa cohorte.
  CHALLENGE_ID         UUID de un desafío PUBLISHED en el catálogo del equipo.

Variables opcionales:
  GATEWAY_URL                  Gateway local (default: http://localhost:8080).
  KAFKA_SERVERS                Broker local (default: localhost:9094, como la plataforma).
  KAFKA_BOOTSTRAP_SERVERS      Alias compatible si KAFKA_SERVERS no está definido.
  API_PREFIX                  Prefijo de comunidad (default: /api/community).
  EVENT_TIMEOUT_SECONDS       Segundos para esperar al consumidor (default: 45).

Seguridad: el broker debe estar en localhost, 127.0.0.0/8 o ::1. No apuntar
este productor de prueba a un cluster compartido o remoto.

El alumno debe poder publicar una resolución de ese desafío después del evento.
Según D18, el evento no hace visibles resoluciones escritas por otros alumnos.
EOF
}

fail() {
    printf 'ERROR: %s\n' "$1" >&2
    exit 1
}

require_value() {
    local name="$1"
    local value="${!name:-}"
    [[ -n "$value" ]] || fail "Falta la variable requerida $name. Usá --help para ver el uso."
}

require_uuid() {
    local name="$1"
    local value="${!name}"
    [[ "$value" =~ ^[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}$ ]] \
        || fail "$name debe ser un UUID válido."
}

is_loopback_broker() {
    [[ "$KAFKA_BOOTSTRAP_SERVERS" != *,* ]] || return 1
    local host
    if [[ "$KAFKA_BOOTSTRAP_SERVERS" == \[* ]]; then
        host="${KAFKA_BOOTSTRAP_SERVERS%%]*}"
        host="${host#\[}"
    else
        host="${KAFKA_BOOTSTRAP_SERVERS%%:*}"
    fi
    [[ "$host" == "localhost" || "$host" == "::1" || "$host" =~ ^127\.[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}$ ]]
}

is_loopback_gateway() {
    [[ "$GATEWAY_URL" =~ ^https?:// ]] || return 1
    local authority="${GATEWAY_URL#*://}"
    local host="${authority%%/*}"
    host="${host%%:*}"
    [[ "$host" == "localhost" || "$host" =~ ^127\.[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}$ ]]
}

request() {
    local method="$1"
    local url="$2"
    local body_file="$3"
    shift 3
    curl --silent --show-error --connect-timeout 5 --max-time 20 \
        --cookie "$STUDENT_COOKIE_JAR" \
        --output "$body_file" --write-out '%{http_code}' \
        --request "$method" "$url" "$@"
}

[[ "${1:-}" != "--help" && "${1:-}" != "-h" ]] || { usage; exit 0; }
require_value STUDENT_COOKIE_JAR
require_value COHORT_ID
require_value STUDENT_ID
require_value FORUM_ID
require_value CHALLENGE_ID
require_uuid COHORT_ID
require_uuid STUDENT_ID
require_uuid FORUM_ID
require_uuid CHALLENGE_ID
[[ -r "$STUDENT_COOKIE_JAR" ]] || fail "No se puede leer STUDENT_COOKIE_JAR."
[[ "$EVENT_TIMEOUT_SECONDS" =~ ^[1-9][0-9]*$ ]] || fail "EVENT_TIMEOUT_SECONDS debe ser un entero positivo."
is_loopback_broker || fail "Broker no local rechazado ($KAFKA_BOOTSTRAP_SERVERS). Este script solo publica en loopback."
is_loopback_gateway || fail "Gateway no local rechazado ($GATEWAY_URL). Este script solo opera sobre loopback."

for command_name in curl jq kafka-console-producer uuidgen; do
    command -v "$command_name" >/dev/null 2>&1 || fail "No está instalado el comando requerido: $command_name."
done

GATEWAY_URL="${GATEWAY_URL%/}"
readonly BASE_URL="$GATEWAY_URL$API_PREFIX"
readonly RESOLUTION_TITLE="Resolución e2e $(uuidgen)"
readonly EVENT_ID="$(uuidgen)"
readonly TEMP_DIR="$(mktemp -d)"
trap 'rm -f "$TEMP_DIR/before.json" "$TEMP_DIR/community.json" "$TEMP_DIR/precheck.json" "$TEMP_DIR/cleanup.json" "$TEMP_DIR/create.json" "$TEMP_DIR/post.json"; rmdir "$TEMP_DIR"' EXIT

readonly BEFORE_BODY="$TEMP_DIR/before.json"
readonly COMMUNITY_BODY="$TEMP_DIR/community.json"
readonly PRECHECK_BODY="$TEMP_DIR/precheck.json"
readonly CLEANUP_BODY="$TEMP_DIR/cleanup.json"
readonly CREATE_BODY="$TEMP_DIR/create.json"
readonly POST_BODY="$TEMP_DIR/post.json"

# Primero comprueba el estado negativo: antes del evento, el alumno no tiene
# derecho a publicar una resolución propia para este desafío.
printf '1/4 Validando que el gateway y la sesión del alumno respondan...\n'
http_code="$(request GET "$BASE_URL/cohorts/$COHORT_ID" "$COMMUNITY_BODY")" \
    || fail "No se pudo inicializar o consultar la comunidad en $GATEWAY_URL."
[[ "$http_code" == "200" ]] || fail "La comunidad no está disponible (HTTP $http_code)."
http_code="$(request GET "$BASE_URL/cohorts/$COHORT_ID/me" "$BEFORE_BODY")" \
    || fail "No se pudo consultar la comunidad en $GATEWAY_URL."
[[ "$http_code" == "200" ]] || fail "La sesión no puede consultar la cohorte (HTTP $http_code)."

printf '2/4 Confirmando que la publicación está bloqueada antes del evento...\n'
http_code="$(request POST "$BASE_URL/forums/$FORUM_ID/posts" "$PRECHECK_BODY" \
    --header 'Content-Type: application/json' \
    --data "$(jq -n --arg title "$RESOLUTION_TITLE" --arg challenge "$CHALLENGE_ID" \
        '{title:$title,content_markdown:"Prueba local de visibilidad por evento.",tags:["e2e-resolucion"],post_type:"CHALLENGE_RESOLUTION",challenge_id:$challenge}')")" \
    || fail "No se pudo consultar el endpoint de publicación."
if [[ "$http_code" == "201" ]]; then
    precheck_post_id="$(jq -er '.id' "$PRECHECK_BODY")" \
        || fail "El prechequeo creó una publicación, pero no devolvió su id; revisá el foro antes de continuar."
    [[ "$precheck_post_id" =~ ^[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}$ ]] \
        || fail "El prechequeo creó una publicación con un id inválido; revisá el foro antes de continuar."
    cleanup_status="$(request DELETE "$BASE_URL/posts/$precheck_post_id" "$CLEANUP_BODY")" \
        || fail "El prechequeo creó $precheck_post_id y no se pudo eliminar; revisá esa publicación manualmente."
    [[ "$cleanup_status" == "204" ]] \
        || fail "El prechequeo creó $precheck_post_id y la limpieza devolvió HTTP $cleanup_status; revisá esa publicación manualmente."
    fail "El alumno ya podía publicar antes del evento; se eliminó lógicamente $precheck_post_id. Usá otro alumno, desafío o cohorte para una prueba negativa."
fi
[[ "$http_code" == "403" ]] \
    || fail "Se esperaba HTTP 403 antes del evento; se recibió HTTP $http_code. Revisá el desafío y el estado inicial."

# El envelope sigue CONTRATOS-EVENTOS.md: versionado, productor autorizado,
# timestamp UTC y payload snake_case. La clave Kafka es id_user.
event_json="$(jq -cn \
    --arg event_id "$EVENT_ID" \
    --arg timestamp "$(date -u '+%Y-%m-%dT%H:%M:%SZ')" \
    --arg user_id "$STUDENT_ID" \
    --arg challenge_id "$CHALLENGE_ID" \
    --arg cohort_id "$COHORT_ID" \
    --arg producer "$EVENT_PRODUCER" \
    '{event_id:$event_id,event_type:"CHALLENGE_COMPLETED",event_version:1,timestamp:$timestamp,producer:$producer,payload:{id_user:$user_id,challenge_id:$challenge_id,id_course:$cohort_id}}')"

printf '3/4 Publicando CHALLENGE_COMPLETED en %s (broker local %s)...\n' "$TOPIC" "$KAFKA_BOOTSTRAP_SERVERS"
printf '%s\t%s\n' "$STUDENT_ID" "$event_json" | kafka-console-producer \
    --bootstrap-server "$KAFKA_BOOTSTRAP_SERVERS" \
    --topic "$TOPIC" \
    --property 'parse.key=true' \
    --property $'key.separator=\t' \
    || fail "Kafka rechazó el evento de prueba."

# El comando de publicación confirma el broker; este ciclo confirma el efecto
# observable del consumidor sin consultar directamente la base de datos.
printf '4/4 Esperando el efecto y verificando publicación y lectura de la resolución...\n'
deadline=$((SECONDS + EVENT_TIMEOUT_SECONDS))
while (( SECONDS < deadline )); do
    http_code="$(request POST "$BASE_URL/forums/$FORUM_ID/posts" "$CREATE_BODY" \
        --header 'Content-Type: application/json' \
        --data "$(jq -n --arg title "$RESOLUTION_TITLE" --arg challenge "$CHALLENGE_ID" \
            '{title:$title,content_markdown:"Prueba local de visibilidad por evento.",tags:["e2e-resolucion"],post_type:"CHALLENGE_RESOLUTION",challenge_id:$challenge}')")" \
        || fail "No se pudo consultar el endpoint de publicación."

    if [[ "$http_code" == "201" ]]; then
        break
    fi
    if [[ "$http_code" != "403" ]]; then
        fail "La publicación devolvió HTTP $http_code; se esperaba 403 hasta procesar el evento y luego 201."
    fi
    sleep 2
done
[[ "${http_code:-}" == "201" ]] || fail "El consumidor no habilitó la publicación en ${EVENT_TIMEOUT_SECONDS}s."

post_id="$(jq -er '.id' "$CREATE_BODY")" || fail "La respuesta 201 no contiene el id de la resolución."
[[ "$post_id" =~ ^[0-9a-fA-F-]{36}$ ]] || fail "El id de la resolución recibido no es un UUID."
http_code="$(request GET "$BASE_URL/posts/$post_id" "$POST_BODY")" \
    || fail "No se pudo consultar el detalle de la resolución publicada."
[[ "$http_code" == "200" ]] || fail "El alumno no pudo leer su resolución (HTTP $http_code)."
jq -e --arg post_id "$post_id" --arg title "$RESOLUTION_TITLE" \
    '.id == $post_id and .title == $title and .post_type == "CHALLENGE_RESOLUTION"' \
    "$POST_BODY" >/dev/null || fail "El detalle devuelto no coincide con la resolución publicada."

printf 'OK: CHALLENGE_COMPLETED (%s) permitió publicar y leer la resolución %s como alumno.\n' "$EVENT_ID" "$post_id"
printf 'Nota D18: este evento no libera las resoluciones de otros autores.\n'
