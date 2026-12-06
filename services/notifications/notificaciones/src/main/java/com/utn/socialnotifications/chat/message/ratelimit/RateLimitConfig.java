package com.utn.socialnotifications.chat.message.ratelimit;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Wiring of the send rate limit. The settings are bound and never built, so this class carries no
 * method: its only job is to tell the context that {@link RateLimitProperties} exists. It lives in
 * this package rather than in {@code config} because everything it registers lives here.
 */
@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class RateLimitConfig {
}
