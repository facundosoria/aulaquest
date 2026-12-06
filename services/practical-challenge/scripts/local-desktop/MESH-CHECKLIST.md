# Arranque en modo real (mesh): checklist

Script: `scripts/local-desktop/run-backend-mesh.sh` (config en `scripts/local-desktop/.env.mesh`, no versionado; plantilla `mesh.env.example`).

## Qué pedirle a cada equipo (no se implementa de nuestro lado)
- **Plataforma / gateway:** acceso a la tailnet para el servicio y los desktops; direcciones de Eureka, gateway, JWKS y Kafka;
  confirmar que las rutas `/api/practical-challenge/assessment/**` estén completas (validar el JWT de Users `aud=practical-challenge-service`,
  inyectar attempt id y scopes `assessment.git`/`assessment.ingest`, `X-Forwarded-For`) y sumar la familia
  `/assessment/sessions/{id}/stack-layer/**`; client secret con los scopes de `services.yml`; confirmar que **no hay otra instancia**
  de `practical-challenge-service` en Eureka (reparte tráfico y parte los datos).
- **Users:** emisión de tokens de assessment (`users.assessment.issue`) y JWKS.
- **engine-challenge (g09):** configurar `APP_PRACTICAL_CHALLENGE_SERVICE_ID` y `APP_PRACTICAL_CHALLENGE_SCOPE` (hoy vacíos) para que nos llame.
- **sandbox (g08):** corrección de la entrega (resultado por Kafka `sandbox.events`).
- **Custodio de la GitHub App / bot:** credenciales (App id, instalación, clave) o repositorios ya creados.
- **Vault:** clave de firma de imágenes y manifiestos (el desktop empaquetado rechaza `keyId: dev-only`).

## Antes de arrancar
1. `tailscale up` y verificar que se alcanza Eureka/gateway/Kafka.
2. `mvn -DskipTests package` → `target/tpi-practical-challenge-*.jar`.
3. Copiar `mesh.env.example` a `.env.mesh` y completarlo (sin `<placeholders>`; el script lo valida).
4. Postgres alcanzable; Flyway activo (`SPRING_FLYWAY_ENABLED=true`).
5. Volumen de capas del stack con `manifests/<arch>.json` y `blobs/<sha256>` (lo llena CI).

## Después de arrancar
- El servicio aparece **una sola vez** en Eureka con IP `100.x`.
- `GET <gateway>/api/practical-challenge/public/ping` → 200.
- Flujo real desde un desktop apuntado a `API_GATEWAY_URL=<gateway>`: pairing → consentimiento → preparar (capa del stack) →
  clon → editar → push → submit → `ATTEMPT_FINALIZED` en `challenges.events`.
- Nunca hay mocks activos: el log de arranque no debe incluir `MockStartupWarning`.
