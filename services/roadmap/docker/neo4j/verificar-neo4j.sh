#!/bin/sh
# Verifica el Neo4j del compose local (T-16.1): que esté sano, que la consola web responda, que el
# modelo de docs/T-16-4-MODELO-GRAFO.md se cargue y responda lo esperado y, con --persistencia,
# que los datos sobrevivan a recrear el contenedor.
#
# Uso, desde cualquier carpeta del repo (en Windows, con Git Bash):
#   sh docker/neo4j/verificar-neo4j.sh                  # salud, consola y modelo de ejemplo
#   sh docker/neo4j/verificar-neo4j.sh --persistencia   # además, recrea el contenedor y vuelve a leer
#   sh docker/neo4j/verificar-neo4j.sh --conservar      # deja los datos de ejemplo cargados
#
# Credenciales: NEO4J_USER y NEO4J_PASSWORD, con los mismos valores por defecto que el compose.
# Sale con 0 si todo está bien y con 1 en la primera verificación que falla.

set -eu

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
COMPOSE_FILE="$ROOT/docker/docker-compose.yml"
EJEMPLO="$ROOT/docker/neo4j/ejemplo-modelo.cypher"
NEO4J_USER=${NEO4J_USER:-neo4j}
NEO4J_PASSWORD=${NEO4J_PASSWORD:-demo-fxevCBrq9W}
CONSOLA_URL=${NEO4J_BROWSER_URL:-http://localhost:7474}
ESPERA_MAXIMA=${NEO4J_ESPERA_SEGUNDOS:-120}

PERSISTENCIA=false
CONSERVAR=false
for arg in "$@"; do
    case "$arg" in
        --persistencia) PERSISTENCIA=true ;;
        --conservar) CONSERVAR=true ;;
        *) echo "Opción desconocida: $arg" >&2; exit 2 ;;
    esac
done

compose() {
    docker compose -f "$COMPOSE_FILE" "$@"
}

ok() {
    echo "  [ok] $1"
}

falla() {
    echo "  [falla] $1" >&2
    exit 1
}

# Corre una consulta y devuelve las filas sin el encabezado ni las comillas de --format plain.
cypher() {
    compose exec -T neo4j cypher-shell -u "$NEO4J_USER" -p "$NEO4J_PASSWORD" --format plain "$1" \
        | tail -n +2 | tr -d '"\r'
}

# Compara el resultado de una consulta con el esperado (una fila por línea, en orden).
esperar_resultado() {
    descripcion=$1
    consulta=$2
    esperado=$3
    obtenido=$(cypher "$consulta")
    if [ "$obtenido" = "$esperado" ]; then
        ok "$descripcion"
    else
        echo "    esperado: $(echo "$esperado" | tr '\n' ' ')" >&2
        echo "    obtenido: $(echo "$obtenido" | tr '\n' ' ')" >&2
        falla "$descripcion"
    fi
}

esperar_sano() {
    contenedor=$(compose ps -q neo4j)
    [ -n "$contenedor" ] || falla "el servicio neo4j no está levantado (docker compose -f docker/docker-compose.yml up -d neo4j)"
    transcurrido=0
    while :; do
        estado=$(docker inspect --format '{{.State.Health.Status}}' "$contenedor")
        [ "$estado" = "healthy" ] && break
        [ "$transcurrido" -ge "$ESPERA_MAXIMA" ] && falla "neo4j sigue en '$estado' después de ${ESPERA_MAXIMA}s (ver: docker compose -f docker/docker-compose.yml logs neo4j)"
        sleep 5
        transcurrido=$((transcurrido + 5))
    done
    ok "contenedor healthy"
}

verificar_consola() {
    curl -fsS -o /dev/null "$CONSOLA_URL" || falla "Neo4j Browser no responde en $CONSOLA_URL"
    ok "Neo4j Browser responde en $CONSOLA_URL"
}

cargar_ejemplo() {
    compose exec -T neo4j cypher-shell -u "$NEO4J_USER" -p "$NEO4J_PASSWORD" < "$EJEMPLO" > /dev/null \
        || falla "no se pudo cargar $EJEMPLO"
    ok "roadmap de ejemplo cargado"
}

# Las consultas son las de docs/T-16-4-MODELO-GRAFO.md, filtradas a los ids de ejemplo.
verificar_modelo() {
    esperar_resultado "la sección tiene sus 6 nodos" \
        "MATCH (:Roadmap {id: 'ejemplo-r1'})-[:HAS_SECTION]->(:Section)-[:HAS_NODE]->(n:Node)
         WHERE n.deletedAt IS NULL RETURN count(n)" \
        "6"

    esperar_resultado "las reglas se aplanan en 3 aristas REQUIRES" \
        "MATCH (:Roadmap {id: 'ejemplo-r1'})-[:HAS_SECTION|HAS_SUBSECTION|HAS_NODE*1..3]->(target)
         MATCH (target)-[:UNLOCKED_BY]->(:Rule)-[ops:HAS_OPERAND*1..]->(source)
         WHERE NOT source:Rule AND source.deletedAt IS NULL AND all(op IN ops WHERE op.deletedAt IS NULL)
         RETURN source.id + '->' + target.id AS arista ORDER BY arista" \
        "ejemplo-n1->ejemplo-n4
ejemplo-n2->ejemplo-n4
ejemplo-n3->ejemplo-n4"

    esperar_resultado "completar el quiz destraba el ejercicio" \
        "MATCH (:Node {id: 'ejemplo-n2'})<-[ops:HAS_OPERAND*1..]-(:Rule)<-[:UNLOCKED_BY]-(unlocked)
         WHERE unlocked.deletedAt IS NULL AND all(op IN ops WHERE op.deletedAt IS NULL)
         RETURN DISTINCT unlocked.id" \
        "ejemplo-n4"

    esperar_resultado "las reglas de ejemplo no tienen ciclos" \
        "MATCH (n {id: 'ejemplo-n4'})
         RETURN EXISTS {
           MATCH (n)-[rels:UNLOCKED_BY|HAS_OPERAND*1..]->(n)
           WHERE all(rel IN rels WHERE rel.deletedAt IS NULL)
         } AS hasCycle" \
        "FALSE"

    esperar_resultado "RELATED_TO no cuenta como requisito" \
        "MATCH (:Node {id: 'ejemplo-n3'})<-[ops:HAS_OPERAND*1..]-(:Rule)<-[:UNLOCKED_BY]-(unlocked)
         RETURN count(DISTINCT unlocked) AS destraba" \
        "1"
}

# Borrar el contenedor (no el volumen) y crearlo de nuevo prueba que los datos viven en neo4j_data.
verificar_persistencia() {
    compose rm -sf neo4j > /dev/null 2>&1
    compose up -d neo4j > /dev/null 2>&1
    ok "contenedor recreado"
    esperar_sano
    esperar_resultado "los datos sobreviven a recrear el contenedor" \
        "MATCH (n:Node) WHERE n.id STARTS WITH 'ejemplo-' RETURN count(n)" \
        "6"
}

limpiar() {
    cypher "MATCH (x) WHERE x.id STARTS WITH 'ejemplo-' DETACH DELETE x" > /dev/null
    ok "datos de ejemplo borrados"
}

echo "Verificando Neo4j del compose local"
esperar_sano
verificar_consola
cargar_ejemplo
verificar_modelo
if [ "$PERSISTENCIA" = true ]; then
    verificar_persistencia
fi
if [ "$CONSERVAR" = true ]; then
    ok "datos de ejemplo conservados: abrí $CONSOLA_URL para verlos"
else
    limpiar
fi
echo "Neo4j listo."
