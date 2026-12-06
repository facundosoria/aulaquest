package com.utn.socialnotifications.common.security;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** Host beans shared by the authorization starter and Notifications error handling. */
@Configuration
public class AuthzHostConfiguration {

    /**
     * Supplies the UTC clock used for permission cache freshness and common problem timestamps.
     *
     * @return UTC clock.
     */
    // DateTimeConfig also exposes a UTC Clock; prefer this host bean for starter injection.
    @Primary
    @Bean
    @ConditionalOnMissingBean(Clock.class)
    public Clock notificationClock() {
        return Clock.systemUTC();
    }
}
