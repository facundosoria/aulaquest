package com.utn.socialnotifications.notifications.iagovernance.service;

import ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.iagovernance.dto.IaGovernanceAlertsResponse;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceAlertRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consultation of AI-governance alerts for docentes and admins (G02 HU2/6, T05).
 *
 * <p>Visibility rule of the story: an ADMIN sees every alert of their organization, a docente sees
 * only the ones addressed to them. Alerts of another organization are never visible, to anyone.
 * Students never reach this service — the endpoint is closed by role.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class IaGovernanceAlertQueryService {

    /** Alert persistence. */
    private final IaGovernanceAlertRepository alertRepository;

    /** Rollout-aware organization context. */
    private final OrganizationContext organizationContext;

    /** Starter guard for the persisted alert owner. */
    private final ResourceOrgGuard resourceOrgGuard;

    /**
     * Creates the query service.
     *
     * @param alerts alert persistence.
     */
    public IaGovernanceAlertQueryService(final IaGovernanceAlertRepository alerts) {
        this(alerts, new OrganizationContext(), null);
    }

    /**
     * Creates the query service with row-level organization validation.
     *
     * @param alerts alert persistence.
     * @param organizations rollout-aware organization context.
     * @param guard starter row-level organization guard.
     */
    @Autowired
    public IaGovernanceAlertQueryService(final IaGovernanceAlertRepository alerts,
                                         final OrganizationContext organizations,
                                         final ResourceOrgGuard guard) {
        this.alertRepository = alerts;
        this.organizationContext = organizations;
        this.resourceOrgGuard = guard;
    }

    /**
     * Lists the alerts the caller may see.
     *
     * @param organizationId organization of the caller.
     * @param callerId identifier of the caller.
     * @param admin whether the caller holds the ADMIN role.
     * @param courseId optional course filter, only honoured for admins.
     * @param pageable pagination parameters.
     * @return the alerts visible to the caller.
     */
    @Transactional(readOnly = true)
    public IaGovernanceAlertsResponse list(final UUID organizationId, final UUID callerId, final boolean admin,
                                           final UUID courseId, final Pageable pageable) {
        return IaGovernanceAlertsResponse.from(pageFor(organizationId, callerId, admin, courseId, pageable));
    }

    /**
     * Resolves the page of alerts according to the visibility rule.
     *
     * @param organizationId organization of the caller.
     * @param callerId identifier of the caller.
     * @param admin whether the caller holds the ADMIN role.
     * @param courseId optional course filter.
     * @param pageable pagination parameters.
     * @return the page of alerts.
     */
    private Page<IaGovernanceAlert> pageFor(final UUID organizationId, final UUID callerId, final boolean admin,
                                            final UUID courseId, final Pageable pageable) {
        if (!admin) {
            return alertRepository.findByOrganizationIdAndRecipientIdOrderByCreatedAtDesc(
                    organizationId, callerId, pageable);
        }
        if (courseId == null) {
            return alertRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId, pageable);
        }
        return alertRepository.findByOrganizationIdAndCourseIdOrderByCreatedAtDesc(
                organizationId, courseId, pageable);
    }

    /**
     * Marks an alert as read, as CA3 requires when the recipient opens the calibration console.
     *
     * <p>A docente may only mark their own alert; an admin may mark any of their organization. An alert that exists but
     * belongs to somebody else answers the same 404 as one that does not exist, so the endpoint
     * never reveals alerts the caller may not see.
     *
     * @param organizationId organization of the caller; an alert of another one answers 404.
     * @param alertId alert identifier.
     * @param callerId identifier of the caller.
     * @param admin whether the caller holds the ADMIN role.
     * @param readAt moment the alert was opened.
     */
    @Transactional
    public void markRead(final UUID organizationId, final UUID alertId, final UUID callerId, final boolean admin,
                         final Instant readAt) {
        Optional<IaGovernanceAlert> alert = admin
                ? alertRepository.findByOrganizationIdAndId(organizationId, alertId)
                : alertRepository.findByOrganizationIdAndIdAndRecipientId(organizationId, alertId, callerId);
        IaGovernanceAlert persisted = alert.orElseThrow(ApiException::governanceAlertNotFound);
        organizationContext.require(resourceOrgGuard, persisted.getOrganizationId());
        persisted.markRead(readAt);
    }
}
