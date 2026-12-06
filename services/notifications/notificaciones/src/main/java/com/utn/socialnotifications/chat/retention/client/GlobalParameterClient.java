package com.utn.socialnotifications.chat.retention.client;

import java.util.Optional;
import java.util.UUID;

/**
 * Client for fetching the effective configuration parameters of one organization from Backoffice.
 */
@SuppressWarnings("PMD.CommentSize")
public interface GlobalParameterClient {

    /**
     * Retrieves the effective value of a parameter for one organization: the organization override
     * when it has one, otherwise the platform default.
     *
     * @param parameterKey key of the parameter (e.g. PAR-16, PAR-17).
     * @param organizationId organization the value is read for.
     * @return response if found and healthy, empty if unavailable or errored.
     */
    Optional<GlobalParameterResponse> getParameter(String parameterKey, UUID organizationId);
}
