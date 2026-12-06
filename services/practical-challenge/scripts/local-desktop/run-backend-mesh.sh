#!/usr/bin/env bash
# Runs the backend in REAL mode against the platform mesh (Tailscale): real Eureka/gateway/JWKS/Kafka, GitHub App
# for the repositories, no demo seeding and no assessment mocks. Configuration comes from an UNVERSIONED file:
#   scripts/local-desktop/.env.mesh   (template: mesh.env.example). Secrets never live in the repository.
# Needs: target/tpi-practical-challenge-*.jar, Tailscale up with access to the tailnet, Postgres reachable.
set -euo pipefail
cd "$(dirname "$0")/../.."
ENV_FILE=${MESH_ENV_FILE:-scripts/local-desktop/.env.mesh}
[ -f "$ENV_FILE" ] || { echo "run-backend-mesh: missing $ENV_FILE (copy scripts/local-desktop/mesh.env.example)" >&2; exit 1; }
set -a; . "$ENV_FILE"; set +a

required=(EUREKA_URL GATEWAY_URL JWKS_URL KAFKA_BOOTSTRAP APP_CLIENT_SECRET ASSESSMENT_PAIRING_PEPPER ASSESSMENT_STACK_IMAGE
  GIT_GITHUB_APP_ID GIT_GITHUB_INSTALLATION_ID GIT_GITHUB_ORGANIZATION SPRING_DATASOURCE_URL SPRING_DATASOURCE_USERNAME SPRING_DATASOURCE_PASSWORD)
missing=()
for name in "${required[@]}"; do [ -n "${!name:-}" ] || missing+=("$name"); done
[ -n "${GIT_GITHUB_PRIVATE_KEY_PATH:-}${GIT_GITHUB_PRIVATE_KEY_REF:-}" ] || missing+=("GIT_GITHUB_PRIVATE_KEY_PATH|GIT_GITHUB_PRIVATE_KEY_REF")
if [ ${#missing[@]} -gt 0 ]; then echo "run-backend-mesh: unset variables: ${missing[*]}" >&2; exit 1; fi
case "$EUREKA_URL$GATEWAY_URL$JWKS_URL" in *"<"*) echo "run-backend-mesh: $ENV_FILE still has <placeholders>" >&2; exit 1;; esac

# Real mode: no demo data, no mocks, Kafka on, the service registers in Eureka with its tailnet (100.x) address.
export SPRING_PROFILES_ACTIVE=${SPRING_PROFILES_ACTIVE:-prod}
export APP_DEMO_ENABLED=false ASSESSMENT_ENABLED=true ASSESSMENT_MOCK_ENABLED=false ASSESSMENT_MOCK_IN_MEMORY_EVENTS=false
export EUREKA_CLIENT_ENABLED=true EVENTS_KAFKA_ENABLED=true
export SERVER_PORT=${SERVER_PORT:-8094}
export SPRING_FLYWAY_ENABLED=${SPRING_FLYWAY_ENABLED:-true}

if command -v tailscale >/dev/null 2>&1 && ! tailscale status >/dev/null 2>&1; then
  echo "run-backend-mesh: tailscale is installed but not connected (run: tailscale up)" >&2; exit 1
fi
exec java -jar target/tpi-practical-challenge-*.jar
