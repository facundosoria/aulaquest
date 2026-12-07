# Live state of the chat module

What lives in Redis instead of PostgreSQL, why, and what happens when Redis is not there.
Written for `#5438` HU3/14 T02 (`#5464`); the keys it describes are created by T03 to T06.

## The boundary between the two stores

**PostgreSQL holds the message. Redis holds what is true only right now.** A message is what
retention and purge act on (`#4978` HU3/12 and the el equipo del módulo/5 stories), so it cannot live in a store that
is wiped by a restart. Presence, unread counters and the fan-out between replicas change several
times per message and nobody needs them after a restart, so they do not belong in a table that
every send would have to write once per recipient.

The rule, in one line: **nothing that has to survive a Redis restart lives only in Redis.**

That makes this layer a cache and a bus, never a source of truth:

| Fact | Source of truth | Redis role |
|---|---|---|
| The message | `chat_message` | never stored, not even its text |
| Unread per channel | `chat_message_receipt` | cached counter, rebuilt from the table |
| Who is present in a channel | nobody — presence has no history | the only store, and it is allowed to be empty |
| Delivery to other replicas | — | the transport itself |

The counter is the one that needs the rule spelled out: `chat_message_receipt` already has the
partial index `idx_chat_message_receipt_unread` for exactly this recount, which is what makes CA2
("the user never sees a wrong number") a property of the design rather than a hope.

## Key catalogue

Namespace `chat:`, on the same instance the notifications module uses — which namespaces its own
keys under `notifications:`. Every key carries a TTL; a key without an expiry is a bug in this
layer, not a shortcut.

| Key | Type | TTL | Written by | Rebuilt from |
|---|---|---|---|---|
| `chat:presence:{channelId}` | sorted set, `userId` scored by epoch second | 60 s on the key | T04 | nothing: an empty set means nobody is reported present |
| `chat:session:{userId}` | sorted set, `sessionId` scored by epoch second | 60 s on the key | nobody yet, see below | nothing |
| `chat:unread:{userId}` | hash, `channelId` → counter | 1 h | T05 | `chat_message_receipt` |
| `chat:fanout:{channelId}` | pub/sub channel | — (no key is stored) | T03 | — |

No key holds message content: only identifiers, counters and timestamps. If the instance is
compromised, nothing that was said leaks.

**Why a sorted set and not a plain set for presence.** A Redis set expires as a whole, so one member
renewing the TTL would keep every other member alive with it, and a user whose connection dropped
would stay listed until the whole channel went quiet. CA3 asks for the opposite: that one session
disappear on its own after two missed heartbeats. Scoring each member with the second it last
renewed gives per-member expiry for free — a read is `ZRANGEBYSCORE now-90 +inf` and ignores
whatever is older, so there is still no scheduled cleanup task. The TTL on the key itself is what
makes an idle channel's key disappear.

**Nothing writes `chat:session:*` yet.** The sessions of one replica are already tracked by Spring's
own `SimpUserRegistry`, which is what answers "is this person connected here" and what the session
metrics of T08 will count. The Redis set exists in this catalogue for the one thing the registry
cannot answer: whether the same person is connected to another replica, which is what T06 needs to
avoid delivering the same message twice to the same session. Until that reader exists, writing it
would be a key nobody reads.

**Why 60 s.** The heartbeat of `#4510` HU3/10 T04 (`#4959`) is 25 s. CA3 asks that presence survive
one missed beat and be gone after two, so the window has to be longer than two intervals and shorter
than three: 60 s survives one missed beat and is gone shortly after the second, which is what CA3
asks for. 90 s would have kept somebody in the room for three and a half missed beats.

## Pub/sub payloads

Every payload published on `chat:fanout:{channelId}` is JSON with a schema version as its first
field, so a replica running the previous build can recognise a payload it does not understand and
drop it instead of failing to deserialise it. The publishing replica stamps its own node id and
ignores its own echo, because it has already delivered to its local sessions before publishing.

The envelope carries identifiers only — `messageId`, `channelId`, `authorId` — and never the text.
A replica that receives one reads the message from its own database if it needs the body.


**One subscription, not one per channel.** A replica subscribes to `chat:fanout:*` and drops what
belongs to channels it has no sessions for, instead of subscribing when a channel gets its first
local session and unsubscribing when it loses its last. The cost is traffic: every message reaches
every replica. The benefit is that there is no subscription registry to keep correct, and no leak
when the last session of a channel disappears without a clean close. When that traffic starts to
matter, this is the one place that changes.

## When Redis is down

Fail-open, deliberately, and the opposite of moderation, which is fail-closed. A send that cannot
reach Redis still persists the message, still delivers it to the sessions of the replica it landed
on, and returns success. The counter falls back to a recount against `chat_message_receipt`, and
presence reports empty. No send is ever blocked by this layer — CA4.

Two consequences worth knowing before they surprise someone:

- **Redis must not be part of the readiness probe of this module.** The notifications module
  includes it in its readiness group on purpose, because its cache is in the request path of a
  listing. Here it is not: a replica with a dead Redis still serves chat correctly, and taking it out
  of rotation would turn a degraded feature into an outage. Whoever adds the chat service to the
  compose file should leave `management.endpoint.health.group.readiness.include` at its default.
- **A 500 ms timeout is part of the contract, not a tuning detail.** It is set in
  `application.properties` and it is what bounds the cost of a mute Redis on the send path. Lettuce's
  60 s default, or even the 2 s the notifications module uses, would make every message pay for it.
