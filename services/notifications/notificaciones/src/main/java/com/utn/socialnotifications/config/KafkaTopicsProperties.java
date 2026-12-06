package com.utn.socialnotifications.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Kafka topic names used by the service.
 */
@ConfigurationProperties(prefix = "app.kafka.topics")
public class KafkaTopicsProperties {

    /** Courses lifecycle topic. */
    private String coursesLifecycle = "courses.events";

    /** Challenges results topic. */
    private String challengesResults = "challenges.events";

    /** Canonical notifications topic. In-app alerts and transactional email land here. */
    private String systemNotifications = "notifications.events";

    /** LLM and AI governance topic. */
    private String systemModeration = "llm.events";

    /** Short retry lane topic. */
    private String mailEventsRetryShort = "mail.events.retry.short";

    /** Standard retry lane topic. */
    private String mailEventsRetryStandard = "mail.events.retry.standard";

    /** Quota retry lane topic. */
    private String mailEventsRetryQuota = "mail.events.retry.quota";

    /** Dead letter topic. */
    private String mailEventsDlt = "mail.events.dlt";

    /** Users domain topic. User lifecycle events land here. */
    private String userEvents = "users.events";

    /** Identity audit topic. Password changes and other account audit facts land here. */
    private String identityAuditEvents = "identity.audit.events";

    /** Topic of the LLM / AI evaluation domain (Tema 07), canonical home of calibration incidents. */
    private String llmEvents = "llm.events";

    /** Administration domain topic. Global configuration changes land here. */
    private String administrationEvents = "administration.events";

    /** Dead-letter topic for administration.events. */
    private String administrationEventsDlt = "administration.events.DLT";

    /** Chat domain topic (HU 5/2 - T03). */
    private String chatEvents = "chat.events";

    /** Community domain topic (G08). Questions and answers notices for students and docentes. */
    private String communityEvents = "community.events";

    public String getCoursesLifecycle() {
        return coursesLifecycle;
    }

    public void setCoursesLifecycle(final String value) {
        this.coursesLifecycle = value;
    }

    public String getChallengesResults() {
        return challengesResults;
    }

    public void setChallengesResults(final String value) {
        this.challengesResults = value;
    }

    public String getSystemNotifications() {
        return systemNotifications;
    }

    public void setSystemNotifications(final String value) {
        this.systemNotifications = value;
    }

    /**
     * Gets the LLM domain topic.
     *
     * @return the topic name.
     */
    public String getLlmEvents() {
        return llmEvents;
    }

    /**
     * Sets the LLM domain topic.
     *
     * @param value the topic name.
     */
    public void setLlmEvents(final String value) {
        this.llmEvents = value;
    }

    public String getSystemModeration() {
        return systemModeration;
    }

    public void setSystemModeration(final String value) {
        this.systemModeration = value;
    }

    public String getMailEventsRetryShort() {
        return mailEventsRetryShort;
    }

    public void setMailEventsRetryShort(final String value) {
        this.mailEventsRetryShort = value;
    }

    public String getMailEventsRetryStandard() {
        return mailEventsRetryStandard;
    }

    public void setMailEventsRetryStandard(final String value) {
        this.mailEventsRetryStandard = value;
    }

    public String getMailEventsRetryQuota() {
        return mailEventsRetryQuota;
    }

    public void setMailEventsRetryQuota(final String value) {
        this.mailEventsRetryQuota = value;
    }

    public String getMailEventsDlt() {
        return mailEventsDlt;
    }

    public void setMailEventsDlt(final String value) {
        this.mailEventsDlt = value;
    }

    public String getUserEvents() {
        return userEvents;
    }

    public void setUserEvents(final String value) {
        this.userEvents = value;
    }

    /**
     * Gets the identity audit topic.
     *
     * @return the topic name.
     */
    public String getIdentityAuditEvents() {
        return identityAuditEvents;
    }

    /**
     * Sets the identity audit topic.
     *
     * @param value the topic name.
     */
    public void setIdentityAuditEvents(final String value) {
        this.identityAuditEvents = value;
    }

    /**
     * Gets the administration domain topic.
     *
     * @return the topic name.
     */
    public String getAdministrationEvents() {
        return administrationEvents;
    }

    /**
     * Sets the administration domain topic.
     *
     * @param value the topic name.
     */
    public void setAdministrationEvents(final String value) {
        this.administrationEvents = value;
    }

    /**
     * Gets the dead-letter topic for administration.events.
     *
     * @return the topic name.
     */
    public String getAdministrationEventsDlt() {
        return administrationEventsDlt;
    }

    /**
     * Sets the dead-letter topic for administration.events.
     *
     * @param value the topic name.
     */
    public void setAdministrationEventsDlt(final String value) {
        this.administrationEventsDlt = value;
    }

    /**
     * Gets the chat domain topic.
     *
     * @return the topic name.
     */
    public String getChatEvents() {
        return chatEvents;
    }

    /**
     * Sets the chat domain topic.
     *
     * @param value the topic name.
     */
    public void setChatEvents(final String value) {
        this.chatEvents = value;
    }

    /**
     * Returns the community domain topic.
     *
     * @return the topic name.
     */
    public String getCommunityEvents() {
        return communityEvents;
    }

    /**
     * Sets the community domain topic.
     *
     * @param value the topic name.
     */
    public void setCommunityEvents(final String value) {
        this.communityEvents = value;
    }
}

