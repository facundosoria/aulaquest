package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

/**
 * HU112 - The organization check of every resource, the in-service equivalent of the starter's
 * {@code ResourceOrgGuard}.
 *
 * <p>The organization of a resource is always read from its persisted row or from its persisted parent
 * (attempts, evaluations and corrections inherit it from their content); it never comes from the body, the
 * query string or the path. A resource of another organization answers exactly the same 404 as a resource that
 * does not exist: same status, same {@code ErrorApi} built by {@code ApiExceptionHandler}, same message for the
 * same URL. Missing rows keep failing in the services, with the very same messages used here.</p>
 *
 * <p>Why not the starter's guard: it reads the person from {@code AuthzIdentity}, which requires the gateway user
 * id to be a UUID, and builds its own problem body. This service keeps its {@code GatewayPrincipal} and its
 * {@code ErrorApi} contract, so the comparison lives here and the 404 comes from the same builder as any missing
 * row (see {@code docs/identity-adoption-notes.md}).</p>
 */
@Component
@RequiredArgsConstructor
public class OrganizationGuard {

    /** The 404 of a person without organization context: the generic one, no row is named. */
    public static final String NO_CONTEXT = "no encontramos lo que buscabas";

    /**
     * Same message as a missing attempt in {@code DraftService} and {@code EvaluationService}. Issue #189: it always
     * travels with {@code THEORY_ATTEMPT_NOT_FOUND}, for a missing attempt and for one of another organization.
     */
    public static final String NO_ATTEMPT = AttemptNotFoundException.MESSAGE;

    /** Same message as a missing content in the content readers. */
    public static final String NO_CONTENT = "no existe el contenido";

    /**
     * The 404 of an engine challenge without theoretical content: what the descriptor, the copy and the
     * opening of an attempt answer, so a challenge of another organization answers it too.
     */
    public static final String NO_CHALLENGE_CONTENT = "el desafio no tiene contenido teorico";

    /** Same message as a missing correction in {@code ManualCorrectionService}. */
    public static final String NO_CORRECTION = "no existe la correccion";

    /** Same message as a missing evaluation in {@code IntegrityAccessGuard} (HU115-117). */
    public static final String NO_EVALUATION = "no existe la evaluación";

    /** An optional query assertion retained for callers that already send it. */
    public static final String ORGANIZATION_PARAM = "organization_id";

    /** The organization of contents. */
    private final ContentRepository contents;

    /** The organization of attempts, through their content. */
    private final DraftAttemptRepository drafts;

    /** The organization of corrections, through their evaluation and content. */
    private final ManualCorrectionRepository corrections;

    /** The organization of evaluations, through their content. */
    private final EvaluationRepository evaluations;

    /**
     * The organization of a person, or the generic 404 when the gateway did not inject one (a platform account,
     * a missing or malformed header). Never defaults the organization.
     *
     * @param principal the gateway identity
     * @return the person's organization
     */
    public UUID callerOrganization(final GatewayPrincipal principal) {
        if (principal == null || principal.organizationId() == null) {
            throw notFound(NO_CONTEXT);
        }
        return principal.organizationId();
    }

    /**
     * A content of the caller's organization. An unknown content is left to the service, which already answers
     * the same 404.
     *
     * @param principal the gateway identity
     * @param contentId the content
     */
    @Transactional(readOnly = true)
    public void requireContent(final GatewayPrincipal principal, final UUID contentId) {
        requireSame(callerOrganization(principal), contents.findOrganizationIdById(contentId), NO_CONTENT);
    }

    /**
     * An attempt whose content belongs to the caller's organization.
     *
     * @param principal the gateway identity
     * @param attemptId the attempt
     */
    @Transactional(readOnly = true)
    public void requireAttempt(final GatewayPrincipal principal, final UUID attemptId) {
        requireSame(callerOrganization(principal), drafts.findOrganizationIdByDeliveryId(attemptId), NO_ATTEMPT);
    }

    /**
     * A correction whose content belongs to the caller's organization.
     *
     * @param principal    the gateway identity
     * @param correctionId the correction
     */
    @Transactional(readOnly = true)
    public void requireCorrection(final GatewayPrincipal principal, final UUID correctionId) {
        requireSame(callerOrganization(principal), corrections.findOrganizationIdById(correctionId), NO_CORRECTION);
    }

    /**
     * HU115-117 - An evaluation, and so its integrity flags, contacts and resolutions, whose content belongs to the
     * caller's organization. Being ADMIN never crosses organizations.
     *
     * @param principal    the gateway identity
     * @param evaluationId the evaluation
     */
    @Transactional(readOnly = true)
    public void requireEvaluation(final GatewayPrincipal principal, final UUID evaluationId) {
        requireSame(callerOrganization(principal), evaluations.findOrganizationIdById(evaluationId), NO_EVALUATION);
    }

    /**
     * Uses the validated organization context and treats the query parameter only as an optional assertion.
     *
     * @param principal the gateway identity
     * @param raw the optional {@code organization_id} query value
     * @param message the route's generic not-found message for a person without context
     * @return the organization's UUID from the validated context
     */
    public UUID requireOrganization(final GatewayPrincipal principal, final String raw, final String message) {
        if (principal == null || principal.organizationId() == null) {
            if (principal != null && principal.isService()) {
                throw new OrganizationContextException(HttpStatus.FORBIDDEN, OrganizationContextException.REQUIRED,
                        "el servicio debe enviar una organización válida");
            }
            throw notFound(message);
        }
        if (raw == null) {
            return principal.organizationId();
        }
        final UUID asserted;
        try {
            asserted = UUID.fromString(raw.trim());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "organization_id: valor invalido", exception);
        }
        if (!asserted.toString().equalsIgnoreCase(raw.trim())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "organization_id: valor invalido");
        }
        if (!principal.organizationId().equals(asserted)) {
            throw new OrganizationContextException(HttpStatus.FORBIDDEN, OrganizationContextException.MISMATCH,
                    "organization_id no coincide con la organización del contexto");
        }
        return principal.organizationId();
    }

    /**
     * Checks that the asserted organization is present and matches the persisted row when it exists.
     *
     * @param asserted     the required {@code organization_id} sent by the caller
     * @param organization the organization of the persisted row, if the row exists
     * @param message      the not-found message of that resource
     */
    public void requireAsserted(final UUID asserted, final Optional<UUID> organization, final String message) {
        if (asserted == null || organization.isPresent() && !asserted.equals(organization.get())) {
            throw notFound(message);
        }
    }

    /**
     * {@link #requireAsserted} for an attempt named by the engine.
     *
     * @param asserted  the {@code organization_id} sent by the caller, or {@code null}
     * @param attemptId the attempt
     */
    @Transactional(readOnly = true)
    public void requireAssertedAttempt(final UUID asserted, final UUID attemptId) {
        // Issue #189: every engine read answers an attempt of another organization as a missing one,
        // THEORY_ATTEMPT_NOT_FOUND, also /correction, whose "no grade yet" is a different 404.
        if (asserted == null) {
            throw notFound(NO_ATTEMPT);
        }
        requireAsserted(asserted, drafts.findOrganizationIdByDeliveryId(attemptId), NO_ATTEMPT);
    }

    /**
     * {@link #requireAsserted} for the current content of an engine challenge.
     *
     * @param asserted    the {@code organization_id} sent by the caller, or {@code null}
     * @param challengeId the engine challenge
     */
    @Transactional(readOnly = true)
    public void requireAssertedChallenge(final UUID asserted, final UUID challengeId) {
        requireAssertedChallenge(asserted, challengeId, NO_CHALLENGE_CONTENT);
    }

    /**
     * {@link #requireAssertedChallenge(UUID, UUID)} for a route with its own generic not-found response.
     *
     * @param asserted   the required {@code organization_id} sent by the caller
     * @param challengeId the engine challenge
     * @param message    the route's not-found message
     */
    @Transactional(readOnly = true)
    public void requireAssertedChallenge(final UUID asserted, final UUID challengeId, final String message) {
        if (asserted == null) {
            throw notFound(message);
        }
        if (assertsAnotherOrganization(asserted, challengeId)) {
            throw notFound(message);
        }
    }

    /**
     * Whether the caller asserted an organization other than the one of the challenge's current content. A route
     * that answers a missing content without an error (content-exists) answers this case the same way.
     *
     * @param asserted    the {@code organization_id} sent by the caller, or {@code null}
     * @param challengeId the engine challenge
     * @return {@code true} only if an organization was asserted and the content belongs to another one
     */
    @Transactional(readOnly = true)
    public boolean assertsAnotherOrganization(final UUID asserted, final UUID challengeId) {
        // Logically deleted contents count: content-exists counts them, and a deleted content of another
        // organization must not answer differently from a challenge nobody has.
        return asserted != null && contents.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId)
                .map(ContentEntity::getOrganizationId).filter(owner -> !asserted.equals(owner)).isPresent();
    }

    private static void requireSame(final UUID caller, final Optional<UUID> owner, final String message) {
        if (owner.isPresent() && !caller.equals(owner.get())) {
            // Issue #189: an attempt of another organization keeps the code of a missing one, so the body is the same.
            throw NO_ATTEMPT.equals(message)
                    ? new OwnershipDeniedException(TheoryErrorCode.THEORY_ATTEMPT_NOT_FOUND, message)
                    : new OwnershipDeniedException(HttpStatus.NOT_FOUND, message);
        }
    }

    private static ResponseStatusException notFound(final String message) {
        return NO_ATTEMPT.equals(message) ? new AttemptNotFoundException()
                : new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
