package ar.edu.utn.frc.tup.p4.community.integration.kafka;

/**
 * Kind of content an event points at, matching the declared
 * {@code target_type} of the community.events payloads.
 */
public enum CommunityEventTargetType {

    /** Question or post content. */
    POST,

    /** Answer to a question. */
    ANSWER,

    /** Comment written on a post or on an answer. */
    COMMENT
}
