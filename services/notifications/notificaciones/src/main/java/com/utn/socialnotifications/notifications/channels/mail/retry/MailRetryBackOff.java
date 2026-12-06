package com.utn.socialnotifications.notifications.channels.mail.retry;

import com.utn.socialnotifications.config.KafkaTopicsProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties.RetryProperties;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties.RetryProperties.ExponentialRetryConfig;
import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties.RetryProperties.FixedRetryConfig;
import com.utn.socialnotifications.notifications.channels.mail.catalog.RetryPolicyClass;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.retry.backoff.FixedBackOffPolicy;
import org.springframework.retry.policy.SimpleRetryPolicy;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Component;

/**
 * Builds the retry templates that apply each lane backoff and attempt policy.
 */
@Component
@Profile("kafka")
public class MailRetryBackOff {

    private static final double MIN_EXPONENTIAL_MULTIPLIER = 1.0;

    private final KafkaTopicsProperties topics;
    private final Map<RetryPolicyClass, RetryTemplate> templates = new EnumMap<>(RetryPolicyClass.class);

    public MailRetryBackOff(final MailingProperties properties, final KafkaTopicsProperties topicProperties) {
        this.topics = topicProperties;
        RetryProperties retry = properties.retry();
        templates.put(RetryPolicyClass.SHORT, exponential(retry.shortLane()));
        templates.put(RetryPolicyClass.STANDARD, exponential(retry.standard()));
        templates.put(RetryPolicyClass.QUOTA, fixed(retry.quota()));
    }

    /**
     * Resolves the retry policy that owns the given topic name.
     *
     * @param topic consumed topic.
     * @return the retry policy for the lane, defaults to short.
     */
    public RetryPolicyClass policyForTopic(final String topic) {
        if (topic != null) {
            if (topic.equals(topics.getMailEventsRetryStandard())) {
                return RetryPolicyClass.STANDARD;
            }
            if (topic.equals(topics.getMailEventsRetryQuota())) {
                return RetryPolicyClass.QUOTA;
            }
        }
        return RetryPolicyClass.SHORT;
    }

    /**
     * Resolves the retry template for a policy.
     *
     * @param policy retry policy, defaults to short when null.
     * @return the retry template.
     */
    public RetryTemplate templateFor(final RetryPolicyClass policy) {
        return templates.get(policy == null ? RetryPolicyClass.SHORT : policy);
    }

    private RetryTemplate exponential(final ExponentialRetryConfig config) {
        RetryTemplate template = new RetryTemplate();
        template.setRetryPolicy(new SimpleRetryPolicy(config.attempts()));
        if (config.multiplier() <= MIN_EXPONENTIAL_MULTIPLIER) {
            FixedBackOffPolicy backOff = new FixedBackOffPolicy();
            backOff.setBackOffPeriod(config.initialDelay().toMillis());
            template.setBackOffPolicy(backOff);
            return template;
        }
        ExponentialBackOffPolicy backOff = new ExponentialBackOffPolicy();
        backOff.setInitialInterval(config.initialDelay().toMillis());
        backOff.setMultiplier(config.multiplier());
        template.setBackOffPolicy(backOff);
        return template;
    }

    private RetryTemplate fixed(final FixedRetryConfig config) {
        RetryTemplate template = new RetryTemplate();
        template.setRetryPolicy(new SimpleRetryPolicy(config.attempts()));
        FixedBackOffPolicy backOff = new FixedBackOffPolicy();
        backOff.setBackOffPeriod(config.fixedDelay().toMillis());
        template.setBackOffPolicy(backOff);
        return template;
    }
}