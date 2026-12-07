# Migration registry — chat module

> **SUPERSEDED.** The chat module was unified into the notifications application (commit
> `aa3325d`), so decision D3 (a Flyway history per module) no longer applies. There is **one**
> history in `notificaciones/src/main/resources/db/migration`, and this file records where the chat
> migrations sit in it. The runtime detail lives in
> [`notificaciones/docs/course-projection.md`](../../notificaciones/docs/course-projection.md).

**Claim your number here, in the pull request that adds the migration.** A number taken twice is
what produced the duplicated `V3` and `V4` in the notifications module, and the fix cost more than
this file.

## One history

The notifications migrations occupy `V1`–`V19`; the chat ones continue from `V20`. Develop owns
`V104` for the Discord DM refusal timestamp, `V108`–`V116` for campaign chat, and `V117` for the
alerts category. The organization adoption was moved from `V104`–`V107` to `V118`–`V121` so it
follows those changes. Earlier attempts used `V76`–`V79`, `V80`–`V83`, `V94`–`V97`, `V98`–`V101`,
`V100`–`V103` and `V103`–`V106`, which develop claimed for moderation history, invitations, Discord,
integrity review, web push, wellbeing and Discord hash alignment. `V89` and `V90` are claimed by
`feature/auditoria-general`.

**Check the open pull requests, not just `develop`.** A number is taken the moment somebody opens a
pull request with it, and this file is the only place that shows it: when HU3/17 picked `V42`,
three open pull requests had already claimed it (`#187` took `V42`–`V45`, `#188` and `#190` both
took `V42`–`V43`), which is why this story moved to `V46`. Flyway refuses a duplicated version, so
whoever merged second would have broken `develop`.

At the time of writing, `#252` (`feature/tema-01-identity-permissions-adoption`) still claims
`V100`–`V103`, but `V100`–`V102` are already on `develop`, so it has to renumber before it merges.

Current reservation: `#252` takes `V118`-`V121`; develop owns `V104`, `V108`-`V117`.

## Applied migrations (chat)

| Version | File | Story | Owner | Notes |
|---|---|---|---|---|
| `V20` | `create_chat_core_schema.sql` | `#4909` HU3/11 | Alejo | Channels, members, messages, receipts, outbox, and the two triggers |
| `V21` | `create_chat_message_appeals.sql` | `#105` HU 4/5 T01 | Facu | References `chat_message` and `chat_channel` |
| `V22` | `create_chat_moderation_incident.sql` | `#105` HU 4/5 T03 | Facu | |
| `V23` | `create_moderation_dictionary.sql` | HU4 | — | |
| `V24` | `qualify_parent_channel_guard.sql` | `#4965` / `#5473` T10 | Alejo | Pins the `search_path` of the two guards of `V20` |
| `V25` | `create_chat_moderation_expiry.sql` | T03 | Notificaciones y chat | Records pending moderation holds that timed out before a verdict |
| `V28` | `create_chat_unread_window.sql` | T04 | Notificaciones y chat | Durable grouping windows for unread notifications after the chat tables joined the notifications Flyway history |
| `V29` | `course_external_groups.sql` | external groups | Notificaciones y chat | Telegram and Discord links for a course |
| `V30` | `chat_notification_templates.sql` | T07 | Notificaciones y chat | Approved chat notification templates and catalog triggers |
| `V31` | `create_moderation_outbox.sql` | content moderation | Notificaciones y chat | Deferred LLM moderation outbox |
| `V32` | `course_external_bind_code_hash_varchar.sql` | external groups | Notificaciones y chat | `course_external_bind_code.code_hash` goes from `CHAR(64)` to `VARCHAR(64)` to match the entity |
| `V33` | `create_course_projections.sql` | `#4978` HU3/12 T03 | Fran | `course_projection`, `course_membership_projection` (composite PK + `idx_course_membership_projection_user`) and `chat_course_processed_event` |
| `V34` | `add_appeal_resolution_columns.sql` | `#5921` HU 4/7 T01 | Facu | Adds resolution_status, resolution_comment, resolved_by_id, resolved_at and audit indexes |
| `V35` | `chat_course_roster.sql` | chat epic | Notificaciones y chat | Student roster projected from courses.events. It was `V32` and collided with the bind code migration, so it moved to the next free number |
| `V36` | `create_admin_support.sql` | `#100` HU3/5 T02/T06 | Fran | `chat_channel.reason` (support motive) and the `chat_admin_audit` trail |
| `V37` | `enhance_moderation_dictionary.sql` | LLM moderation | Velez | Backfilled row: expands the dictionary and drops academic false positives |
| `V38` | `add_decision_id_to_chat_moderation_incident.sql` | LLM moderation, phase 2 | Velez | Backfilled row |
| `V39` | `update_moderation_dictionary_suspect_and_threats.sql` | LLM moderation | Velez | Backfilled row: threats and dual-meaning suspect terms |
| `V40` | `update_moderation_dictionary.sql` | LLM moderation | Velez | Backfilled row, landed with the M2M service token fix |
| `V41` | `harden_moderation_dictionary_roots_and_categories.sql` | LLM moderation | Velez | Backfilled row: term roots and category regexes |
| **`V46`** | **`create_chat_channel_mute.sql`** | **HU3/17 T01** | **Alejo** | `chat_channel_mute`, the per-user mute preference. A table and not a `chat_channel_member` column: that table keeps membership history and the course projection recreates its rows, which would drop the preference |
| `V47` | `add_retention_class_to_chat_message.sql` | `#190` HU 5/1 T01 | Facu | Adds retention_class and retained_by_incident to chat_message with immutability trigger and purge index |
| `V48` | `create_course_purge_processed_event.sql` | `#190` HU 5/1 T02 | Facu | Idempotency table for course archive purge events |
| `V60` | `create_chat_message_mention.sql` | HU3/16 | Gaby | `chat_message_mention`, the members a group message mentions, cascading with the message on purge; seeds `TPL_CHAT_MENTION`, the `CHAT_MENTION` trigger and its `CHAT` category |
| `V61` | `external_groups_lifecycle_1to1_and_alerts.sql` | external channels & alerts | Notificaciones y chat | Lifecycle for external groups, user external accounts (1:1 Telegram/Discord), bind codes, course alert rules and actionable notifications |
| `V62` | `manual_correction_deadline_triggers.sql` | manual correction notices | Notificaciones y chat | Manual correction deadline notifications |
| `V63` | `terms_version_notifications.sql` | terms notifications | Notificaciones y chat | Versioned Terms and Conditions notices |
| `V64` | `add_resolution_notes_to_chat_incident.sql` | incident resolution | Notificaciones y chat | Adds resolution notes |
| `V65` | `create_chat_incident_access_audit.sql` | incident retention | Notificaciones y chat | Access history for retained incidents |
| `V66` | `add_invocation_id_to_chat_message.sql` | chat moderation | Notificaciones y chat | Tracks moderation invocation |
| `V67` | `add_retention_until_to_chat_message.sql` | chat retention | Notificaciones y chat | Explicit message retention deadline |
| `V68` | `create_chat_retention_batch.sql` | retention decisions | Notificaciones y chat | Admin decision tray batches |
| `V69` | `add_decision_columns_to_chat_retention_batch.sql` | retention decisions | Notificaciones y chat | Records batch decisions |
| `V70` | `create_wellbeing.sql` | wellbeing | Notificaciones y chat | Course-scoped wellbeing signals and results |
| `V71` | `seed_wellbeing_notification.sql` | wellbeing | Notificaciones y chat | Seeds wellbeing notification catalog |
| `V72` | `seed_wellbeing_messages.sql` | wellbeing | Notificaciones y chat | Seeds wellbeing message variants |
| `V73` | `wellbeing_metric_feedback.sql` | wellbeing | Notificaciones y chat | Adds wellbeing metric feedback |
| `V74` | `create_wellbeing_processed_event.sql` | wellbeing | Notificaciones y chat | Consumer idempotency records |
| `V75` | `reshape_wellbeing_ai_scores.sql` | wellbeing | Notificaciones y chat | Normalizes stored AI scores |
| `V87` | `add_parent_course_and_cohort_name_to_course_projection.sql` | course projection | Notificaciones y chat | Parent course and cohort name on the course projection (develop) |
| `V91` | `create_chat_message_citation.sql` | Notificaciones y chat agent mentions | — | Immutable RAG citations linked to the generated agent message. `document_id` is nullable so a repeated answer without that field still publishes. Numbered `V91` because develop already claimed `V87` |
| `V92` | `add_chat_message_agent_resolved_at.sql` | Notificaciones y chat agent mentions | — | Durable claim for agent timeouts so a restart or a second replica does not warn twice |
| `V93` | `chat_message_published_at.sql` | moderation visibility | Notificaciones y chat | `published_at` tombstone: a later block keeps the line in the room instead of vanishing |
| `V94` | `create_chat_room_invitation.sql` | HU-06 T03 | Gaby | `chat_room_invitation`: people invited to a friend group join only when they accept; one `PENDING` invitation per person and group (partial unique index); seeds `TPL_CHAT_GROUP_INVITATION`, the `CHAT_GROUP_INVITATION` trigger and its `CHAT` category |
| `V103` | `align_discord_hash_columns_and_archive_effect.sql` | Discord and chat archive fixes | Notificaciones y chat | `state_hash` becomes `VARCHAR(64)` as the entities map it; channels left on `PURGE_SOCIAL` move to `UNTOUCHED` and the CHECK stops admitting the removed value |
| `V104` | `discord_dm_refused_at.sql` | Discord | develop | Tracks when Discord refused a 1:1 DM |
| `V108` | `add_chat_sound_preference.sql` | campaign chat | Notificaciones y chat | Independent chat sound flag on notification preferences |
| `V109` | `create_chat_broadcast.sql` | campaign chat | Notificaciones y chat | Durable diffusion campaigns and per-recipient delivery rows |
| `V110` | `create_chat_channel_pin.sql` | campaign chat | Notificaciones y chat | Up to three pinned messages per course group channel |
| `V111` | `create_chat_poll.sql` | campaign chat | Notificaciones y chat | Polls, options and votes attached to a group message |
| `V112` | `create_chat_audio_attachment.sql` | campaign chat | Notificaciones y chat | Audio attachment metadata; bytes live in the configured volume |
| `V113` | `add_chat_broadcast_messages.sql` | campaign chat | Notificaciones y chat | Turns each campaign into a message thread and backfills existing campaigns |
| `V114` | `add_broadcast_idempotency.sql` | campaign chat | Notificaciones y chat | Optional `Idempotency-Key` storage for campaign creation and append |
| `V115` | `add_broadcast_recipient_status_check.sql` | campaign chat | Notificaciones y chat | Database CHECK for the two delivery statuses |
| `V116` | `add_message_request_notified_at.sql` | campaign chat | Notificaciones y chat | Tracks the one-time bell notification of a request without preview |
| `V117` | `add_alerts_notification_category.sql` | notifications | develop | Separates critical alerts into the ALERTS category |
| `V118` | `notifications_organization_scope.sql` | ADOPT-NOTIF | Identidad | Adds organization ownership to notification rows |
| `V119` | `chat_and_governance_organization_scope.sql` | ADOPT-NOTIF | Identidad | Adds organization ownership to course, channel, moderation and governance rows |
| `V120` | `suspended_organization.sql` | ADOPT-NOTIF | Identidad | Persists organizations whose streams are suspended |
| `V121` | `scope_course_owned_notifications_data.sql` | ADOPT-NOTIF | Identidad | Scopes retention, incidents, external groups, alerts and wellbeing rows to their course |
| `V128` | `chat_message_request_declined_notification.sql` | HU3/13 | Gaby | Seeds `TPL_CHAT_MESSAGE_REQUEST_DECLINED`, the `CHAT_MESSAGE_REQUEST_DECLINED` trigger and its `CHAT` category: the bell row that tells a requester their message request was declined |
| `V135` | `community_preference_category.sql` | #379 | Notificaciones y chat | Copies every `SISTEMA` preference and channel cell to the new `COMUNIDAD` category and adds `COMMUNITY` to Telegram/Discord accounts subscribed to `SYSTEM`, so community notices stay as silenced as they were |

TODO: verify open pull requests before reserving `V122` for removing the notification organization
defaults after the mixed-version rollout.

A second `create_moderation_outbox.sql` that was `V33` is gone: it repeated `V31` word for word (both use
`IF NOT EXISTS`), left over from renumbering the same migration on two branches.

### Why the numbers moved

The chat migrations used to be `V1`–`V7` in the module's own history. When the module joined the
notifications application they were renumbered into the single history: the notifications ones kept
`V1`–`V19` and the chat ones became `V20` onwards. The original `V4` reservation for HU3/12 (this
migration) is gone, which is why it is `V33` now: `V28`–`V32` were claimed while the story was open.

## Rules

1. One migration per story, named `V<n>__<what_it_does>.sql`.
2. Never modify an applied migration. Add a compatible one.
3. A migration that references another module's tables does not belong here.
4. Every domain invariant that can be a `CHECK` is a `CHECK`. One that has to read another row is a
   trigger, and the trigger says in its exception what rule was broken.
5. Add your row to the table above in the same pull request.
