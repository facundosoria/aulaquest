package com.utn.socialnotifications.notifications.iagovernance.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import org.springframework.data.domain.Page;

/**
 * Paginated list of AI-governance alerts (G02 HU2/6, T05).
 *
 * <p>Mirrors the shape already used by the bell endpoints so the frontend consumes one contract.
 *
 * @param items alerts in the page.
 * @param page zero-based page index.
 * @param size page size.
 * @param total total number of alerts visible to the caller.
 * @param totalPages total number of pages.
 * @param hasNext whether another page follows.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record IaGovernanceAlertsResponse(
        List<IaGovernanceAlertDTO> items,
        int page,
        int size,
        long total,
        int totalPages,
        boolean hasNext) {

    /**
     * Maps a page of alerts to the API response.
     *
     * @param alerts page of alerts.
     * @return the response.
     */
    public static IaGovernanceAlertsResponse from(final Page<
            com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert> alerts) {
        return new IaGovernanceAlertsResponse(
                alerts.getContent().stream().map(IaGovernanceAlertDTO::from).toList(),
                alerts.getNumber(),
                alerts.getSize(),
                alerts.getTotalElements(),
                alerts.getTotalPages(),
                alerts.hasNext());
    }
}
