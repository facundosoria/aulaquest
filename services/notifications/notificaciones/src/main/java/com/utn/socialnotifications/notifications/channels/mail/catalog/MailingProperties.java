package com.utn.socialnotifications.notifications.channels.mail.catalog;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.bind.Name;

@ConfigurationProperties(prefix = "app.mailing")
public record MailingProperties(String transport, String from, @DefaultValue("30") int retentionDays,
                                RateLimitProperties ratelimit, RetryProperties retry,
                                Map<String, TemplateDefinition> templates) {

    public MailingProperties {
        templates = templates == null ? Map.of() : templates;
    }

    public record RateLimitProperties(@DefaultValue("300") int perProducerPerMinute,
                                      @DefaultValue("5") int perRecipientPer10Min,
                                      Map<String, Integer> producers) {
        public RateLimitProperties {
            producers = producers == null ? Map.of() : producers;
        }
    }

    public record RetryProperties(@Name("short") ExponentialRetryConfig shortLane,
                                  ExponentialRetryConfig standard,
                                  FixedRetryConfig quota) {

        public record ExponentialRetryConfig(int attempts, Duration initialDelay, double multiplier) {
        }

        public record FixedRetryConfig(int attempts, Duration fixedDelay) {
        }
    }
}
