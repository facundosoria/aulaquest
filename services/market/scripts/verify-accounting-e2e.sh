#!/usr/bin/env bash
# =============================================================================
# US-5231 T04: Verificación automatizada de compra punta a punta contra Accounting
# =============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
COMPOSE_FILE="${REPO_DIR}/.compose/docker-compose.accounting.yml"
EVIDENCE_DIR="${REPO_DIR}/docs/evidence"
EVIDENCE_FILE="${EVIDENCE_DIR}/us-5231-t04-evidence.md"
ACCOUNTING_DIR="${ACCOUNTING_DIR:-${REPO_DIR}/../tpi-accounting}"
CLEANUP_VOLUMES="${CLEANUP_VOLUMES:-true}"

mkdir -p "${EVIDENCE_DIR}"

if [ -z "${DOCKER_HOST:-}" ]; then
    if [ -S "/run/user/$(id -u)/podman/podman.sock" ]; then
        export DOCKER_HOST="unix:///run/user/$(id -u)/podman/podman.sock"
    fi
fi

CONTAINER_CLI="${CONTAINER_CLI:-}"
if [ -z "${CONTAINER_CLI}" ]; then
    if command -v docker >/dev/null 2>&1; then
        CONTAINER_CLI="docker"
    elif command -v podman >/dev/null 2>&1; then
        CONTAINER_CLI="podman"
    else
        echo "ERROR: Neither docker nor podman found in PATH." >&2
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
        echo "ERROR: Neither docker compose nor docker-compose found in PATH." >&2
        exit 1
    fi
fi

echo "========================================================================"
echo "US-5231 T04: Test Runner E2E Mercado <-> Accounting"
echo "Container runtime: ${CONTAINER_CLI} | Compose tool: ${COMPOSE_CMD}"
echo "========================================================================"

# Función de limpieza estricta (siempre se ejecuta al salir)
cleanup() {
    echo ""
    echo "==> [CLEANUP] Deteniendo y limpiando contenedores..."
    if [ "${CLEANUP_VOLUMES}" = "true" ]; then
        ${COMPOSE_CMD} -f "${COMPOSE_FILE}" down -v --remove-orphans >/dev/null 2>&1 || true
    else
        ${COMPOSE_CMD} -f "${COMPOSE_FILE}" down --remove-orphans >/dev/null 2>&1 || true
    fi
    echo "==> [CLEANUP] Entorno completamente limpio. Ningún contenedor en ejecución."
}
trap cleanup EXIT INT TERM

# 1. Asegurar que las imágenes existan
echo "==> [1/6] Verificando imágenes locales..."
if ! ${CONTAINER_CLI} image inspect tpi-market:latest >/dev/null 2>&1; then
    echo "Construyendo imagen tpi-market:latest..."
    ${CONTAINER_CLI} build -t tpi-market:latest -f "${REPO_DIR}/Dockerfile" "${REPO_DIR}"
fi
if ! ${CONTAINER_CLI} image inspect tpi-accounting:latest >/dev/null 2>&1; then
    if [ -d "${ACCOUNTING_DIR}" ]; then
        echo "Construyendo imagen tpi-accounting:latest desde ${ACCOUNTING_DIR}..."
        ${CONTAINER_CLI} build -t tpi-accounting:latest -f "${ACCOUNTING_DIR}/Dockerfile" "${ACCOUNTING_DIR}"
    else
        echo "ERROR: Imagen tpi-accounting:latest no encontrada y no existe ${ACCOUNTING_DIR}." >&2
        echo "Por favor construye tpi-accounting:latest previamente o exporta ACCOUNTING_DIR." >&2
        exit 1
    fi
fi

# 2. Levantar el stack de servicios
echo "==> [2/6] Levantando stack con ${COMPOSE_CMD}..."
${COMPOSE_CMD} -f "${COMPOSE_FILE}" up -d

# 3. Esperar que Kafka y tópicos estén listos
echo "==> [3/6] Esperando inicialización de Kafka y creación de tópicos..."
KAFKA_READY=0
for i in $(seq 1 40); do
    if ${COMPOSE_CMD} -f "${COMPOSE_FILE}" exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list 2>/dev/null | grep -q "accounting.events"; then
        echo "    Kafka listo con tópicos canónicos creados."
        KAFKA_READY=1
        break
    fi
    sleep 2
done
if [ "$KAFKA_READY" -ne 1 ]; then
    echo "ERROR: Kafka no estuvo listo a tiempo."
    exit 1
fi

# Esperar que Accounting esté UP
echo "==> Esperando que Accounting responda UP en Actuator..."
ACCOUNTING_READY=0
for i in $(seq 1 60); do
    if curl -s http://localhost:8091/actuator/health 2>/dev/null | grep -q "UP"; then
        echo "    Accounting está UP."
        ACCOUNTING_READY=1
        break
    fi
    sleep 2
done
if [ "$ACCOUNTING_READY" -ne 1 ]; then
    echo "ERROR: Accounting no levantó a tiempo. Logs:"
    ${COMPOSE_CMD} -f "${COMPOSE_FILE}" logs accounting
    exit 1
fi

# Esperar que el seed de cuentas en MySQL se haya completado
echo "==> Esperando seed de cuentas en Accounting MySQL..."
SEED_READY=0
for i in $(seq 1 30); do
    if ${COMPOSE_CMD} -f "${COMPOSE_FILE}" exec -T accounting-db mysql -u accounting -paccounting -e "SELECT 1 FROM accounting.student_accounts WHERE student_id='student-101';" 2>/dev/null | grep -q "1"; then
        echo "    Cuentas de prueba sembradas en MySQL."
        SEED_READY=1
        break
    fi
    sleep 2
done
if [ "$SEED_READY" -ne 1 ]; then
    echo "ERROR: Seed de cuentas de Accounting falló."
    exit 1
fi

# Esperar que Mercado esté UP
echo "==> Esperando que Mercado responda UP en Actuator..."
MARKET_READY=0
for i in $(seq 1 60); do
    if curl -s http://localhost:8085/actuator/health 2>/dev/null | grep -q "UP"; then
        echo "    Mercado está UP."
        MARKET_READY=1
        break
    fi
    sleep 2
done
if [ "$MARKET_READY" -ne 1 ]; then
    echo "ERROR: Mercado no levantó a tiempo. Logs:"
    ${COMPOSE_CMD} -f "${COMPOSE_FILE}" logs market
    exit 1
fi

echo "==> Todos los servicios están en línea y saludables."

# 4. Obtener ID de la oferta ITEM-PLACEHOLDER-1 en el catálogo de Mercado
echo "==> [4/6] Consultando vitrina de ofertas en Mercado..."
CATALOG_JSON=$(curl -s \
  -H "X-Principal-Type: user" \
  -H "X-User-Id: student-101" \
  -H "X-User-Roles: STUDENT" \
  http://localhost:8084/api/market/courses/COURSE_PROG4_2026/catalog)

OFFER_ID_PLACEHOLDER_1=$(echo "${CATALOG_JSON}" | jq -r '.[] | select(.template_id == "ITEM-PLACEHOLDER-1") | .id // empty' | head -n1)
if [ -z "${OFFER_ID_PLACEHOLDER_1}" ]; then
    echo "ERROR: No se encontró la oferta con template_id 'ITEM-PLACEHOLDER-1' en el catálogo de COURSE_PROG4_2026." >&2
    echo "Respuesta del catálogo: ${CATALOG_JSON}" >&2
    exit 1
fi
echo "    Oferta ITEM-PLACEHOLDER-1 identificada con ID: ${OFFER_ID_PLACEHOLDER_1}"

# =============================================================================
# CASO 1: COMPRA EXITOSA (student-101, saldo suficiente: 1000 monedas)
# =============================================================================
echo ""
echo "------------------------------------------------------------------------"
echo "CASO 1: Compra Exitosa (student-101 -> 150 monedas por ITEM-PLACEHOLDER-1)"
echo "------------------------------------------------------------------------"
INITIAL_BAL_1=$(${COMPOSE_CMD} -f "${COMPOSE_FILE}" exec -T accounting-db mysql -N -s -u accounting -paccounting -e "SELECT total_balance FROM accounting.student_accounts WHERE student_id='student-101';")
echo "Saldo inicial student-101: ${INITIAL_BAL_1} monedas"

IDEMPOTENCY_KEY_1="e2e-buy-success-$(date +%s)"
ORDER_BODY_1=$(jq -n --argjson offer "$OFFER_ID_PLACEHOLDER_1" --arg key "$IDEMPOTENCY_KEY_1" '{"offer_id": $offer, "idempotency_key": $key}')
ORDER_RESP_1=$(curl -s -X POST http://localhost:8084/api/market/courses/COURSE_PROG4_2026/orders \
  -H "Content-Type: application/json" \
  -H "X-Principal-Type: user" \
  -H "X-User-Id: student-101" \
  -H "X-User-Roles: STUDENT" \
  -d "${ORDER_BODY_1}")

ORDER_ID_1=$(echo "${ORDER_RESP_1}" | jq -r '.order_id // .orderId // empty')
if [ -z "${ORDER_ID_1}" ]; then
    echo "ERROR al crear orden 1. Respuesta de Mercado: ${ORDER_RESP_1}"
    exit 1
fi
echo "Orden creada: ID=${ORDER_ID_1}"

echo "Esperando que la orden avance a CONFIRMED a través de la saga con Accounting..."
STATUS_1="UNKNOWN"
for i in $(seq 1 30); do
    SSE_DATA=$(curl -s --max-time 5 -H "X-Principal-Type: user" -H "X-User-Id: student-101" -H "X-User-Roles: STUDENT" "http://localhost:8084/api/market/orders/stream/${ORDER_ID_1}" || true)
    STATUS_1=$(echo "${SSE_DATA}" | grep "data:" | sed 's/data://' | jq -r '.status // empty' || true)
    echo "    Polling orden ${ORDER_ID_1}: ${STATUS_1}"
    if [ "${STATUS_1}" = "CONFIRMED" ]; then
        break
    fi
    sleep 1
done

if [ "${STATUS_1}" != "CONFIRMED" ]; then
    echo "ERROR: Orden 1 no llegó a CONFIRMED (estado actual: ${STATUS_1}). Logs relevantes:"
    echo "--- LOGS ACCOUNTING ---"
    ${COMPOSE_CMD} -f "${COMPOSE_FILE}" logs accounting | tail -n 40
    echo "--- LOGS MARKET ---"
    ${COMPOSE_CMD} -f "${COMPOSE_FILE}" logs market | tail -n 40
    exit 1
fi

FINAL_BAL_1=$(${COMPOSE_CMD} -f "${COMPOSE_FILE}" exec -T accounting-db mysql -N -s -u accounting -paccounting -e "SELECT total_balance FROM accounting.student_accounts WHERE student_id='student-101';")
HOLD_ROW_1=$(${COMPOSE_CMD} -f "${COMPOSE_FILE}" exec -T accounting-db mysql -N -s -u accounting -paccounting -e "SELECT id, status, amount FROM accounting.coin_holds WHERE account_id='c0000000-0000-0000-0000-000000000101' ORDER BY created_datetime DESC LIMIT 1;")
ITEM_ROW_1=$(${COMPOSE_CMD} -f "${COMPOSE_FILE}" exec -T accounting-db mysql -N -s -u accounting -paccounting -e "SELECT id, catalog_item_id, item_name, status, max_charges, remaining_uses FROM accounting.inventory_items WHERE account_id='c0000000-0000-0000-0000-000000000101' LIMIT 1;")

echo "Saldo final student-101: ${FINAL_BAL_1} monedas (Esperado: 850.00)"
echo "Coin Hold en Accounting: ${HOLD_ROW_1}"
echo "Inventario en Accounting: ${ITEM_ROW_1}"

if [ "${FINAL_BAL_1}" != "850.00" ]; then
    echo "ERROR: Saldo final student-101 no coincide (obtenido: ${FINAL_BAL_1}, esperado: 850.00)"
    exit 1
fi
if [ -z "${ITEM_ROW_1}" ]; then
    echo "ERROR: Ítem no fue acreditado en el inventario de Accounting para student-101"
    exit 1
fi

# =============================================================================
# CASO 2: SALDO INSUFICIENTE (student-poor-999, saldo: 5 monedas < 150 monedas)
# =============================================================================
echo ""
echo "------------------------------------------------------------------------"
echo "CASO 2: Saldo Insuficiente (student-poor-999 -> 5 monedas vs 150 monedas)"
echo "------------------------------------------------------------------------"
INITIAL_BAL_2=$(${COMPOSE_CMD} -f "${COMPOSE_FILE}" exec -T accounting-db mysql -N -s -u accounting -paccounting -e "SELECT total_balance FROM accounting.student_accounts WHERE student_id='student-poor-999';")
echo "Saldo inicial student-poor-999: ${INITIAL_BAL_2} monedas"

IDEMPOTENCY_KEY_2="e2e-buy-insufficient-$(date +%s)"
ORDER_BODY_2=$(jq -n --argjson offer "$OFFER_ID_PLACEHOLDER_1" --arg key "$IDEMPOTENCY_KEY_2" '{"offer_id": $offer, "idempotency_key": $key}')
ORDER_RESP_2=$(curl -s -X POST http://localhost:8084/api/market/courses/COURSE_PROG4_2026/orders \
  -H "Content-Type: application/json" \
  -H "X-Principal-Type: user" \
  -H "X-User-Id: student-poor-999" \
  -H "X-User-Roles: STUDENT" \
  -d "${ORDER_BODY_2}")

ORDER_ID_2=$(echo "${ORDER_RESP_2}" | jq -r '.order_id // .orderId // empty')
if [ -z "${ORDER_ID_2}" ]; then
    echo "ERROR al crear orden 2. Respuesta de Mercado: ${ORDER_RESP_2}"
    exit 1
fi
echo "Orden creada: ID=${ORDER_ID_2}"

echo "Esperando que la orden avance a REJECTED_INSUFFICIENT_FUNDS..."
STATUS_2="UNKNOWN"
REASON_2=""
for i in $(seq 1 30); do
    SSE_DATA2=$(curl -s --max-time 5 -H "X-Principal-Type: user" -H "X-User-Id: student-poor-999" -H "X-User-Roles: STUDENT" "http://localhost:8084/api/market/orders/stream/${ORDER_ID_2}" || true)
    STATUS_2=$(echo "${SSE_DATA2}" | grep "data:" | sed 's/data://' | jq -r '.status // empty' || true)
    REASON_2=$(echo "${SSE_DATA2}" | grep "data:" | sed 's/data://' | jq -r '.reason // empty' || true)
    echo "    Polling orden ${ORDER_ID_2}: ${STATUS_2} (reason: ${REASON_2})"
    if [ "${STATUS_2}" = "REJECTED_INSUFFICIENT_FUNDS" ] || [ "${STATUS_2}" = "CANCELLED" ]; then
        break
    fi
    sleep 1
done

if [ "${STATUS_2}" != "REJECTED_INSUFFICIENT_FUNDS" ]; then
    echo "ERROR: Orden 2 no llegó a REJECTED_INSUFFICIENT_FUNDS (estado actual: ${STATUS_2}). Logs relevantes:"
    echo "--- LOGS ACCOUNTING ---"
    ${COMPOSE_CMD} -f "${COMPOSE_FILE}" logs accounting | tail -n 40
    echo "--- LOGS MARKET ---"
    ${COMPOSE_CMD} -f "${COMPOSE_FILE}" logs market | tail -n 40
    exit 1
fi

FINAL_BAL_2=$(${COMPOSE_CMD} -f "${COMPOSE_FILE}" exec -T accounting-db mysql -N -s -u accounting -paccounting -e "SELECT total_balance FROM accounting.student_accounts WHERE student_id='student-poor-999';")
ITEM_COUNT_2=$(${COMPOSE_CMD} -f "${COMPOSE_FILE}" exec -T accounting-db mysql -N -s -u accounting -paccounting -e "SELECT count(*) FROM accounting.inventory_items WHERE account_id='c0000000-0000-0000-0000-000000000999';")

echo "Saldo final student-poor-999: ${FINAL_BAL_2} monedas (Esperado: 5.00, sin cambios)"
echo "Ítems creados para student-poor-999: ${ITEM_COUNT_2} (Esperado: 0)"

if [ "${FINAL_BAL_2}" != "5.00" ]; then
    echo "ERROR: Saldo final student-poor-999 fue modificado (obtenido: ${FINAL_BAL_2}, esperado: 5.00)"
    exit 1
fi
if [ "${ITEM_COUNT_2}" != "0" ]; then
    echo "ERROR: Se crearon ítems indebidos para student-poor-999 (cantidad: ${ITEM_COUNT_2})"
    exit 1
fi

# =============================================================================
# CASO 3: REENVÍO DUPLICADO / IDEMPOTENCIA
# =============================================================================
echo ""
echo "------------------------------------------------------------------------"
echo "CASO 3: Reenvío Duplicado e Idempotencia"
echo "------------------------------------------------------------------------"
DUP_ORDER_RESP=$(curl -s -X POST http://localhost:8084/api/market/courses/COURSE_PROG4_2026/orders \
  -H "Content-Type: application/json" \
  -H "X-Principal-Type: user" \
  -H "X-User-Id: student-101" \
  -H "X-User-Roles: STUDENT" \
  -d "${ORDER_BODY_1}")

DUP_ORDER_ID=$(echo "${DUP_ORDER_RESP}" | jq -r '.order_id // .orderId // empty')
echo "Respuesta ante solicitud duplicada (misma Idempotency-Key): orden ${DUP_ORDER_ID} (original: ${ORDER_ID_1})"

if [ "${DUP_ORDER_ID}" != "${ORDER_ID_1}" ]; then
    echo "ERROR: La orden duplicada no retornó la orden original (obtenido: ${DUP_ORDER_ID}, esperado: ${ORDER_ID_1})"
    exit 1
fi

DUP_BAL=$(${COMPOSE_CMD} -f "${COMPOSE_FILE}" exec -T accounting-db mysql -N -s -u accounting -paccounting -e "SELECT total_balance FROM accounting.student_accounts WHERE student_id='student-101';")
echo "Saldo student-101 tras reenvío duplicado: ${DUP_BAL} (sin doble descuento, esperado: 850.00)"

if [ "${DUP_BAL}" != "850.00" ]; then
    echo "ERROR: Saldo de student-101 cambió tras reenvío duplicado (obtenido: ${DUP_BAL}, esperado: 850.00)"
    exit 1
fi

PROCESSED_EVENTS_COUNT=$(${COMPOSE_CMD} -f "${COMPOSE_FILE}" exec -T accounting-db mysql -N -s -u accounting -paccounting -e "SELECT count(*) FROM accounting.processed_events;")
echo "Eventos procesados registrados en Accounting (idempotencia): ${PROCESSED_EVENTS_COUNT}"

# =============================================================================
# RECOLECCIÓN DE EVIDENCIA Y REGISTRO
# =============================================================================
echo ""
echo "==> [5/6] Generando archivo de evidencia: ${EVIDENCE_FILE}..."
cat <<EOF > "${EVIDENCE_FILE}"
# Evidencia de Pruebas Integradas Punta a Punta (E2E) con Accounting Real

- **Historia de Usuario**: US-5231 ([G11] — Pruebas integradas con Accounting)
- **Tarea**: T04 (#5235 - Probar la compra punta a punta contra Accounting real)
- **Fecha de Ejecución**: $(date -u +"%Y-%m-%dT%H:%M:%SZ")
- **Entorno**: Docker Compose (\`.compose/docker-compose.accounting.yml\`)
- **Transporte**: Apache Kafka 3.7.0 (KRaft)
- **Servicios Involucrados**:
  - \`tpi-market\` (Mercado, puerto 8084)
  - \`tpi-accounting\` (Accounting/Banco/Inventario, puerto 8090)
  - \`market-db\` (PostgreSQL 16)
  - \`accounting-db\` (MySQL 8.4)

---

## 1. Resumen de Ejecución de Casos

| Caso | Escenario | Resultado | Saldo Inicial | Saldo Final | Estado Orden | Inventario |
|---|---|:---:|:---:|:---:|:---:|:---:|
| **1** | Compra exitosa (\`student-101\`) | **PASÓ** | 1000.00 | ${FINAL_BAL_1} | \`${STATUS_1}\` | Acreditado (\`ITEM-PLACEHOLDER-1\`) |
| **2** | Saldo insuficiente (\`student-poor-999\`) | **PASÓ** | 5.00 | ${FINAL_BAL_2} | \`${STATUS_2}\` | Sin ítems |
| **3** | Reenvío duplicado (Idempotencia) | **PASÓ** | ${FINAL_BAL_1} | ${DUP_BAL} | \`CONFIRMED\` (Reutilizada) | Sin doble débito |

---

## 2. Detalle Caso 1: Compra Exitosa

- **Estudiante**: \`student-101\`
- **Curso**: \`COURSE_PROG4_2026\`
- **Oferta**: \`ITEM-PLACEHOLDER-1\` (Escudo Protector, precio: 150 monedas)
- **Idempotency-Key**: \`${IDEMPOTENCY_KEY_1}\`
- **Orden Generada**: \`#${ORDER_ID_1}\`
- **Flujo de la Saga**:
  1. Mercado emite \`HOLD_CREATE_REQUESTED\` en \`accounting.events\`.
  2. Accounting valida saldo (\`1000.00 >= 150.00\`), reserva saldo (\`reserved_balance: 150.00\`) y emite \`HOLD_CREATED\`.
  3. Mercado transiciona a \`ITEM_PROVISION_REQUESTED\` y, en la misma transacción, emite \`ITEM_CONFIRMED\` (DEC-020: \`maxCharges\` y \`applicableChallengeScope\` del escudo) en \`market.events\`.
  4. Accounting (\`ItemConfirmedInboundHandler\`) recibe \`ITEM_CONFIRMED\`, valida \`InventoryCatalog\` (\`ITEM-PLACEHOLDER-1\`), crea la fila en \`inventory_items\` y emite \`ITEM_CREDITED\` en \`accounting.events\`.
  5. Mercado aplica \`ITEM_CREDITED\` (\`AccountingItemCreditedEventHandler\`), transiciona a \`ITEM_PROVISIONED\` y emite \`HOLD_CONFIRM_REQUESTED\` a \`accounting.events\`.
  6. Accounting confirma retención, debita saldo (\`total_balance: 850.00\`, \`reserved_balance: 0.00\`) y emite \`HOLD_CONFIRMED\`.
  7. Mercado transiciona a \`CONFIRMED\` y emite \`PURCHASE_CONFIRMED\` a \`market.events\`.
- **Estado en Accounting MySQL**:
  - Hold: \`${HOLD_ROW_1}\`
  - Inventario: \`${ITEM_ROW_1}\`

---

## 3. Detalle Caso 2: Saldo Insuficiente

- **Estudiante**: \`student-poor-999\`
- **Curso**: \`COURSE_PROG4_2026\`
- **Oferta**: \`ITEM-PLACEHOLDER-1\` (Precio: 150 monedas)
- **Saldo Disponible**: \`5.00\` monedas
- **Idempotency-Key**: \`${IDEMPOTENCY_KEY_2}\`
- **Orden Generada**: \`#${ORDER_ID_2}\`
- **Flujo de la Saga**:
  1. Mercado emite \`HOLD_CREATE_REQUESTED\` en \`accounting.events\`.
  2. Accounting comprueba saldo disponible (\`5.00 < 150.00\`) y arroja \`InsufficientBalanceException\`.
  3. Accounting emite \`HOLD_REJECTED\` con \`reason: "INSUFFICIENT_BALANCE"\`.
  4. Mercado consume \`HOLD_REJECTED\` y transiciona la orden a \`REJECTED_INSUFFICIENT_FUNDS\`.
- **Verificación**:
  - Saldo en MySQL permanece en \`${FINAL_BAL_2}\` monedas (intacto).
  - Ítems en inventario: \`${ITEM_COUNT_2}\` (ningún ítem acreditado).

---

## 4. Detalle Caso 3: Reenvío Duplicado e Idempotencia

- **Reenvío**: Solicitud \`POST /api/market/courses/COURSE_PROG4_2026/orders\` con la misma \`Idempotency-Key: ${IDEMPOTENCY_KEY_1}\`.
- **Resultado en Mercado**: Retorna de forma idempotente la orden existente \`#${DUP_ORDER_ID}\` sin duplicar la creación.
- **Resultado en Accounting**: \`processed_events\` registró los identificadores de eventos procesados. Ningún reenvío generó doble débito; el saldo permanece en \`${DUP_BAL}\` monedas.

---

## 5. Logs Relevantes de los Servicios

### Accounting Audit Logs
\`\`\`
$(${COMPOSE_CMD} -f "${COMPOSE_FILE}" logs accounting | grep -E "accounting.audit|Credited item|HOLD_" | tail -n 25 || true)
\`\`\`

### Mercado Saga Logs
\`\`\`
$(${COMPOSE_CMD} -f "${COMPOSE_FILE}" logs market | grep -E "HOLD_|ITEM_|Order.*transition" | tail -n 25 || true)
\`\`\`
EOF

echo "==> [6/6] Evidencia generada exitosamente en ${EVIDENCE_FILE}."
echo ""
echo "========================================================================"
echo "PRUEBAS E2E COMPLETADAS EXITOSAMENTE."
echo "========================================================================"
