package com.utn.socialnotifications.chat.moderation.service;

import java.util.Optional;
import java.util.UUID;

/**
 * Finds the organization that owns a course cohort.
 *
 * <p>The Gateway rejects a call to the LLM moderation endpoint that does not say which organization
 * it acts for, and the moderation runs on a worker thread where the organization of the original
 * HTTP request is not available. The owner of the cohort is the only reliable source.</p>
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface CohortOrganizationResolver {

    /**
     * Looks up the owner of a cohort.
     *
     * @param courseCohortId cohort identifier as sent to the LLM service; may be null or blank.
     * @return the owning organization, or empty when the cohort is missing or unknown.
     */
    Optional<UUID> organizationOf(String courseCohortId);
}
