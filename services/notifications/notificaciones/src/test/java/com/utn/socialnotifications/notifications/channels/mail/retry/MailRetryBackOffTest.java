package com.utn.socialnotifications.notifications.channels.mail.retry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.config.KafkaTopicsProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties.RetryProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties.RetryProperties.ExponentialRetryConfig;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties.RetryProperties.FixedRetryConfig;
import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.retry.backoff.FixedBackOffPolicy;
import org.springframework.retry.policy.SimpleRetryPolicy;
import org.springframework.retry.support.RetryTemplate;

class MailRetryBackOffTest {

    @Test
    void usesExponentialBackOffWhenMultiplierIsGreaterThanOne() {
        RetryTemplate template = backOff(2.0).templateFor(RetryPolicyClass.SHORT);
        assertTrue(backOffPolicy(template) instanceof ExponentialBackOffPolicy);
        assertTrue(retryPolicy(template) instanceof SimpleRetryPolicy);
    }

    @Test
    void usesFixedBackOffWhenMultiplierIsOne() {
        RetryTemplate template = backOff(1.0).templateFor(RetryPolicyClass.SHORT);
        assertTrue(backOffPolicy(template) instanceof FixedBackOffPolicy);
    }

    @Test
    void usesFixedBackOffWhenMultiplierIsBelowOne() {
        RetryTemplate template = backOff(0.5).templateFor(RetryPolicyClass.SHORT);
        assertTrue(backOffPolicy(template) instanceof FixedBackOffPolicy);
    }

    @Test
    void quotaLaneRetriesConfiguredNumberOfAttempts() {
        RetryTemplate template = backOff(1.0).templateFor(RetryPolicyClass.QUOTA);
        SimpleRetryPolicy policy = (SimpleRetryPolicy) retryPolicy(template);
        assertEquals(8, policy.getMaxAttempts());

        AtomicInteger attempts = new AtomicInteger();
        Object result = template.execute(
                context -> {
                    attempts.incrementAndGet();
                    throw new RuntimeException("still failing");
                },
                context -> "recovered");
        assertEquals(8, attempts.get());
        assertEquals("recovered", result);
    }

    @Test
    void defaultsToShortTemplateWhenPolicyIsNull() {
        MailRetryBackOff backOff = backOff(1.5);
        RetryTemplate defaultTemplate = backOff.templateFor(null);
        assertSame(defaultTemplate, backOff.templateFor(RetryPolicyClass.SHORT));
    }

    @Test
    void standardLaneKeepsItsOwnExponentialInterval() {
        MailRetryBackOff retry = backOff(2.0);
        RetryTemplate standard = retry.templateFor(RetryPolicyClass.STANDARD);
        assertNotSame(standard, retry.templateFor(RetryPolicyClass.SHORT));
        ExponentialBackOffPolicy policy = (ExponentialBackOffPolicy) backOffPolicy(standard);
        assertEquals(60L, policy.getInitialInterval());
        assertEquals(2.0d, policy.getMultiplier());
    }

    @Test
    void quotaLaneKeepsTheConfiguredFixedDelay() {
        FixedBackOffPolicy policy = (FixedBackOffPolicy) backOffPolicy(
                backOff(1.0).templateFor(RetryPolicyClass.QUOTA));
        assertEquals(90L, policy.getBackOffPeriod());
    }

    @Test
    void anUnknownOrNullTopicStaysOnTheShortLane() {
        MailRetryBackOff retry = backOff(1.5);
        KafkaTopicsProperties topics = new KafkaTopicsProperties();
        assertEquals(RetryPolicyClass.STANDARD, retry.policyForTopic(topics.getMailEventsRetryStandard()));
        assertEquals(RetryPolicyClass.QUOTA, retry.policyForTopic(topics.getMailEventsRetryQuota()));
        assertEquals(RetryPolicyClass.SHORT, retry.policyForTopic(topics.getMailEventsRetryShort()));
        assertEquals(RetryPolicyClass.SHORT, retry.policyForTopic("unknown"));
        assertEquals(RetryPolicyClass.SHORT, retry.policyForTopic(null));
    }

    private MailRetryBackOff backOff(final double multiplier) {
        ExponentialRetryConfig shortLane = new ExponentialRetryConfig(3, Duration.ofMillis(10), multiplier);
        ExponentialRetryConfig standard = new ExponentialRetryConfig(3, Duration.ofMillis(60), multiplier);
        FixedRetryConfig quota = new FixedRetryConfig(8, Duration.ofMillis(90));
        MailingProperties properties = new MailingProperties(null, null, 30, null,
                new RetryProperties(shortLane, standard, quota), Map.of());
        return new MailRetryBackOff(properties, new KafkaTopicsProperties());
    }

    private Object backOffPolicy(final RetryTemplate template) {
        return field(template, "backOffPolicy");
    }

    private Object retryPolicy(final RetryTemplate template) {
        return field(template, "retryPolicy");
    }

    private Object field(final RetryTemplate template, final String name) {
        try {
            java.lang.reflect.Field field = RetryTemplate.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(template);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}