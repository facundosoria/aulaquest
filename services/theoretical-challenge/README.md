# TPI

Este proyecto es parte del Trabajo Práctico Integrador (TPI) realizado durante el año 2026, 
de la asignatura Programación IV y Metodología de Sistemas II de la carrera 
"Tecnicatura Universitaria en Programación" de la 
"Universidad Tecnológica Nacional - Facultad Regional Córdoba".

## Desafíos teóricos — Desafíos teóricos

Microservicio del **el equipo del módulo**. Es dueño de la parte teórica de un desafío:
el banco de preguntas versionado, la composición del cuestionario, la entrega
del alumno y la corrección (automática y manual).

Publica `CHALLENGE_CORRECTED` (mediante outbox transaccional en el topic `challenges.events`
con sobre `EventEnvelope`) para que el motor consolide el resultado del desafío. No modela
cursos, desafíos, intentos ni gamificación: eso es de otros temas y entra por un puerto con su stub.

---

## Entorno local en un comando

Levanta el servicio con sus dependencias: PostgreSQL, Eureka y Kafka, con los
nombres y los puertos del diagrama de redes de la plataforma.

### Requisitos

| Requisito | Detalle |
|---|---|
| Docker | Docker Desktop (Windows/macOS) o Docker Engine + **Compose v2** (`docker compose version` tiene que responder `v2.x`) |
| Recursos | ~4 GB de RAM libres para Docker y ~3 GB de disco (imágenes + dependencias de Maven) |
| Puertos libres en la máquina | `8088`, `8089`, `5432`, `8761`, `29092`. Si alguno está ocupado, ver [Si algo no levanta](#si-algo-no-levanta) |
| Git | para clonar, nada más |

**No hace falta tener Java ni Maven instalados**: el jar se compila dentro de la
imagen. El JDK 21 solo se necesita para correr la aplicación sin Docker o para
`./mvnw verify`.

### Levantar

```bash
git clone https://github.com/2026-P4-BE/tpi-theoristcal-challenge.git
cd tpi-theoristcal-challenge/.compose
cp .env.example .env
# Completar las claves, GATEWAY_URL y APP_CLIENT_SECRET antes de continuar.
docker compose up --build
```

Este compose ensaya el perfil `prod` y exige configuración explícita desde el
issue #94. Para desarrollo sin secretos ni Docker, usar `./mvnw spring-boot:run`.
El primer arranque tarda unos 3 a 5 minutos, casi todo bajando las
dependencias de Maven y las imágenes; los siguientes son de segundos porque
Docker reusa las capas.

Queda arriba esto:

| Contenedor | Puerto interno | Publicado al host | Qué es |
|---|---|---|---|
| `theoretical-challenge-service` | 8088 (tráfico) y 8089 (actuator) | 8088 y 8089 | nuestro microservicio, con el perfil `prod` |
| `teorico_db` | 5432 | 5432 | PostgreSQL 16, con el esquema `teoricos` migrado por Flyway |
| `eureka` | 8761 | 8761 | el registry donde nos anunciamos |
| `kafka` | 9092 | 29092 | broker KRaft de un nodo |

> **Kafka: en `prod` los eventos van encendidos; en `dev` y `test`, apagados.** La app escribe
> los eventos en la tabla `outbox_event` (HU21/HU22) y consume `ATTEMPT_EXPIRED` (HU66). Este compose
> trae su broker, así que `APP_EVENTS_PUBLISHER_ENABLED` y `APP_EVENTS_CONSUMER_ENABLED` valen `true`
> por defecto (se apagan con `=false`). El Dockerfile no elige perfil ni eventos. Con `./mvnw spring-boot:run` (perfil `dev`, sin broker) valen
> `false`. **En cualquier entorno con broker (dev, staging, demo) los dos tienen que estar en `true`**:
> con el publicador apagado el Motor no recibe `ATTEMPT_FINALIZED` ni `CHALLENGE_CORRECTED`, y los
> intentos vencen sin ningún error visible; al arrancar, la app avisa con un WARN si alguno está
> apagado. La app encuentra el broker por `KAFKA_SERVERS` (`kafka:9092`). Que el broker esté vivo
> se comprueba así:
>
> ```bash
> docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list
> ```
>
> En Git Bash hay que anteponerle `MSYS_NO_PATHCONV=1`, o convierte la ruta
> `/opt/...` a una ruta de Windows y el comando falla.

### Verificar que quedó registrado en Eureka

El servicio aparece a los pocos segundos de arrancar. Si no está, esperá hasta
30 segundos antes de preocuparte: ese es el intervalo con el que el cliente
renueva su registro.

Por el tablero, que es la forma más rápida de verlo:

```
http://localhost:8761
```

En *Instances currently registered with Eureka* tiene que figurar la aplicación
**`THEORETICAL-CHALLENGE-SERVICE`** (Eureka pasa a mayúsculas el `spring.application.name`)
con el status `UP` y la instancia `theoretical-challenge-service:8088`.

Por consola:

```bash
curl -s -H "Accept: application/json" http://localhost:8761/eureka/apps/THEORETICAL-CHALLENGE-SERVICE
```

Responde un JSON con `"status":"UP"`, `"hostName":"theoretical-challenge-service"` y
`"port":{"$":8088}`. Si devuelve vacío o un 404, la instancia todavía no se
registró.

Y que el servicio esté sano:

```bash
curl http://localhost:8089/actuator/health
```

```json
{"groups":["liveness","readiness"],"status":"UP"}
```

Sin detalle de componentes: es a propósito, el health es público y no cuenta el
estado de la base ni de Flyway.

### Variables de entorno

Copiar `.compose/.env.example` a `.compose/.env` y completar los valores vacíos;
las contraseñas no tienen defaults. `.env` no se commitea. El gateway no está
incluido en este compose: indicar uno alcanzable desde el contenedor.

| Variable | Para qué | Default |
|---|---|---|
| `POSTGRES_DB` | nombre de la base | `teoricos` |
| `DB_OWNER_USER` / `DB_OWNER_PASSWORD` | **dueño de la base**: con este usuario corre Flyway y solo él cambia la estructura | usuario `teoricos`; clave obligatoria |
| `APP_DB_USER` / `APP_DB_PASSWORD` | **usuario de la aplicación**: lee y escribe sobre `teoricos`, sin permisos de DDL. Lo crea la migración `V2` con estos mismos valores | usuario `teoricos_app`; clave obligatoria |
| `GATEWAY_URL` / `APP_CLIENT_SECRET` | gateway y secreto del cliente de servicio para el ensayo | obligatorios |
| `EUREKA_HOST` / `EUREKA_PORT` | dónde está el registry dentro de la red | `eureka` / `8761` |
| `APP_HOST_PORT`, `MGMT_HOST_PORT`, `DB_HOST_PORT`, `EUREKA_HOST_PORT`, `KAFKA_HOST_PORT` | puertos publicados al host, solo en desarrollo | `8088`, `8089`, `5432`, `8761`, `29092` |

Que sean **dos usuarios de base y no uno** es la HU06: un bug o un `ddl-auto`
mal puesto no alcanza para alterar ni borrar tablas, porque el usuario con el
que se conecta la aplicación no tiene permiso para hacerlo.

El compose se las traduce a las variables que lee la aplicación, que son las que
están escritas en `application-prod.properties`:
`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`,
`FLYWAY_USER`, `FLYWAY_PASSWORD`, más `EUREKA_URL`,
`EUREKA_INSTANCE_PREFER_IP_ADDRESS` y `EUREKA_INSTANCE_HOSTNAME`. Cada variable
de base acepta también el nombre que usa el template de la plataforma
(`DB_URL`, `DB_USER`, `DB_PASSWORD`, ver más abajo); solo el usuario de la
aplicación tiene default (`teoricos_app`). Si falta la URL o alguna clave, el
servicio no arranca: es intencional.

La lista completa, los archivos de Vault y las pruebas del issue #94 están en
[Separación de entornos dev y prod](docs/app_doc/issue94-entornos.md).

### Contra la plataforma real (local o por Tailscale)

El serviceId es `theoretical-challenge-service` y el gateway nos enruta en
`/api/theoretical-challenge/**` (lo anónimo cuelga de
`/api/theoretical-challenge/public/**`). El alta en la plataforma sale de
`tpi-integration.yml` por un issue en `tpi-system-compose`, nunca por chat.

`.tpi/platform/` es el template de equipo de `tpi-system-compose` (skill
`levantar-micro`). Su `.env` no se commitea: lleva el `TS_AUTHKEY` y la clave de
la base.

```bash
.tpi/platform/up.sh mesh     # el servidor compartido, por Tailscale
.tpi/platform/verify.sh mesh
```

Hasta que Identidad mergee y libere el alta, la ruta pública responde `404`: es
lo esperado.

### Apagar

```bash
docker compose down      # apaga todo y conserva la base
docker compose down -v   # además borra el volumen: la próxima vez Flyway migra de cero
```

### Sin puertos publicados

El `docker-compose.yml` no publica **ningún** puerto al host: los agrega
`docker-compose.override.yml`, que Compose carga solo cuando no se le pasa `-f`.
Para levantar el entorno como corre fuera de una máquina de desarrollo:

```bash
# desde la raíz del repo
docker compose -f .compose/docker-compose.yml up --build
```

Ahí los servicios se hablan entre ellos por `backend_net` y `teorico_net`, y no
hay nada escuchando en la máquina.

### Si algo no levanta

| Síntoma | Qué pasa |
|---|---|
| `port is already allocated` | tenés algo ocupando ese puerto (el caso típico es un PostgreSQL instalado en la máquina tomando el 5432). Copiá `.env.example` a `.env` y cambiá el `*_HOST_PORT` que corresponda: adentro de la red los servicios se siguen hablando por el puerto del diagrama |
| El servicio no aparece en Eureka | esperá 30 segundos. Si sigue sin aparecer, mirá los logs: `docker compose logs theoretical-challenge-service` |
| `theoretical-challenge-service` reinicia en loop | casi siempre es Flyway: `docker compose logs theoretical-challenge-service`. Una migración que falla frena el arranque a propósito |
| El build de Maven tarda muchísimo | solo la primera vez (baja las dependencias). Si se cortó a la mitad, `docker compose build --no-cache theoretical-challenge-service` |
| Docker avisa que la imagen de `eureka` es de otra plataforma | la imagen del registry es solo `amd64`; en un Mac con chip ARM corre emulada. Anda igual, tarda un poco más en arrancar |

## Desarrollo del día a día

Para programar no hace falta Docker: el perfil `dev` levanta con H2 en memoria.

```bash
./mvnw spring-boot:run
```

- API: http://localhost:8088/api/theoretical-challenge/public/docs
- Salud: http://localhost:8089/actuator/health
- Consola de H2: http://localhost:8088/h2-console

El compose es para verlo correr **como corre de verdad**: PostgreSQL, Flyway,
el esquema versionado y el registro en Eureka.

## Contrato de la API

El contrato OpenAPI del servicio está publicado en GitHub Pages, para que lo consulten los demás grupos
sin levantar el servicio:

- **Contrato navegable:** https://2026-p4-be.github.io/tpi-theoristcal-challenge/api_doc/
- **JSON (para generar un cliente):** https://2026-p4-be.github.io/tpi-theoristcal-challenge/api_doc/swagger.json
- **Documentación funcional:** https://2026-p4-be.github.io/tpi-theoristcal-challenge/app_doc/

Pages publica la carpeta `docs/` de `main`: lo que se ve ahí es lo último que llegó a `main`. Lo que
está en desarrollo se ve en [`docs/api_doc/swagger.json`](docs/api_doc/swagger.json) de `develop`.

El contrato cubre el módulo Desafíos Teóricos. Las encuestas y sus indicadores son del tema Cursos (D9,
S11) y no están en este servicio.

`docs/api_doc/swagger.json` no se edita a mano: `PublishedContractTest` lo compara con el que genera el
servicio y **el build falla si no coinciden**. Después de cambiar la API, regeneralo y commitealo en el
mismo commit:

```bash
./mvnw test -Dtest=PublishedContractTest -Dswagger.update=true
```

## Antes de escribir código

Leer [CONTRIBUTING.md](CONTRIBUTING.md): ramas, revisión, Definition of Done y
la regla de la frontera con los otros temas. Los comandos de calidad que hay
que correr antes de cada push están en [COMMANDS.md](COMMANDS.md).
