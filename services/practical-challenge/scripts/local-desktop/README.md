# Backend local para probar el desktop (solo desarrollo)

1. `mvn -B -DskipTests package`
2. Postgres: `docker run -d --name tpi-pg-local -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=practical_challenges -p 55432:5432 postgres:18`
   y aplicar las migraciones en orden (Flyway no corre con el perfil dev):
   `for f in $(ls src/main/resources/db/migration | sort -V); do docker exec -i tpi-pg-local psql -U postgres -d practical_challenges -v ON_ERROR_STOP=1 -q < src/main/resources/db/migration/$f; done`
3. `scripts/local-desktop/run-backend-local.sh` (puerto 8094, health en :8087).
4. `python3 scripts/local-desktop/gateway_stub.py 8095 http://127.0.0.1:8094` (stub del gateway: inyecta `X-Principal-Type: assessment`,
   `X-Attempt-Id` y `X-Assessment-Scopes` en las rutas privadas de assessment; sin verificar firma, solo local).
5. `scripts/local-desktop/mint-pairing-code.sh` imprime el código y el `launch_uri`.
6. El desktop apunta a `API_GATEWAY_URL=http://127.0.0.1:8095` (el stub), no a 8094.

Detener: `pkill -f tpi-practical-challenge`, `pkill -f gateway_stub.py`, `docker rm -f tpi-pg-local`.

## Upstream Git local (para el clone de la VM)

El backend en modo demo resuelve el upstream Git de cada intento contra un servidor Smart HTTP local
(`app.demo.git-upstream-base-url`, por defecto `http://127.0.0.1:8096` en `run-backend-local.sh`),
en lugar de GitHub. Levantalo antes del backend:

`python3 scripts/local-desktop/git_upstream.py 8096 /tmp/tpi-local-git`

Cada intento obtiene `/<attempt_id>.git` como clon bare de un repo semilla de ~100 KB (README.md + main.py).
Solo desarrollo local; no hay autenticacion.

## Distribución de capas de VM (Stack Layer)

Para servir el manifiesto firmado y los blobs de capa para las microVMs del desktop:
- `app.assessment.stack-layer.root` (variable de entorno `ASSESSMENT_STACK_LAYER_ROOT`): Ruta del volumen en el servidor que contiene las carpetas `manifests/` (`<arch>.json`) y `blobs/` (`<sha256>`). Si no se configura o está vacía, los endpoints responden 404 (funcionalidad deshabilitada).
- `app.assessment.stack-layer.max-bytes` (variable de entorno `ASSESSMENT_STACK_LAYER_MAX_BYTES`): Tamaño máximo de blob permitido en bytes (por defecto `2147483648`, 2 GiB). Si un blob supera este límite, se responde 404.

