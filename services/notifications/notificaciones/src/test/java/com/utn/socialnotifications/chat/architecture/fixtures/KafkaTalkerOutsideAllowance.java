package com.utn.socialnotifications.chat.architecture.fixtures;

import org.springframework.kafka.core.KafkaTemplate;

/**
 * Fixture for R8: it lives under {@code ..chat..} and holds a {@code KafkaTemplate} without being one
 * of the named talkers, which is exactly what R8 must catch. Never referenced by production code.
 */
public class KafkaTalkerOutsideAllowance {

    private final KafkaTemplate<String, String> kafkaTemplate;

    /**
     * Creates the fixture.
     *
     * @param kafkaTemplate template the fixture must hold to break the rule
     */
    public KafkaTalkerOutsideAllowance(final KafkaTemplate<String, String> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    /**
     * Hands back the template it was given, which R8 must reject.
     *
     * @return the template held outside the allowance
     */
    public KafkaTemplate<String, String> kafkaTemplate() {
        return kafkaTemplate;
    }
}
