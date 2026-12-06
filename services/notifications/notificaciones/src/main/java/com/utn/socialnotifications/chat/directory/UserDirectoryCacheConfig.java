package com.utn.socialnotifications.chat.directory;

import org.springframework.context.annotation.Configuration;

/**
 * Names of the caches holding the Users directory answers (HU3/5, T04).
 *
 * <p>Spring's cache support is enabled elsewhere ({@code CourseCacheConfig}); the store and the TTL
 * live in {@code application.yml} ({@code spring.cache.*}). The cache sits between the chat callers
 * and the HTTP client, so a repeated search or lookup is answered from Redis without a round-trip,
 * which is what keeps the endpoint under its latency budget.</p>
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public final class UserDirectoryCacheConfig {

    /** Cache of the directory search, keyed by term and page. */
    public static final String SEARCH = "userDirectorySearch";

    /** Cache of a single account lookup, keyed by user id. */
    public static final String LOOKUP = "userDirectoryLookup";

    /** Cache of a batch lookup, keyed by the id list. */
    public static final String BY_IDS = "userDirectoryByIds";
}
