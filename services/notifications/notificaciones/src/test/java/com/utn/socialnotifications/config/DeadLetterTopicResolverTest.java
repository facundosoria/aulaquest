package com.utn.socialnotifications.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DeadLetterTopicResolverTest {

    private final KafkaTopicsProperties topics = new KafkaTopicsProperties();
    private final DeadLetterTopicResolver resolver = new DeadLetterTopicResolver(topics);

    @Test
    void mailTopicsRouteToSingleLowercaseDlt() {
        assertEquals(topics.getMailEventsDlt(), resolver.resolveFor(topics.getMailEventsRetryShort()));
        assertEquals(topics.getMailEventsDlt(), resolver.resolveFor(topics.getMailEventsRetryStandard()));
        assertEquals(topics.getMailEventsDlt(), resolver.resolveFor(topics.getMailEventsRetryQuota()));
    }

    @Test
    void otherTopicsKeepTheDltSuffix() {
        assertEquals("challenges.events.DLT", resolver.resolveFor(topics.getChallengesResults()));
        assertEquals("notifications.events.DLT", resolver.resolveFor(topics.getSystemNotifications()));
        assertEquals("llm.events.DLT", resolver.resolveFor(topics.getSystemModeration()));
        assertEquals("courses.events.DLT", resolver.resolveFor(topics.getCoursesLifecycle()));
    }

    @Test
    void anUnknownTopicReceivesTheDltSuffix() {
        assertEquals("custom.topic.DLT", resolver.resolveFor("custom.topic"));
    }

    @Test
    void theMailLetterboxItselfIsNotTreatedAsARetryLane() {
        assertEquals(topics.getMailEventsDlt() + ".DLT", resolver.resolveFor(topics.getMailEventsDlt()));
    }
}