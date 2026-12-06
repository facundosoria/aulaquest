package com.utn.socialnotifications.chat.dto;

import java.util.UUID;

/**
 * Citation exposed with an agent answer.
 *
 * @param documentId source document identifier, or null.
 * @param documentName human-readable source document name.
 * @param pageNumber page number, or null.
 * @param chunkIndex chunk index, or null.
 * @param excerpt cited excerpt.
 */
public record ChatCitation(UUID documentId, String documentName, Integer pageNumber,
                           Integer chunkIndex, String excerpt) {
}
