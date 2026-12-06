package com.utn.socialnotifications.chat.message;

/**
 * Represents reasons for rejecting message content.
 */
public enum ContentRejection {
    /**
     * Content is blank or null.
     */
    BLANK,

    /**
     * Content exceeds maximum allowed length.
     */
    TOO_LONG,

    /**
     * Content contains unsupported format (e.g., base64 images, data URIs).
     */
    UNSUPPORTED_CONTENT,

    /**
     * The client message identifier is longer than the storage allows.
     */
    INVALID_CLIENT_ID,

    /**
     * The message mentions more people than one message may (HU3/16).
     */
    TOO_MANY_MENTIONS;
}
