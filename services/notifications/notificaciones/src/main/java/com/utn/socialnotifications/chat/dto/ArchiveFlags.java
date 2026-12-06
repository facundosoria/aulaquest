package com.utn.socialnotifications.chat.dto;

import com.utn.socialnotifications.chat.conversation.ArchiveEffect;

/**
 * What Fran applies when the course is archived. Lucas reads the moderation flag.
 *
 * @param archiveEffect retention instruction.
 * @param aiInteractionsPreserved true when @agente turns survive the social purge.
 * @param pendingModerationKept true when a purge must leave moderation rows.
 */
public record ArchiveFlags(
        ArchiveEffect archiveEffect,
        boolean aiInteractionsPreserved,
        boolean pendingModerationKept) {
}
