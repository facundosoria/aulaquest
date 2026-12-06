package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.IntegrityContactSettings;
import ar.edu.utn.frc.tup.p4.dtos.integrity.contact.IntegrityContactHistoryItem;
import ar.edu.utn.frc.tup.p4.dtos.integrity.contact.IntegrityContactResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityContactEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.events.IntegrityReviewRequestedPayload;
import ar.edu.utn.frc.tup.p4.events.OutboxEventWriter;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityContactRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import ar.edu.utn.frc.tup.p4.services.impl.IntegrityAccessGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * HU117: el profesor contacta al alumno desde una alerta de integridad (HU113).
 *
 * <p>El contacto se guarda en {@code integrity_contact} y, si los avisos estan encendidos, el alumno recibe
 * {@code INTEGRITY_REVIEW_REQUESTED} por la outbox en la misma transaccion. El alumno destino sale del borrador
 * de la entrega de la alerta, nunca del pedido. Una alerta {@code OPEN} pasa a {@code CONTACTED}; una ya
 * {@code CONTACTED} admite otro contacto. Las alertas descartadas o confirmadas no admiten contacto (409).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrityContactService {

    /** El tipo de evento que espera Notificaciones (propuestas/hu117-pedido-t11-notificaciones.md). */
    static final String EVENT_TYPE = "INTEGRITY_REVIEW_REQUESTED";

    /** El agregado del aviso: la alerta contactada. */
    static final String AGGREGATE_TYPE = "INTEGRITY_FLAG";

    /** El 404 de una alerta que no existe en esa evaluacion. */
    private static final String FLAG_NOT_FOUND = "no existe la alerta";

    /** El 404 de una alerta cuyo intento no tiene borrador: no hay alumno al que contactar. */
    private static final String STUDENT_NOT_FOUND = "no existe el intento de la alerta";

    /** El 409 de una alerta que ya se resolvio: descartada o confirmada. */
    private static final String FLAG_RESOLVED = "la alerta ya fue descartada o confirmada";

    /** Las alertas que ya no admiten contacto. */
    private static final Set<IntegrityFlagStatus> RESOLVED = Set.of(
            IntegrityFlagStatus.DISMISSED, IntegrityFlagStatus.CONFIRMED);

    /** Regla de acceso compartida con HU115 y HU116. */
    private final IntegrityAccessGuard guard;

    /** Las alertas, bloqueadas al cambiar su estado. */
    private final IntegrityFlagRepository flags;

    /** El historial de contactos. */
    private final IntegrityContactRepository contacts;

    /** El borrador de la entrega: de ahi sale el alumno. */
    private final DraftAttemptRepository drafts;

    /** El contenido, de ahi sale el desafio del aviso. */
    private final ContentRepository contents;

    /** Donde se escribe el aviso al alumno. */
    private final OutboxEventWriter outbox;

    /** Si los avisos estan encendidos y a que topico van. */
    private final IntegrityContactSettings settings;

    /** El reloj del servidor, para fechar el contacto y el aviso. */
    private final Clock clock;

    /**
     * Registra un contacto del profesor con el alumno y, si corresponde, le escribe el aviso.
     *
     * @param organizationId organization that owns the evaluation
     * @param actorId   el profesor que contacta, tal como lo trae el gateway
     * @param evaluationId la evaluacion de la alerta
     * @param flagId    la alerta
     * @param message   el texto para el alumno, ya validado (1 a 500 caracteres)
     * @return el contacto, el estado de la alerta y si la notificacion se encolo
     * @throws ResponseStatusException 404 si la evaluacion es ajena o no existe, o la alerta o su intento no existen
     *                                 o el intento esta dado de baja;
     *                                 409 si la alerta ya fue descartada o confirmada
     */
    @Transactional
    public IntegrityContactResponse contact(final UUID organizationId, final String actorId,
                                            final UUID evaluationId, final UUID flagId, final String message) {
        final EvaluationEntity evaluation = guard.requireCorrector(organizationId, evaluationId, actorId);
        final IntegrityFlagEntity flag = flags.lockByIdAndEvaluationIdAndOrganizationId(
                        flagId, evaluation.getId(), organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, FLAG_NOT_FOUND));
        if (RESOLVED.contains(flag.getStatus())) {
            throw new TheoryException(TheoryErrorCode.THEORY_INTEGRITY_FLAG_RESOLVED, FLAG_RESOLVED);
        }
        final String studentId = drafts.findByDeliveryIdAndOrganizationIdAndDeletedAtIsNull(
                        flag.getAttemptId(), organizationId)
                .map(DraftAttemptEntity::getStudentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, STUDENT_NOT_FOUND));

        final Instant now = clock.instant();
        final UUID contactId = UUID.randomUUID();
        contacts.save(new IntegrityContactEntity(contactId, flag.getId(), evaluation.getId(), actorId, message, now));
        if (flag.getStatus() == IntegrityFlagStatus.OPEN) {
            flag.setStatus(IntegrityFlagStatus.CONTACTED);
        }
        final boolean notified = notify(studentId, contentOf(evaluation, organizationId), actorId, message,
                flag.getId(), now);
        return new IntegrityContactResponse(contactId, flag.getStatus(), notified);
    }

    /**
     * HU117: el historial de contactos de una alerta, de lo mas viejo a lo mas nuevo. Lo leen el profesor autor de
     * la evaluacion o tiene permiso de auditoria organizacional; el resto recibe 404, igual que para contactar.
     *
     * @param organizationId organization that owns the evaluation
     * @param actorId      el profesor que pide el historial, tal como lo trae el gateway
     * @param organizationAuditor whether the caller has the organization audit permission
     * @param evaluationId la evaluacion de la alerta
     * @param flagId       la alerta
     * @return los contactos guardados de la alerta, en orden cronologico
     * @throws ResponseStatusException 404 si la evaluacion es ajena o no existe, o si la alerta no es de esa evaluacion
     */
    @Transactional(readOnly = true)
    public List<IntegrityContactHistoryItem> history(final UUID organizationId, final String actorId,
                                                     final boolean organizationAuditor,
                                                     final UUID evaluationId, final UUID flagId) {
        final EvaluationEntity evaluation = guard.requireReviewable(organizationId, evaluationId, actorId,
                organizationAuditor);
        final IntegrityFlagEntity flag = flags.findByIdAndEvaluationIdAndOrganizationIdAndDeletedAtIsNull(
                        flagId, evaluation.getId(), organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, FLAG_NOT_FOUND));
        return contacts.findByFlagIdAndOrganizationIdAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(
                        flag.getId(), organizationId).stream()
                .map(contact -> new IntegrityContactHistoryItem(contact.getId(), contact.getActorId(),
                        contact.getMessage(), contact.getCreatedAt()))
                .toList();
    }

    private boolean notify(final String studentId, final Optional<ContentEntity> content, final String actorId,
                           final String message, final UUID flagId, final Instant now) {
        if (!settings.notificationsEnabled()) {
            return false;
        }
        if (content.isEmpty()) {
            log.warn("[HU117] El contenido del intento no existe: no se escribe el aviso | flagId={}", flagId);
            return false;
        }
        final UUID organizationId = content.get().getOrganizationId();
        final Optional<UUID> challengeId = Optional.ofNullable(content.get().getChallengeId());
        final Optional<String> recipient = uuidOf(studentId);
        if (recipient.isEmpty()) {
            log.warn("[HU117] El alumno del intento no es un UUID: no se escribe el aviso | flagId={}", flagId);
            return false;
        }
        final IntegrityReviewRequestedPayload payload = new IntegrityReviewRequestedPayload(recipient.get(), null,
                challengeId.map(UUID::toString).orElse(null), null, actorId, null, message, now);
        outbox.write(new OutboxEventWriter.PendingEvent(organizationId, EVENT_TYPE, AGGREGATE_TYPE, flagId.toString(), recipient.get(),
                payload, now), settings.notificationsTopic());
        return true;
    }

    private Optional<ContentEntity> contentOf(final EvaluationEntity evaluation, final UUID organizationId) {
        return contents.findByIdAndOrganizationIdAndDeletedAtIsNull(evaluation.getContentId(), organizationId);
    }

    private static Optional<String> uuidOf(final String value) {
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value).toString());
        } catch (IllegalArgumentException ex) {
            log.debug("[HU117] Alumno no UUID", ex);
            return Optional.empty();
        }
    }
}
