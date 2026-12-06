package com.utn.socialnotifications.chat.course.config;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;

/**
 * Turns on Spring's cache support for the course projection (HU3/12, T08).
 *
 * <p>The store and the TTL are configured in {@code application.yml} ({@code spring.cache.*}); this
 * only enables the annotations and names the cache the eligibility query lives in.</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableCaching
@SuppressWarnings("PMD.CommentSize")
public final class CourseCacheConfig {

    /** Name of the cache holding the active courses of a user. */
    public static final String ACTIVE_COURSES = "activeCourses";
}
