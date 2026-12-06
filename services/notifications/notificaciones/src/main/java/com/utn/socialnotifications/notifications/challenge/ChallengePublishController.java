package com.utn.socialnotifications.notifications.challenge;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.mock.desafios.dto.PublishChallengeMockRequest;
import com.utn.socialnotifications.mock.desafios.dto.PublishChallengeMockResponse;
import com.utn.socialnotifications.notifications.dto.ChallengeNotificationPreview;
import com.utn.socialnotifications.notifications.dto.ChallengePublishedPayload;
import com.utn.socialnotifications.notifications.service.ChallengePublishNotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Docente endpoints for the challenge bell copy: a preview, and the publish
 * that stores it.
 *
 * <p>Publish fans the notification out in this process. The challenges service
 * remains the producer of {@code CHALLENGE_PUBLISHED} on the bus; this route
 * is the one the gateway can reach.
 */
@RestController
@RequestMapping("${app.api.private-path}/docente/desafios")
@SuppressWarnings("PMD.CommentSize")
public class ChallengePublishController {

    /** Event type published on {@code challenges.events}. */
    private static final String EVENT_TYPE = "CHALLENGE_PUBLISHED";

    /** Producer name recorded on the in-process envelope. */
    private static final String PRODUCER = "tema-11-social-notifications";

    /** Current event contract version. */
    private static final int EVENT_VERSION = 1;

    /** No Kafka offset exists on this path. */
    private static final Acknowledgment NO_OP_ACKNOWLEDGMENT = ChallengePublishController::acknowledgeInProcess;

    /** In-process fan-out of a published desafío. */
    private final ChallengePublishNotificationService challengePublishNotificationService;

    /** Titular check for the comisión. */
    private final CommissionDocenteGuard commissionDocenteGuard;

    /** Resolves the trusted gateway organization. */
    private final OrganizationContext organizationContext;

    /**
     * Creates the controller.
     *
     * @param service challenge-publish notification service.
     * @param guard titular check.
     * @param context organization scope resolver.
     */
    @Autowired
    public ChallengePublishController(final ChallengePublishNotificationService service,
                                      final CommissionDocenteGuard guard,
                                      final OrganizationContext context) {
        this.challengePublishNotificationService = service;
        this.commissionDocenteGuard = guard;
        this.organizationContext = context;
    }

    /**
     * Creates the controller for legacy single-organization callers such as standalone tests.
     *
     * @param service challenge-publish notification service.
     * @param guard titular check.
     */
    public ChallengePublishController(final ChallengePublishNotificationService service,
                                      final CommissionDocenteGuard guard) {
        this(service, guard, new OrganizationContext());
    }

    /**
     * Returns the bell copy the students would see, without storing it.
     *
     * @param desafioId published desafío identifier, used in the deep link.
     * @param request publish body, including the optional docente text.
     * @param principal authenticated caller; must be the titular of the comisión.
     * @return composed title, body, deep link and the custom-text counter.
     */
    @PostMapping("/{desafioId}/preview")
    @PreAuthorize("isAuthenticated() and principal.isUser()")
    public ChallengeNotificationPreview preview(@PathVariable final UUID desafioId,
                                                @Valid @RequestBody final PublishChallengeMockRequest request,
                                                @AuthenticationPrincipal final GatewayPrincipal principal) {
        requireCaller(request, principal);
        return challengePublishNotificationService.compose(toPayload(desafioId, request));
    }

    /**
     * Publishes a desafío and notifies every student in the request roster.
     *
     * @param desafioId published desafío identifier.
     * @param request publish body, including the optional docente text.
     * @param principal authenticated caller; must be the titular of the comisión.
     * @param organizationId optional organization sent by the gateway.
     * @return the event identifier and how many students were notified.
     */
    @PostMapping("/{desafioId}/publish")
    @PreAuthorize("isAuthenticated() and principal.isUser()")
    @RequirePermission(value = "notifications.challenge-publish.write", legacyRoles = {"PROFESSOR"})
    public PublishChallengeMockResponse publish(@PathVariable final UUID desafioId,
                                                @Valid @RequestBody final PublishChallengeMockRequest request,
                                                @AuthenticationPrincipal final GatewayPrincipal principal,
                                                @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                                        required = false) final UUID organizationId) {
        requireCaller(request, principal);
        UUID eventId = UUID.randomUUID();
        ChallengePublishedPayload payload = toPayload(desafioId, request);
        EventEnvelope<ChallengePublishedPayload> envelope = new EventEnvelope<>(
                eventId, EVENT_TYPE, EVENT_VERSION, Instant.now(), PRODUCER,
                organizationContext.resolve(organizationId), payload);
        challengePublishNotificationService.process(envelope, NO_OP_ACKNOWLEDGMENT);
        return new PublishChallengeMockResponse(eventId, request.studentUserIds().size());
    }

    private void requireCaller(final PublishChallengeMockRequest request, final GatewayPrincipal principal) {
        if (principal == null || !request.docenteId().toString().equals(principal.subjectId())) {
            throw ApiException.notTheDocente();
        }
        commissionDocenteGuard.requireTitular(request.comisionId(), request.docenteId());
    }

    private static ChallengePublishedPayload toPayload(final UUID desafioId, final PublishChallengeMockRequest request) {
        List<UUID> students = request.studentUserIds() == null ? List.of() : request.studentUserIds();
        return new ChallengePublishedPayload(
                request.docenteId(),
                desafioId,
                request.comisionId(),
                request.title(),
                request.dueDate(),
                request.customNotificationText(),
                students);
    }

    /**
     * Acknowledges an in-process publish. There is no Kafka offset to commit.
     */
    private static void acknowledgeInProcess() {
        // In-process path.
    }
}
