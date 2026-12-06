-- Migration: V94__create_chat_room_invitation.sql
-- Description: Invitations to friend groups (HU-06 T03).
--
-- Creating a friend group, or adding people to one, no longer puts them in the room: each person
-- gets an invitation and joins only when they accept it. The invitation rings the bell
-- ("{Nombre} te invitó al grupo {Grupo}") and waits in the person's pending invitations.

CREATE TABLE chat_room_invitation (
    id UUID PRIMARY KEY,
    channel_id UUID NOT NULL,
    inviter_id UUID NOT NULL,
    invitee_id UUID NOT NULL,
    status VARCHAR(20) NOT NULL,
    invited_at TIMESTAMP WITH TIME ZONE NOT NULL,
    decided_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_chat_room_invitation_channel
        FOREIGN KEY (channel_id) REFERENCES chat_channel (id) ON DELETE CASCADE,
    CONSTRAINT ck_chat_room_invitation_status CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED')),
    CONSTRAINT ck_chat_room_invitation_pair CHECK (inviter_id <> invitee_id),
    CONSTRAINT ck_chat_room_invitation_decided_at
        CHECK (decided_at IS NULL OR decided_at >= invited_at)
);

-- One open invitation per person and group. A declined or accepted one stays as history, so the
-- person can be invited again later.
CREATE UNIQUE INDEX uk_chat_room_invitation_pending
    ON chat_room_invitation (channel_id, invitee_id)
    WHERE status = 'PENDING';

-- A person's pending invitations, newest first.
CREATE INDEX idx_chat_room_invitation_invitee
    ON chat_room_invitation (invitee_id, status, invited_at DESC);

INSERT INTO notification_templates (template_id, version, event_type, title_template, body_template,
                                    required_variables, fallback_values, variable_types, status,
                                    updated_by_admin_id, updated_at) VALUES
    ('TPL_CHAT_GROUP_INVITATION', 1, 'CHAT_GROUP_INVITATION', '{{inviter_name}} te invitó al grupo {{group_title}}',
     'Aceptá o rechazá la invitación desde el chat', '["inviter_name","group_title"]',
     '{"inviter_name":"Alguien","group_title":"Grupo"}',
     '{"inviter_name":"STRING","group_title":"STRING"}', 'APROBADA', 'system',
     TIMESTAMPTZ '2026-10-23T00:00:00Z');

INSERT INTO notification_trigger_catalog (id, trigger_id, trigger_name, template_id, status, channel,
                                          updated_by_admin_id, created_at, updated_at, version,
                                          system_required) VALUES
    ('44444444-1111-4111-8111-111111111140', 'CHAT_GROUP_INVITATION', 'Invitación a un grupo',
     'TPL_CHAT_GROUP_INVITATION', 'ACTIVO', 'IN_APP', 'system',
     TIMESTAMPTZ '2026-10-23T00:00:00Z', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0, TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('CHAT_GROUP_INVITATION', 'CHAT', 'system', TIMESTAMPTZ '2026-10-23T00:00:00Z', 0);
