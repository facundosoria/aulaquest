package com.utn.socialnotifications.chat.message;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Body of a send request. It carries the text and, optionally, the identifier the client gave the
 * message and the message it answers: the author comes from the gateway.
 *
 * @param content message text. It must be a JSON string.
 * @param clientMessageId identifier the client generated, up to 80 characters. A retry with the same
 *                        identifier gets the message already stored. It must be a JSON string.
 * @param parentMessageId message this one answers, in the same channel.
 * @param replyType {@code THREAD_REPLY} or {@code QUOTE}; absent means a thread reply when there is a
 *                  parent. It must be a JSON string.
 * @param mentions members of a course group the message mentions (HU3/16), as the ids the client
 *                 picked; never null. It must be a JSON array of UUID strings.
 */
@JsonDeserialize(using = SendMessageRequestDeserializer.class)
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record SendMessageRequest(String content,
                                 String clientMessageId,
                                 UUID parentMessageId,
                                 String replyType,
                                 @Schema(description = "Members of the course group to mention (HU3/16). Only COURSE_GROUP rooms"
                                         + " take mentions: anywhere else the @ stays plain text. At most 10 distinct ids;"
                                         + " more is a 400 VALIDATION_TOO_LONG on the field mentions with max=10. Duplicates, the"
                                         + " sender and people outside the room are dropped silently.")
                                 List<UUID> mentions) {

    /**
     * Keeps the list of mentions immutable and never null.
     *
     * @param content message text.
     * @param clientMessageId identifier the client generated.
     * @param parentMessageId message this one answers.
     * @param replyType how it relates to the parent.
     * @param mentions people mentioned.
     */
    public SendMessageRequest {
        mentions = mentions == null ? List.of() : List.copyOf(mentions);
    }

    /**
     * A request that mentions nobody.
     *
     * @param text message text.
     * @param clientId identifier the client generated.
     * @param parent message this one answers.
     * @param reply how it relates to the parent.
     */
    public SendMessageRequest(final String text, final String clientId, final UUID parent, final String reply) {
        this(text, clientId, parent, reply, List.of());
    }

    /**
     * A request that answers nothing and that the client will not retry under an identifier.
     *
     * @param text message text.
     */
    public SendMessageRequest(final String text) {
        this(text, null, null, null);
    }

    /**
     * A request that answers nothing.
     *
     * @param text message text.
     * @param clientId identifier the client generated.
     */
    public SendMessageRequest(final String text, final String clientId) {
        this(text, clientId, null, null);
    }
}
