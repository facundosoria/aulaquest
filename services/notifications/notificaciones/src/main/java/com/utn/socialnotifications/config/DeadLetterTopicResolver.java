package com.utn.socialnotifications.config;

import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Resolves the dead letter topic for a consumed topic.
 *
 * <p>Mail retry lanes use {@code mail.events.dlt}.
 * Other topics use {@code {topic}.DLT}.</p>
 */
@Component
@Profile("kafka")
public class DeadLetterTopicResolver {

    /** Default dead letter suffix for non-mail topics. */
    private static final String DLT_SUFFIX = ".DLT";

    /** Topics whose dead letters go to the single mail letterbox. */
    private final List<String> mailTopics;

    /** Canonical mail dead letter topic. */
    private final String mailDlt;

    /**
     * Creates the resolver from the configured topic names.
     *
     * @param topics Kafka topic names.
     */
    public DeadLetterTopicResolver(final KafkaTopicsProperties topics) {
        this.mailTopics = List.of(
                topics.getMailEventsRetryShort(),
                topics.getMailEventsRetryStandard(),
                topics.getMailEventsRetryQuota()
        );
        this.mailDlt = topics.getMailEventsDlt();
    }

    /**
     * Returns the dead letter topic for a given source topic.
     *
     * @param sourceTopic topic whose records failed.
     * @return the canonical dead letter topic.
     */
    public String resolveFor(final String sourceTopic) {
        if (mailTopics.contains(sourceTopic)) {
            return mailDlt;
        }
        return sourceTopic + DLT_SUFFIX;
    }
}
