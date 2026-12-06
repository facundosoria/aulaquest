# chat

El chat no es un microservicio. El código corre dentro de `notificaciones`, en el puerto `8080`, con prefijo `/api/notifications/chat`.

- Kafka: `courses.events` with `groupId=chat-group` (physical purge comes later)

Does not send email, Discord or Telegram.

## Agent mentions

The course-channel agent is disabled by default. Enable it with `CHAT_AGENT_ENABLED=true` and
configure `CHAT_AGENT_AUTHOR_ID` for the stable agent author. A standalone `@agente` mention is
classified as an AI interaction only in `COURSE_GROUP` messages written by users; the original
message and any generated reply share the same `invocation_id` and use `RetentionClass.AI`.

The chat side emits `CHAT_AGENT_MENTIONED` through the `chat.events` outbox after the message is
allowed by moderation. Replies are expected asynchronously from `llm.events`; synchronous calls to
the llm-service endpoint are intentionally not used.

## Persistence

Real PostgreSQL, schema owned by Flyway in its own `chat` schema, Hibernate in `validate`. The
in-memory H2 the module used to run on is now only the fast unit and slice tests.

- **[docs/data-model.md](docs/data-model.md)** — the tables, the invariants and where each one is
  enforced
- **[docs/migration-registry.md](docs/migration-registry.md)** — claim your migration number there
  before writing the file
- **[docs/live-state.md](docs/live-state.md)** — what lives in Redis instead, the key catalogue and
  what happens when Redis is down

Connection is configured through `CHAT_DB_URL`, `CHAT_DB_USER`, `CHAT_DB_PASSWORD` and
`CHAT_DB_SCHEMA`.

## Start

1. `docker compose -f ../event-bus/docker-compose.yml up -d`
2. `docker compose -f ../.compose/docker-compose.yml up -d` for PostgreSQL and Redis
3. Run with `SPRING_PROFILES_ACTIVE=kafka` and `KAFKA_BOOTSTRAP_SERVERS=localhost:9094`
4. The process is the notifications service, port `8080`.

```bash
mvn -B verify --file notificaciones/pom.xml
```

Integration tests need Docker for Testcontainers and skip themselves without it.

## Realtime

STOMP over WebSocket at `/api/notifications/chat/ws`, derived from `app.api.private-path`. The canon says
`/ws/chat`, which a browser cannot reach: nginx only forwards `/api/`, and the gateway routes
`/api/{name}/**` without rewriting the path. SockJS is registered on the same base as a fallback,
and the plain endpoint stays registered too, because `withSockJS()` on its own would move the
native transport to `/api/notifications/chat/ws/websocket`.

| Destination | What |
| --- | --- |
| `SUB /topic/channels/{channelId}` | The channel's broadcast. Only an active member may subscribe |
| `SUB /user/queue/messages` | Private queue: 1:1, receipts and moderation notices |
| `SEND /app/channels/{channelId}/send` | Sending over STOMP, into the same pipeline as the POST |

Identity comes from the headers the gateway injects on the upgrade, never from a JWT this module
validates: the person's token travels in the `fu_at` cookie, which reaches the upgrade on its own.
An upgrade without one is answered 401 before a session exists, and the broadcast of a channel is
only handed to a client the membership query recognises.



Lo que llega al cliente en cualquiera de los dos casos es el mismo objeto:

```json
{ "messageId": "uuid", "channelId": "uuid", "authorId": "uuid", "body": "texto", "createdAt": "2026-10-04T17:48:30Z" }
```

`messageId` es lo que el cliente confirma en `x-last-ack-id` y con lo que descarta un mensaje que ya
tiene: si recibió algo en vivo y se cortó antes de confirmarlo, al reconectar vuelve a recibirlo. Un
cliente que no sepa leer un instante ISO descarta el frame en silencio, que es como se ve un mensaje
que "nunca llegó".
Heartbeats run at 25 s in both directions, and they are also what keeps presence alive: silence
takes somebody out on its own, with nothing scheduled. The windows, the two kinds of presence and
what their endpoints answer are in [Presence](#presence), so they are stated once. The sessions of
one replica are Spring's own `SimpUserRegistry`; nothing of that is kept in a table.

A client that reconnects sends `x-last-ack-id` on the SUBSCRIBE frame, with the last message it
confirmed, and gets what it missed on its private queue, oldest first and only on that session.
At most 50: a client that was away for longer loads the history page instead. The cursor has to be a
message of the channel it is subscribing to, so it cannot be used to ask for somebody else's history.
That means the client has to subscribe to `/user/queue/messages` before the channel topics.

Frames are capped at 64 KB, with 512 KB of undelivered data and 10 s per send before a session that
stopped reading is closed. The 4 KB body limit of HU3/7 is a different budget: that one is about the
message, this one about the socket.

`/actuator/metrics/chat.websocket.sessions` counts the sessions this replica holds, read from
Spring's own registry, with `chat.websocket.users`, `chat.channel.subscriptions` and
`chat.channel.subscribed` beside it; subscribers are counted in aggregate and not per channel,
because a tag carrying a channel id would open a time series per conversation and never close one.
`chat.fanout.published`, `chat.fanout.received` and `chat.fanout.failed` count the announcements
between replicas, and messages per minute is the rate of the first. `chat.delivery.sent` and
`chat.delivery.failed` count the pushes into the broker: a failure there is a session that is gone
or one that stopped reading, and it never reaches whoever sent the message.

T08 adds notification-decision counters exposed through `/actuator/metrics/{name}` and Prometheus.
They use only bounded snake_case tags: `channel_type` and, for moderation, `decision`.

| Metric | Tags | Healthy reading |
|---|---|---|
| `chat_notification_events_published` | `channel_type` | Tracks expected chat activity per channel type. A sudden drop to zero while messages are sent means publication is broken. |
| `chat_notification_events_suppressed_presence` | `channel_type` | Non-zero is healthy when users are reading live; near zero during active websocket sessions means presence is not suppressing duplicates. |
| `chat_notification_events_suppressed_moderation` | `channel_type`, `decision` (`pending_retained`, `blocked_discarded`) | `blocked_discarded` should follow real moderation rejects; `pending_retained` should stay low and spike only when the evaluator is slow. |
| `chat_notification_grouping_events_saved` | `channel_type` | A burst of 20 unread messages in one window should add 19, proving grouping is saving notification noise. |
| `chat_notification_unread_windows_cancelled` | `channel_type` | Non-zero is healthy when users read before the window expires; persistent zero with active reads means cancellation is not firing. |

The broker is the in-memory one, so it reaches the sessions of its own replica only. Bridging two
replicas is the fan-out of [docs/live-state.md](docs/live-state.md).

## Presence

There are two presences, and they answer different questions.

**In this room** is a sorted set per channel, `chat:presence:{channelId}`, written when somebody
subscribes and on every frame their session sends afterwards. A room has to drop whoever stopped
renewing, which is what the sorted set is for.

**Has the application open** is one key per person, `chat:presence:user:{userId}`, and it simply
expires. Closing the application or losing the connection takes somebody offline when the key runs
out, with nothing to delete and no history kept: nobody can ask when a person was last connected.
One key per person is also what makes a batch read cheap, and it handles several tabs without
bookkeeping, since any live session keeps renewing the same key (HU3/18).

Both are renewed by the same signals and share the same window: the STOMP heartbeat runs at **25 s**
in both directions and a renewal is good for **60 s**, so two heartbeats plus margin. Nothing is
scheduled; when the frames stop, the presence lapses on its own.

| Call | What it answers |
| --- | --- |
| `GET /api/notifications/chat/channels/{channelId}/presence` | Who is in this room. An empty room to somebody who does not belong to it |
| `GET /api/notifications/chat/presence?userIds=a,b,c` | `[{"user_id": "...", "status": "ONLINE"}]`, one entry per distinct person asked about, in the order asked. At most 50 per call |
| `GET /api/notifications/chat/channels/{channelId}/presence/count` | `{"available": true, "online": 5}` for the line under a group chat's title |
| `GET /api/notifications/chat/directory` | Every person of the global directory carries `presence`, read for the whole page in one call |

### "No data" is not "offline"

`UNKNOWN`, and `available: false` on the counter, mean the answer was not read. That is deliberately
different from a real `OFFLINE`, and two separate situations produce it:

- **The person is not a chat contact.** The chat is global: every active student and professor of
  the directory (`chat_directory_person`) can be written to, so all of them show `ONLINE` or
  `OFFLINE`, whatever course they are in. Somebody the directory does not list (an admin, an
  inactive account, an unknown id) reads `UNKNOWN`, never `OFFLINE`, because offline would already
  confirm the account exists.
- **Nothing could be read.** With Redis unreachable every live component fails open behind
  `ChatRedisGuard`, so the chat keeps sending and reading messages and presence answers `UNKNOWN`
  instead of inventing a state. The breaker then opens, which is what stops an outage from being
  retried and logged on every call.

Either way the interface shows no indicator rather than a wrong one. A front that treats `UNKNOWN`
as offline would show a grey dot for every classmate during a Redis outage, which is the mistake the
three-valued answer exists to prevent.

The counter counts the **course, not the room**: somebody of the course who is connected and looking
at another chat still counts, and somebody who left the room but is still enrolled counts too. Only
a member of the chat gets an answer; an outsider gets no data, the same choice the room presence
makes.

## Channels

Tami owns who can open a channel, who still sees it, and whether it accepts messages.
Gaby checks `GET /api/notifications/chat/conversations/{roomId}/access?userId=` before storing a message.
Alejo reads `GET /api/notifications/chat/conversations/{roomId}/members` for delivery.
The rooms of a course follow it through the course events on Kafka: chat has no endpoint to provision a course room or to move it through the phases.
Lucas leaves pending moderation rows alone when `archive.pendingModerationKept` is true.
A group purge keeps `@agente` turns when `archive.aiInteractionsPreserved` is true.

The roster comes from the course events. Chat does not own users or courses.

| Course phase | Student pair | Student and teacher | Group | Staff and admin |
| --- | --- | --- | --- | --- |
| Active | Open | Open | Open | Open, no course |
| Inactive | Closed, still listed | Open | Closed, still listed | Untouched |
| Archived | Hidden, purge social | Hidden, retain | Hidden, purge social, keep AI | Untouched |

## Course rooms: reconciliation (HU3/29)

Every active course has one mandatory group room. The listeners of the courses topic create it and keep its members
in step with the roster as events arrive; `CourseRoomReconciler` is the safety net for what an event missed and the
backfill for courses that existed before the feature. It walks the `ACTIVE` courses (drafts, disabled and archived
ones are left alone) and calls the same idempotent provisioning one course at a time, each in its own transaction, so a
course that fails is logged and reported without stopping the others.

- Admin run: `POST /api/notifications/chat/admin/course-rooms/reconcile?dry_run=true|false` (role `ADMIN`).
  `dry_run` defaults to `true`: run it first, check the report, then call it with `dry_run=false`.
- Report: `processed`, `created` (no room yet; on a dry run, the rooms that would be created), `realigned` (the room
  exists but its active members differ from the roster; on a dry run, the rooms whose members would change),
  `skipped` (the room exists and its members already match the roster), `failed` and `failures` (course id and a
  short reason). A dry run compares the members with the roster without writing, so it shows the drift too.
- Nightly job: `app.chat.course-rooms.reconcile-cron` (default `0 30 3 * * *`), off with
  `app.chat.course-rooms.reconcile-enabled=false`.
- A second run over the same data creates nothing. A student who left the roster is closed out of the room
  (`left_at`); the messages they sent stay in the history.
- There is no distributed lock: two instances at once are safe (the room key is unique), and the loser reports a failure
  that the next run clears.

## Global direct chat and message requests

Two students or professors have a single `DIRECT` room, bound to no course. The first contact is a
request: "{Nombre} quiere enviarte un mensaje".

| Call | What it does |
| --- | --- |
| `POST /api/notifications/chat/requests` | Body `{"recipient_id": "...", "content": "...", "client_message_id": "..."}`. Writes to a person: the first time it opens the room and the request with this message (`status: PENDING`); once accepted it is a plain message (`ACCEPTED`); writing back to somebody who asked first accepts their request. Answers 201 `{"request_id", "channel_id", "status", "message_id"}` |
| `GET /api/notifications/chat/requests?folder=inbox\|spam` | The caller's pending requests, newest first, with `requester_name` and `preview` |
| `GET /api/notifications/chat/requests/count` | `{"inbox": 1, "spam": 0}` for the badges |
| `GET /api/notifications/chat/requests/sent` | What the caller asked and nobody accepted, with `status` `PENDING` or `DECLINED` |
| `POST /api/notifications/chat/requests/{id}/accept` | The recipient joins the room; both may write |
| `POST /api/notifications/chat/requests/{id}/decline` | 204. Tells the requester through the bell (`CHAT_MESSAGE_REQUEST_DECLINED`); they may ask again after `app.chat.message-requests.decline-cooldown` (7 days) |

- A request goes to the **inbox** when the pair shares an active course, to **spam** otherwise. Only
  inbox requests ring the bell (`CHAT_MESSAGE_REQUEST`).
- The first message goes through the normal send path. While the request waits, the room holds only
  the requester and any further message is refused with 403 `NOTIFICATIONS_CHAT_REQUEST_PENDING`;
  once the recipient declines, it is refused with 403 `NOTIFICATIONS_CHAT_REQUEST_DECLINED` until the
  cooldown ends, and the requester gets a `CHAT_MESSAGE_REQUEST_DECLINED` bell row. A
  first message moderation blocks can be replaced by another; one still being evaluated is not shown.
- Only students and professors of the global directory write or are written to.

## Message encryption

`chat_message.content` is stored encrypted with AES-256-GCM: `enc:v1:{keyId}:{base64(nonce|ciphertext|tag)}`.
The JPA listener `MessageContentEncryption` encrypts on insert and decrypts on load, so moderation,
delivery and previews keep working with the text while the table, its dumps and its backups only hold
ciphertext. The schema change is `V86` (V80-V85 belong to tema-01 and the backoffice chain of #275,
so the number jump is intended).

| Variable | What it is |
| --- | --- |
| `CHAT_ENCRYPTION_KEYS` | `id:base64[,id:base64...]`, 32 random bytes each (`openssl rand -base64 32`). Ids are letters, digits and `-`, up to 32. One set per environment, never committed |
| `CHAT_ENCRYPTION_ACTIVE_KEY` | Id of the key new text is written with. Without it the service does not start |
| `CHAT_ENCRYPTION_BACKFILL_ENABLED` | `true` by default: at startup, rewrite whatever is not under the active key |

- **Keys per environment:** `docker compose` refuses to start without both variables (see `.env.example`).
  The key in `application-dev.properties` is public and only for the `dev` profile; the startup guard
  rejects it (id `dev` or its value) under any other profile.
- **Bound to the row:** the GCM additional data is `chat_message:{id}:{channelId}`, so a ciphertext copied
  into another row, or into another channel, does not decrypt.
- **A row that does not decrypt** (missing key, wrong key, tampered or copied value) reads as
  `[mensaje no disponible]` instead of failing every query that loads it. Each case is logged with the
  message id and counted in `chat.encryption.decrypt.failures`; that counter should stay at 0.
- **Length:** the 2000-character limit is checked before encrypting; the column itself accepts up to 9000
  characters (`ck_chat_message_content_stored_length`), the size of a 2000-character ciphertext.
- **Rotation:** add a new `id:key`, make it the active one and keep the old one. At startup the backfill
  re-encrypts every message under the new key; after its log line the old key can be removed.
- **Backfill:** walks the table by id in batches (`FOR UPDATE SKIP LOCKED`), so it never rescans what it
  already passed, runs in the background and resumes at the next startup if it stops. A row it cannot
  decrypt is skipped and counted, not retried in a loop. Its log line reports rewritten and skipped rows.
- **Old messages:** a value without the `enc:v1:` prefix is plain text from before encryption and is read
  as it is until the backfill rewrites it. New messages are always encrypted.
- **Immutability:** the database triggers still reject any change of what was said. The only exception is
  the backfill, inside a transaction marked with `chat.content_encryption`, and even then only to turn
  plain text into `enc:v1:` or to move a ciphertext to a different key id; swapping one ciphertext for
  another under the same key, or writing plain text, is rejected. Changing those trigger functions needs a
  new migration.
- **Losing the keys loses the messages.** Back up each key apart from the database backups.
- **Rollback:** `U86` restores the old column and triggers, but it needs the messages decrypted first:
  the previous image cannot read ciphertext. There is no decrypt tool yet.
- **No plain copies:** `CHAT_MESSAGE_SENT` no longer carries `body`, and the bell of a message request says
  "Nuevo mensaje" instead of the text (so neither the bell nor its Telegram/Discord copy holds it).
  `EXTERNAL_GROUP_BROADCAST` keeps the text on purpose: it is posted to the course's external group.
- **What it does not cover:** the text exists in memory while it is processed, and the moderation
  service receives the messages it has to evaluate.

## Silencing a channel

A mute is the reader's own preference, one row per person and channel, and nobody else can see it
or change it (HU3/17).

| Call | What it does |
| --- | --- |
| `PUT /api/notifications/chat/channels/{channelId}/mute` | Body `{"muted": true}` or `{"muted": false}`. Answers `{"channel_id": "...", "muted": true}` |
| `GET /api/notifications/chat/conversations` | Every row carries `muted`, so the list marks the silenced rooms without a second call |

The caller is the gateway header, never the body: a user id sent in the body is ignored. A channel
that does not exist answers 404 and one asked for by a non-member answers 403, so the endpoint
never confirms to an outsider that a channel exists. Asking for a state the room already has is not
an error, and a room with no stored preference is audible, which is what makes the call idempotent.

A silenced channel stops producing the bell event and the unread grouping window that becomes the
"unread messages" notification. Everything else is untouched: the message is stored and delivered,
the unread badge keeps counting, the other members are unaffected, and mails are out of scope for
this story.

## Sending a message

One path for every channel kind: `POST /api/notifications/chat/channels/{channelId}/messages`, JSON only, body `{"content": "..."}`.
The author is the caller the gateway vouches for, in the `X-User-Id` header. Nothing in the body says who writes.
The old `POST /api/notifications/chat/messages` still answers, with its old shape, but it goes through the same path.

**Wire names.** HTTP bodies, in both directions, are `snake_case` (the service serializes with a global
`SNAKE_CASE` naming strategy): `client_message_id`, `parent_message_id`, `reply_type`, `channel_id`, `sender_id`,
`created_at`, `message_id`. Below, the camelCase names are the ones in the code; on the wire read them as snake_case.
Keys of a map are not renamed by that strategy, so an error body built from a `Map` spells its keys in snake_case itself.

**Retries.** The body may carry `clientMessageId` (a JSON string, up to 80 characters) that the client generates once per
message. Sending the same id again to the same channel, as the same author, returns the message that was already stored
with **200** (the first send answers 201): nothing is moderated, stored or announced a second time, and a message that was
blocked is refused again with the same `messageId`. The retry is only looked for after the sender is authorized, so nobody
can probe for the identifiers of others. Two sends with the same id at the same moment: one stores and the other gets
409 `ALREADY_IN_PROGRESS`; retrying gets the stored message.

**Replies.** The body may also carry `parentMessageId` and `replyType` (`THREAD_REPLY` or `QUOTE`). A parent without a type
is a thread reply; no parent is a direct message. A parent that contradicts the type (`DIRECT` with a parent, a reply
without one, a type that does not exist) is a malformed request and fails fast, 400 `INVALID_REPLY`, before anything is
read. The parent has to be a message of **this** channel that the room can see: an unknown one, one of another channel and
one that is blocked or pending all answer 422 `PARENT_NOT_FOUND`, so ids of other channels cannot be probed. Threads are
one level deep: a thread reply to a reply is 422 `NESTED_THREAD` (a quote may quote anything visible). A thread reply that
enters the room is counted on its root (`threadReplyCount`, `threadRoot`); one that is pending or blocked is not.

Order inside the path:

1. `BodySizeLimitFilter`: a type that is not JSON gets 415 before any byte is read, and a body above 4 KB gets 413
   without being read in full. The path is matched without path parameters (`;x=1`), the way Spring routes it.
2. Rate limit per author (`SendPrecheck`, first thing it does): 429 before any database access.
3. Access of Tami (`ConversationService.access`), read on every message.
4. Authorization chain, deny by default. Rules: `RoomWriteRule` (membership first, then whether the channel is
   writable) and `StudentPairRule`.
5. Retry check: a `clientMessageId` already stored returns that message and stops here.
6. Text only (`ContentGate`): 1 to 2000 characters, no encoded image, no dense Base64 outside a closed fenced block,
   and only the agreed emojis (`AllowedEmojis`, 103 of them). Any other pictographic code point is 422
   `NOTIFICATIONS_CHAT_UNSUPPORTED_CONTENT`, inside a code fence too: flags, keycaps, skin tones and ZWJ sequences
   are refused, while `→`, `©`, `®` and `™` are not pictographic and pass. The edit path
   (`PUT .../messages/{id}`) runs the same `ContentGate` before it replaces the text, so an edit cannot smuggle
   content the send path refuses.
   A `content` that is not a JSON string is a 400.
7. Thread context (`ThreadStage`, stage 4): checks the parent of a reply and builds the conversation around the new
   message: the two messages before it (`-2`, `-1`) and, when one already exists, the one after it (`+1`). The scope is the
   thread of the parent, or the whole channel when it answers nothing; only messages the room can see count; fewer than two
   before is never an error. It is handed to moderation as metadata.
8. Moderation port (`ModerationPort`, stage 5). The message id is generated first, because it is the idempotency key of
   the moderation contract. A blocked message is **stored as blocked** so it can be appealed, then refused.
   The evaluator has **1.5 s** (`app.chat.moderation.timeout`): on a timeout or a failure (a 5xx) the policy is
   **fail-closed**. The message is **stored as `PENDING`**, the author gets **202** with it, and nobody else sees it
   or is told about it until it is evaluated again (that re-evaluation is not part of this module yet).
9. Store (`MessageWriter`): the author role is the role of the member in that channel.
10. Fan-out, **after the transaction committed**: every `MessageFanout` bean is called, the row is already visible to
   every other connection and replica, and a failure in one is logged and never stops the others. `delivered()` is only
   for a message that may enter the room (not `BLOCKED` or `PENDING`, see `ChatMessage.isHiddenFromRoom()`); a message
   moderation left out is never delivered. `KafkaMessageFanout` publishes `CHAT_MESSAGE_SENT` through
   `ChatMessageEventPublisher`. `LiveMessageFanout` hands the message to the live layer (sessions of this replica and
   the other replicas through Redis).

| Status | Reason |
| --- | --- |
| 201 | Stored |
| 200 | A retry: the message already stored under that `clientMessageId` |
| 202 | Kept as `PENDING`: moderation did not answer in 1.5 s or failed. Not delivered to the room yet |
| 400 | `BLANK`, `TOO_LONG`, `INVALID_CLIENT_ID`, `INVALID_REPLY`, a missing `X-User-Id`, or a `content`, `clientMessageId` or `replyType` that is not a JSON string |
| 403 | `NOT_A_MEMBER`, `ROOM_ARCHIVED`, `NOT_ALLOWED`, `NO_RULES` |
| 404 | Unknown channel |
| 409 | `ALREADY_IN_PROGRESS`: the same `clientMessageId` is being stored by another request |
| 413 | `PAYLOAD_TOO_LARGE` |
| 415 | Not JSON |
| 422 | `ROOM_CLOSED`, `UNSUPPORTED_CONTENT`, `PARENT_NOT_FOUND`, `NESTED_THREAD`, `MODERATION_BLOCKED` (with the `messageId` to appeal) |
| 429 | `RATE_LIMITED`, with `Retry-After`: the author sent too fast |

Each content refusal of the text filter is counted in `chat.message.rejected{type}` and logged without the text.
An outsider always gets `NOT_A_MEMBER`, whatever the state of the channel.

**Rate limit.** The first thing the path does, before it reads anything: one author may send 10
messages every 5 s, counted per author and not per channel, so every channel they write to draws
from the same budget. Over it the answer is 429 `RATE_LIMITED` with `Retry-After`, and nothing is
stored, moderated or announced. The counter is a fixed window in Redis (`chat:rl:send:{author}:{window}`),
so all the replicas count the same author and the text of a message is never part of a key. When Redis
is unreachable the send goes through anyway, warned and counted in `chat.message.ratelimit.failed`; a
refusal is counted in `chat.message.ratelimit.rejected`. `app.chat.rate-limit.enabled=false` turns the
limit off and leaves the path unthrottled.

## Architecture rules

The send path is pinned by ArchUnit in
`notificaciones/src/test/java/com/utn/socialnotifications/chat/architecture/ArchitectureTest.java`, so it
cannot be widened by accident: only `..chat.message..` writes chat message rows (`AppealService`,
`PurgeProtectionService` and `ModerationHoldService` may update or delete rows they already own, never
each other's job); the transport layer (`chat.controller`, `chat.websocket` and the listeners) never
reaches `MessageWriter` and only reads repositories; `MessageWriter` is reached only through
`SendMessageUseCase`, which is also the only caller of `MessageFanout` and of `ModerationPort.moderate`;
and `..chat.message..` never depends on the transport layer.
