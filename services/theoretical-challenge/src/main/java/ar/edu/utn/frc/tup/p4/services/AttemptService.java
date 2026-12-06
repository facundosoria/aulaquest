package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptProvisioningStatusResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptStartedResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.ContentExistsResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.StartAttemptRequest;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/**
 * HU65 y HU68: lo que el motor hace con un intento teorico, espejo del G05.
 *
 * <p>El motor abre el intento cuando el alumno arranca, no cuando entrega. Desde ahi
 * el intento es la autorizacion del alumno (reemplaza al vale firmado): el
 * {@code studentId} queda solo en {@code draft_attempt} para compararlo con el
 * {@code X-User-Id} del gateway, y nunca viaja en un evento (CI-75).</p>
 */
@Service
@RequiredArgsConstructor
public class AttemptService {

    /** Cuantas veces se vuelve a leer el contenido vigente si una edicion lo reemplaza durante la apertura. */
    private static final int LOCK_TRIES = 4;

    /** Los intentos abiertos, en la misma tabla que el borrador de HU47. */
    private final DraftAttemptRepository drafts;

    /** El contenido vigente de cada desafio (HU64). */
    private final ContentRepository contents;

    /** Un intento ya cerrado tampoco se puede volver a abrir. */
    private final EvaluationRepository evaluations;

    /** HU38: sortea las preguntas calculadas del intento al abrirlo. */
    private final CalculatedDrawService calculatedDraws;

    /** Bolsa de preguntas: sortea que preguntas recibe el intento al abrirlo. */
    private final QuestionDrawService questionDraws;

    /** Reloj reemplazable en tests. */
    private final Clock clock;

    /** Serializa aperturas con el archivado del desafio. */
    private final ChallengeLifecycleService lifecycle;

    /** Etapa 1 de la audiencia: si el alumno puede abrir un intento nuevo del desafio. */
    private final StudentAudienceGate audience;

    /** Relee el estado confirmado despues de esperar el bloqueo de reprovision (INT-01). */
    private final EntityManager entityManager;

    /**
     * Etapa 1 de la audiencia: un intento nuevo solo lo abre un alumno de la audiencia del desafio. La reapertura del
     * mismo intento no se rechaza por audiencia, y editar la audiencia no cambia los intentos abiertos.
     *
     * <p>Se llama antes de {@link #start}, fuera de su transaccion, porque consulta el roster a Cursos por HTTP y no
     * debe retener una conexion del pool ni los bloqueos de la apertura. Si Cursos no responde, sale 503 y la apertura
     * no sigue (nunca se toma como un "si").</p>
     *
     * <p>La vista previa del profesor (quien escribe el cuestionario) queda exenta: lo resuelve
     * {@link StudentAudienceGate#requireAdmitted}.</p>
     *
     * @param request el intento, el desafio y el alumno
     */
    public void requireAudienceForNewAttempt(final StartAttemptRequest request) {
        if (drafts.findByDeliveryId(request.attemptId()).isPresent()
                || evaluations.findByDeliveryId(request.attemptId()).isPresent()) {
            return;
        }
        audience.requireAdmitted(request.theoreticalChallengeId(), request.studentId());
    }

    /**
     * HU65 CA1 y HU17: abre el intento sobre el contenido vigente del desafio.
     *
     * <p>RF-REC-04 y RF-REC-06: el desafio de recuperacion de vida es reintentable
     * sin limite. A proposito no se impone un tope de intentos previos por alumno y desafio
     * (el limite de RF-DES-07 no aplica a recuperacion de vidas). Cada intento tiene su propio
     * {@code attemptId} (deliveryId), su borrador y su evaluacion independiente (HU17 CA1/CA2).</p>
     *
     * <p>Quien lo llama verifica antes la audiencia con {@link #requireAudienceForNewAttempt}.</p>
     *
     * @param request el intento, el desafio y el alumno
     * @return el acuse, y si se creo o era un reintento
     */
    @Transactional
    public Opening start(final StartAttemptRequest request) {
        lifecycle.requireActiveForOpening(request.theoreticalChallengeId());
        if (evaluations.findByDeliveryId(request.attemptId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "el intento ya se cerro");
        }
        final Instant now = clock.instant();
        final Optional<DraftAttemptEntity> existing = drafts.lockByDeliveryId(request.attemptId());
        if (existing.isPresent()) {
            entityManager.refresh(existing.get());
            if (existing.get().isClosed() || evaluations.findByDeliveryId(request.attemptId()).isPresent()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "el intento ya se cerro");
            }
            // El motor reintenta la apertura si se le corto la respuesta o fallo su verificacion:
            // el mismo intento del mismo alumno y desafio se confirma. HU102: el plazo, la accion al
            // vencer y las horas de correccion pueden llegar distintos (un intento abierto con
            // closes_at en null antes del flag del motor vuelve con el plazo) y vale lo ultimo.
            if (!sameAttempt(existing.get(), request)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "el intento ya estaba abierto con otros datos");
            }
            // El plazo no se revalida: un reintento tardio del mismo intento se confirma igual, como
            // antes de HU102, y la regla del plazo la aplican las operaciones del alumno.
            existing.get().reprovision(toMicros(request.closesAt()), request.onTimeLimit(),
                    request.correctionDeadlineHours());
            drafts.saveAndFlush(existing.get());
            return new Opening(AttemptStartedResponse.started(request.attemptId(), request.theoreticalChallengeId()),
                    false);
        }
        // La audiencia (etapa 1) ya se verifico antes de abrir esta transaccion: ver requireAudienceForNewAttempt.
        final ContentEntity content = lockedLatestContent(request.theoreticalChallengeId());
        requireFutureDeadline(request, now);
        try {
            drafts.saveAndFlush(DraftAttemptEntity.builder()
                    .deliveryId(request.attemptId())
                    .contentId(content.getId())
                    .studentId(request.studentId())
                    .closesAt(toMicros(request.closesAt()))
                    .correctionDeadlineHours(request.correctionDeadlineHours())
                    .onTimeLimit(request.onTimeLimit())
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        } catch (DataIntegrityViolationException ex) {
            // Dos aperturas simultaneas del mismo intento: la perdedora no puede releer en esta
            // transaccion. El motor la confirma con provisioning-status.
            throw new ResponseStatusException(HttpStatus.CONFLICT, "el intento ya estaba abierto", ex);
        }
        // Bolsa de preguntas y HU38: las preguntas del intento y toda calculada entre ellas quedan
        // sorteadas antes de que el alumno las vea o el intento venza sin leerse (HU66), en la misma
        // transaccion: no hay intento sin su sorteo.
        try {
            calculatedDraws.drawAll(request.attemptId(), questionDraws.drawFor(request.attemptId(), content));
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage(), ex);
        }
        return new Opening(AttemptStartedResponse.started(request.attemptId(), request.theoreticalChallengeId()), true);
    }

    /**
     * El contenido vigente del desafio, con un bloqueo compartido que dura lo que la apertura.
     *
     * <p>La edicion del cuestionario toma el bloqueo exclusivo del mismo contenido, asi que una apertura
     * y una edicion simultaneas se ordenan: si abre primero, el intento sigue con el contenido que abrio;
     * si edita primero, el contenido leido ya no es el vigente (dado de baja, o vivo para los intentos que
     * ya tenia) y se vuelve a leer el nuevo. Sin este bloqueo el borrador podia nacer sobre el contenido
     * que la edicion estaba reemplazando. Cada vuelta perdida es una edicion ya confirmada, asi que el 409
     * solo llega si varias ediciones seguidas le ganan a la misma apertura.</p>
     *
     * @param challengeId el desafio del motor
     * @return el contenido vigente, bloqueado en modo compartido
     */
    private ContentEntity lockedLatestContent(final UUID challengeId) {
        for (int tries = 0; tries < LOCK_TRIES; tries++) {
            final UUID latest = latestContentIdOf(challengeId);
            final Optional<ContentEntity> locked = contents.lockForGrading(latest);
            // Con intentos, la edicion deja vivo el contenido anterior: despues de esperarla, el vigente es otro.
            if (locked.isPresent() && latest.equals(latestContentIdOf(challengeId))) {
                return locked.get();
            }
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "el cuestionario se esta editando, reintenta");
    }

    /**
     * El id del contenido vigente mas nuevo del desafio; el bloqueo confirma que sigue vigente.
     *
     * @param challengeId el desafio del motor
     * @return el id del contenido vigente mas nuevo
     */
    private UUID latestContentIdOf(final UUID challengeId) {
        return contents.findFirstByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(challengeId)
                .map(ContentEntity::getId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        OrganizationGuard.NO_CHALLENGE_CONTENT));
    }

    /**
     * Confirmacion de la apertura para el motor, espejo del {@code provisioning-status} del G05.
     *
     * @param attemptId el intento
     * @return el intento abierto, con su desafio, alumno y plazo
     */
    @Transactional(readOnly = true)
    public AttemptProvisioningStatusResponse provisioningStatus(final UUID attemptId) {
        final DraftAttemptEntity draft = drafts.findByDeliveryId(attemptId)
                .orElseThrow(AttemptNotFoundException::new);
        return new AttemptProvisioningStatusResponse(attemptId, challengeOf(draft).orElse(null),
                draft.getStudentId(), draft.getClosesAt(), evaluations.findByDeliveryId(attemptId).isPresent());
    }

    // HU102: el reintento es el mismo intento si es del mismo alumno y desafio; lo demas se actualiza.
    private boolean sameAttempt(final DraftAttemptEntity draft, final StartAttemptRequest request) {
        return draft.getStudentId().equals(request.studentId())
                && challengeOf(draft).filter(request.theoreticalChallengeId()::equals).isPresent();
    }

    /**
     * Un plazo que ya paso no abre ni actualiza el intento: el alumno no tendria tiempo.
     *
     * @param request la apertura del motor
     * @param now     el instante de la apertura
     * @throws ResponseStatusException 400 si el plazo ya llego
     */
    private static void requireFutureDeadline(final StartAttemptRequest request, final Instant now) {
        if (request.closesAt() != null && !request.closesAt().isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "el plazo del intento ya paso");
        }
    }

    private Optional<UUID> challengeOf(final DraftAttemptEntity draft) {
        return contents.findById(draft.getContentId()).map(ContentEntity::getChallengeId);
    }

    /**
     * La base guarda microsegundos: se trunca aca para no redondear hacia arriba.
     *
     * @param instant el plazo que mando el motor, o {@code null}
     * @return el plazo como queda guardado
     */
    private static Instant toMicros(final Instant instant) {
        return instant == null ? null : instant.truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * El resultado de la apertura.
     *
     * @param attempt el acuse
     * @param created {@code false} si era un reintento del mismo intento
     */
    public record Opening(AttemptStartedResponse attempt, boolean created) {
    }

    /**
     * HU68 CA1: lectura de respaldo del motor.
     *
     * @param challengeId el desafio
     * @return si ya tiene contenido
     */
    @Transactional(readOnly = true)
    public ContentExistsResponse contentExists(final UUID challengeId) {
        return new ContentExistsResponse(challengeId, contents.existsByChallengeId(challengeId));
    }
}
