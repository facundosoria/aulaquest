package com.utn.socialnotifications.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class KafkaTopicsPropertiesTest {

    private final KafkaTopicsProperties topics = new KafkaTopicsProperties();

    @Test
    void exposesDefaultTopicNames() {
        assertEquals("courses.events", topics.getCoursesLifecycle());
        assertEquals("challenges.events", topics.getChallengesResults());
        assertEquals("notifications.events", topics.getSystemNotifications());
        assertEquals("llm.events", topics.getSystemModeration());
        assertEquals("mail.events.retry.short", topics.getMailEventsRetryShort());
        assertEquals("mail.events.retry.standard", topics.getMailEventsRetryStandard());
        assertEquals("mail.events.retry.quota", topics.getMailEventsRetryQuota());
        assertEquals("mail.events.dlt", topics.getMailEventsDlt());
        assertEquals("identity.audit.events", topics.getIdentityAuditEvents());
        assertEquals("chat.events", topics.getChatEvents());
        assertEquals("community.events", topics.getCommunityEvents());
    }

    @Test
    void settersRoundTripValues() {
        topics.setCoursesLifecycle("custom.courses");
        topics.setChallengesResults("custom.challenges");
        topics.setSystemNotifications("custom.system-notifications");
        topics.setSystemModeration("custom.llm");
        topics.setMailEventsRetryShort("custom.retry.short");
        topics.setMailEventsRetryStandard("custom.retry.standard");
        topics.setMailEventsRetryQuota("custom.retry.quota");
        topics.setMailEventsDlt("custom.dlt");
        topics.setIdentityAuditEvents("custom.identity.audit");
        topics.setChatEvents("custom.chat");
        topics.setCommunityEvents("custom.community");

        assertEquals("custom.courses", topics.getCoursesLifecycle());
        assertEquals("custom.challenges", topics.getChallengesResults());
        assertEquals("custom.system-notifications", topics.getSystemNotifications());
        assertEquals("custom.llm", topics.getSystemModeration());
        assertEquals("custom.retry.short", topics.getMailEventsRetryShort());
        assertEquals("custom.retry.standard", topics.getMailEventsRetryStandard());
        assertEquals("custom.retry.quota", topics.getMailEventsRetryQuota());
        assertEquals("custom.dlt", topics.getMailEventsDlt());
        assertEquals("custom.identity.audit", topics.getIdentityAuditEvents());
        assertEquals("custom.chat", topics.getChatEvents());
        assertEquals("custom.community", topics.getCommunityEvents());
    }
}