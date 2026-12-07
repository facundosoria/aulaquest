# TPI — Chat, notificaciones y event bus

Notificaciones y chat. Un microservicio Spring Boot (Java 21 / Spring Boot 4), notificaciones, y un Kafka compartido para los 12 grupos. El chat corre dentro de ese mismo proceso.

## Carpetas

| Carpeta | Qué es | Estado |
| --- | --- | --- |
| [`docs/`](docs/) | API (Swagger), javadoc y documentación de la app | Documentación |
| [`event-bus/`](event-bus/README.md) | Kafka 4.1.0 (KRaft). Infra | Plataforma de los 12 grupos |
| [`notificaciones/`](notificaciones/) | El microservicio: campana, canales de salida y chat. Puerto `8080` | Única app |

```
docs/
event-bus/
notificaciones/
```

## Camino rápido

```bash
docker compose -f event-bus/docker-compose.yml up -d
mvn -B verify
```

Con el bus arriba, las apps se levantan con perfil `kafka` y `KAFKA_BOOTSTRAP_SERVERS=localhost:9094` desde el IDE, o `event-bus:29092` dentro de Docker. Los tests no usan ese perfil: corren en H2, sin broker.

### Perfiles

El servicio no arranca sin `SPRING_PROFILES_ACTIVE`:

- `dev`: local, con H2 en memoria y sin broker.
- `kafka`: stack compartido de desarrollo (Postgres, Flyway, Kafka). Usa `localhost` por defecto y pide `DB_PASSWORD` (ver `notificaciones/.env.example`).
- `prod`: despliegue. Todo sale de variables de entorno, sin `localhost` ni contraseñas por defecto, y la base solo recibe los catálogos de referencia. Si falta una variable, el arranque falla y el log las lista todas. La lista completa está en `notificaciones/.env.prod.example`.

## Quién hace qué

**Notificaciones** (fase 1) consume eventos del bus, los persiste y los muestra en la campana. Discord y Telegram publican en el grupo del curso cuando hay destino configurado.

**Chat** (fase 2) es un servicio aparte. No envía notificaciones. La moderación de mensajes es un stub.

**Event bus** es el tablero: los demás grupos producen y consumen JSON directo. Copian [`event-bus/contracts/EventoDTO.json`](event-bus/contracts/EventoDTO.json). Guía para esos grupos: [`event-bus/README.md`](event-bus/README.md).

## Notificaciones

Paquete `com.utn.socialnotifications`.

| Pieza | Rol |
| --- | --- |
| `notifications.listener` | `SystemEventsListener` — Kafka |
| `notifications.controller` | REST de la campana (`/api/notifications`) |
| `notifications.service` | Persistir, unread, marcar leídas, idempotencia |
| `notifications.channels.inapp` | Campana / badge — MVP |
| `notifications.channels.discord` | Webhook del curso |
| `notifications.channels.telegram` | Bot API del curso |
| `shared.dto.EventEnvelope` | Contrato JSON del bus |

| Kafka | Valor |
| --- | --- |
| Producer | `tema-11-social-notifications` |
| Group | `social-notifications-group` |
| Consume | `challenges.events`, `courses.events`, `notifications.events`, `llm.events`, `market.events`, `chat.events`, `users.events`, `identity.audit.events` |
| Fallos | `{tópico}.DLT` después de 3 reintentos de 2 s |

`eventId` duplicado se ignora (`processed_events`).

## Chat

Paquete `com.utn.socialnotifications.chat`.

| Pieza | Rol |
| --- | --- |
| `controller` | REST de salas y mensajes (`/api/notifications/chat`) |
| `service` | `ChatService`, `ModerationService` |
| `model` | `ChatRoom`, `Message` |
| `repository` | Persistencia |
| `dto` | Mensaje enviado / bloqueado |

| Kafka | Valor |
| --- | --- |
| Producer | `tema-11-chat` |
| Group | `chat-group` |
| Tópico | `courses.events` |

## Event bus (para el resto de grupos)

Infra solamente: Docker + tópicos + contrato. Sin Spring y sin librería común.

| Dónde corre tu app | Bootstrap |
| --- | --- |
| IDE / localhost | `localhost:9094` |
| Container en `tpi-event-bus` | `event-bus:29092` |
| Tailnet (plataforma) | `nodo-2.red-privada.invalid:9092` |

Tópicos en inglés (auto-create off). La lista oficial y el sobre de 6 campos están en [`docs/contratos-kafka.md`](docs/contratos-kafka.md). Cada grupo publica y consume con su propio `group.id`.

`eventType` en inglés `SCREAMING_SNAKE`. `producer` es `tema-XX-nombre-del-servicio` (minúsculas, guiones, número de tema en dos dígitos), el mismo en todos los eventos de ese servicio. Ejemplo: `tema-01-users-service`. Cada grupo usa su propio `group.id`. Detalle y checklist: [`event-bus/README.md`](event-bus/README.md).

## Qué no está (a propósito)

- JAR o Schema Registry compartido
- Gateway HTTP frente a Kafka
- Purga física de chat ni WebSocket

## Verificar

```bash
mvn -B verify --file notificaciones/pom.xml
```

Más comandos de Checkstyle, PMD y Javadoc: [`COMMANDS.md`](COMMANDS.md).
