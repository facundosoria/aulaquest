# Cómo usar el event bus

El bus es un Kafka compartido para los 12 grupos del TPI. Copiá el contrato JSON y publicá/consumí eventos. No hay JAR compartido ni API HTTP de Kafka.

## Camino rápido

1. Levantá el bus: `docker compose -f event-bus/docker-compose.yml up -d`
2. Copiá [`contracts/EventoDTO.json`](contracts/EventoDTO.json) a tu servicio
3. Publicá JSON a un tópico de la tabla de abajo
4. Consumí con **tu propio** `group.id` (nunca reuses el de otro grupo)

## Conexión

| Dónde corre tu app | `KAFKA_BOOTSTRAP_SERVERS` |
| --- | --- |
| IDE / localhost | `localhost:9094` |
| Container en la red `tpi-event-bus` | `event-bus:29092` |
| Cualquier nodo del tailnet (server compartido) | `nodo-2.red-privada.invalid:9092` |

### Acceso vía Tailscale

El bus expone un listener por la mesh de Tailscale (`tailscale serve` en el puerto `9092`). Para usarlo desde otra máquina o entorno:

1. Uní esa máquina a tu tailnet: `tailscale up` (o autoconsume si ya lo tenés levantado).
2. Apuntá tu `KAFKA_BOOTSTRAP_SERVERS` a `nodo-2.red-privada.invalid:9092` (el server
   compartido lo publica por el nodo de la plataforma). Si levantás este compose por tu cuenta, el
   bus sale por tu propio sidecar, con el nombre de tu `TS_HOSTNAME`.
3. Sin puertos públicos: el listener mesh solo responde a nodos de tu tailnet.

El sidecar se maneja con `docker compose -f event-bus/docker-compose.yml up -d` (servicio extra `tailscale`). La authkey va en `event-bus/.env` (`TS_AUTHKEY`), nunca se commitea.

Los tópicos los crea el servicio `kafka-init`, que **reconcilia en bucle** cada `RECONCILE_INTERVAL_SECONDS` (default 60). Si el broker se queda sin tópicos (p. ej. tras un wipe del volumen), se auto-recuperan solos en menos de un minuto. Para forzar una pasada: `docker compose -f event-bus/docker-compose.yml up -d --force-recreate kafka-init`.

Para unirte desde tu `docker-compose.yml`:

```yaml
networks:
  tpi-event-bus:
    external: true
```

## Contrato

Todo mensaje es este JSON (campos en inglés):

```json
{
  "eventId": "123e4567-e89b-12d3-a456-426614174000",
  "eventType": "CHALLENGE_COMPLETED",
  "eventVersion": 1,
  "timestamp": "2026-09-19T23:53:00Z",
  "producer": "tema-03-challenges-service",
  "payload": {}
}
```

| Campo | Qué poner |
| --- | --- |
| `eventId` | UUID nuevo por evento. Es la clave de idempotencia: si lo ves dos veces, ignorá el duplicado |
| `eventType` | English `SCREAMING_SNAKE` (`CHALLENGE_COMPLETED`, `COURSE_ARCHIVED`) |
| `eventVersion` | Versión del payload (int). Campo obligatorio (debe ser `1`). Notificaciones y chat rechaza mensajes sin eventVersion o con versión distinta de `1` |
| `timestamp` | ISO-8601 UTC |
| `producer` | `tema-XX-nombre-del-servicio`. Ver la convención de abajo |
| `payload` | Objeto con los datos de tu evento |

## Producer

Un servicio usa siempre el mismo `producer`. La forma es `tema-XX-nombre-del-servicio`.

| Parte | Qué va |
| --- | --- |
| `tema-` | Fijo |
| `XX` | Número del tema, dos dígitos (`01`, `03`, `11`) |
| `nombre-del-servicio` | Nombre del servicio, en minúsculas y con guiones |

Ejemplos: `tema-01-users-service`, `tema-03-challenges-service`, `tema-11-social-notifications`, `tema-11-chat`.

No va el tópico (`users.events`), el `eventType`, un nombre de clase Java ni `SCREAMING_SNAKE`.

Si Notificaciones asigna un cupo de mail a ese productor, la clave en `application.yml` es el mismo string, entre comillas y corchetes. Sin los corchetes, Spring parte la clave en los guiones:

```yaml
producers:
  "[tema-01-users-service]": 500
```

La **key** del mensaje Kafka es el id del agregado (`studentId`, `courseId`, `studentId:courseId` en Accounting, ...). La entrega es *at-least-once*.

## Tópicos

Auto-create está apagado. Si publicás a un nombre que no existe, falla. Cada tópico tiene su dead letter `{nombre}.DLT`.

| Dominio DDD | Tópico General | Dead Letter Topic | Para qué (ruteo por `eventType`) |
| --- | --- | --- | --- |
| Cursos *(Cursos)* | `courses.events` | `courses.events.DLT` | Alta, archivo y cambios de curso; `COURSE_PARAMETERS_CHANGED` avisa cambios de parámetros por cohorte |
| Desafíos *(Motor de desafíos)* | `challenges.events` | `challenges.events.DLT` | Resultados de desafíos (`CHALLENGE_COMPLETED`) |
| LLM / IA *(Servicio de LLM / Inteligencia Artificial)* | `llm.events` | `llm.events.DLT` | Evaluaciones, puntajes, notas, moderación y estado del modelo |
| Chat *(Notificaciones y chat)* | `chat.events` | `chat.events.DLT` | Mensajes, canales y actividad de chat |
| Notificaciones *(Notificaciones y chat)* | `notifications.events` | `notifications.events.DLT` | Avisos in-app y solicitudes de email transaccional (`EMAIL_2FA`, etc.) |
| Mercado *(Mercado)* | `market.events` | `market.events.DLT` | Eventos del mercado y transacciones |
| Sandbox *(Sandbox de ejecución)* | `sandbox.events` | `sandbox.events.DLT` | Eventos de ejecución en sandbox |
| Usuarios *(Identidad)* | `users.events` | `users.events.DLT` | Eventos del servicio de usuarios |
| Identidad *(Identidad)* | `identity.audit.events` | `identity.audit.events.DLT` | Auditoría de identidad. Notificaciones lo consume (cambio de contraseña y el resto de hechos de cuenta que ya atiende). |
| Accounting *(Contabilidad)* | `accounting.events` | `accounting.events.DLT` | Monedas, vidas, reservas e inventario de ítems por alumno y curso. Key: `studentId:courseId`. Notificaciones consume `LIFE_CREDITED`/`LIFE_DEBITED` (`current_lives`, `never_lost_a_life`) para el Estado de Salud del Alumno. El máximo se lee del `PAR-12` efectivo de Cursos, no del evento. |
| Roadmap | `roadmap.events` | `roadmap.events.DLT` | Hechos del dominio de roadmap. Notificaciones consume `ROADMAP_MANDATORY_AVAILABILITY_CHANGED` para el avance del Estado de Salud del Alumno. |
| Comunidad *(el equipo del módulo)* | `community.events` | `community.events.DLT` | Avisos de preguntas y respuestas para alumnos y docentes. Key: `recipient_user_id`. Notificaciones los consume. |
| Privacidad (ARCO) *(Identidad)* | `privacy.events` | `privacy.events.DLT` | Flujos de derechos ARCO (Ley 25.326: acceso, rectificación, supresión y oposición) y tareas de privacidad orquestados por `users-service`. Key: `user_id`. Sin datos personales directos (nunca viajan nombre, correo ni legajo). |

> **Nota para Mercado / Accounting:** El broker no crea `accounting.holds.commands`, `accounting.holds.events`, `inventory.items.commands`, `inventory.items.events` ni `market.orders.events`. Usen `accounting.events` y `market.events`, discriminando casos con `eventType`.

> **Nota sobre correo:** Los demás grupos publican alertas y solicitudes de email en **`notifications.events`**. Notificaciones y chat usa por dentro `mail.events.retry.short`, `mail.events.retry.standard`, `mail.events.retry.quota` y el buzón fatal `mail.events.dlt`. El broker no crea otros nombres. Todos los tópicos cuentan con 3 particiones.

## Cómo publicar

1. Armá el `EventoDTO` de arriba
2. `eventId` = UUID random
3. `producer` = `tema-XX-nombre-del-servicio`, el mismo en todos los eventos de tu servicio
4. Produce al tópico que corresponda, con key = id de negocio
5. No esperes ACK de los otros grupos: es fire-and-forget

## Cómo consumir

1. Elegí un `group.id` único (`tema-03-payments-group`, no `social-notifications-group`)
2. Suscribite solo a los tópicos que tu equipo necesita
3. Si el `eventId` ya lo procesaste, hacé commit y listo
4. Si tu listener explota 3 veces, el mensaje va a `{topico}.DLT`

Notificaciones y chat consume así:

| Servicio | `group.id` | Tópicos |
| --- | --- | --- |
| notificaciones | `social-notifications-group` | `challenges.events`, `courses.events`, `notifications.events`, `llm.events`, `market.events`, `chat.events`, `users.events`, `identity.audit.events` |
| correo | `social-notifications-service-mail` | `notifications.events` (`EMAIL_*`), `mail.events.retry.*`, `mail.events.dlt` |
| chat | `chat-group` | `courses.events` |

## Checklist

- [ ] El JSON tiene los 6 campos del contrato (incluyendo eventVersion obligatorio)
- [ ] `eventType` está en inglés
- [ ] `producer` es `tema-XX-nombre-del-servicio` y no cambia entre eventos del mismo servicio
- [ ] `group.id` es propio de tu grupo
- [ ] No creás tópicos a mano: usá los de esta lista
- [ ] No hay dependencia Maven hacia este repo

## Si algo falla

El bus no reintenta por vos. Revisá `{topico}.DLT` (o `mail.events.dlt` para mail) y el `eventId` duplicado antes de volver a publicar.

Si `kafka-topics --list` devuelve vacío o falta un tópico, el reconciler de `kafka-init` lo recrea solo en el próximo ciclo. Para una pasada inmediata: `docker compose -f event-bus/docker-compose.yml up -d --force-recreate kafka-init`.
