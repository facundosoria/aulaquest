package com.utn.socialnotifications.chat.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Body of writing to a person, as the web client sends it.
 *
 * <p>The public contract is {@code peer_id}, {@code course_id} and {@code preview}. The older
 * names {@code recipient_id} and {@code content} are still accepted so existing clients keep
 * working. {@code preview} is optional: a request may be created without a first message.</p>
 *
 * @param recipientId person written to.
 * @param courseId optional course context sent by the client; the folder is still decided by the
 *                 active courses the pair shares.
 * @param content first message text; optional.
 * @param clientMessageId identifier the client generated, so a retry is recognised; optional.
 */
@SuppressWarnings("PMD.CommentSize")
public record WriteToPersonRequest(
        @JsonProperty("peer_id") @JsonAlias("recipient_id") UUID recipientId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("preview") @JsonAlias("content") String content,
        @JsonProperty("client_message_id") String clientMessageId) {

    /** Alias used by the current web client. */
    public UUID peerId() {
        return recipientId;
    }

    /** Alias used by the current web client. */
    public String preview() {
        return content;
    }
}
