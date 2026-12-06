package com.utn.socialnotifications.bienestar.exception;

/**
 * Raised when a challenge cannot be placed in any course because the curriculum data is not
 * available yet.
 *
 * <p>It is an ingestion error, not a data error: the event is valid, but the mapping it needs is
 * still under discussion with the courses and challenges groups. The listener lets it bubble so the
 * poller retries and the record ends up in the topic dead letter, where it can be replayed once the
 * real contract lands.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public class UnresolvedCurriculumException extends RuntimeException {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param challengeId challenge that could not be placed.
     */
    public UnresolvedCurriculumException(final String challengeId) {
        super("No course mapping is known for challenge '" + challengeId
                + "'; open issue with the curriculum groups and replay from the dead letter topic");
    }
}
