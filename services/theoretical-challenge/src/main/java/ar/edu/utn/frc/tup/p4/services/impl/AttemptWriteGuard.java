package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.services.AttemptDeadline;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/** HU113 reutiliza la misma identidad, bloqueo y estado abierto que escribe el borrador (HU47). */
@Service
public class AttemptWriteGuard {
    /** Mensaje común para intentos inexistentes, y para los ajenos cuando se ocultan (D8). */
    public static final String NO_ATTEMPT = AttemptNotFoundException.MESSAGE;
    /** HU47: mensaje del 403 cuando el intento es de otro alumno y no se oculta. */
    public static final String NOT_OWNER = "el intento no pertenece al alumno";
    /** HU65: mensaje para intentos cuyas preguntas todavía no fueron presentadas. */
    public static final String READ_FIRST = "primero hay que leer las preguntas del intento";
    /** Repositorio de intentos que permite bloquear la fila. */
    private final DraftAttemptRepository drafts;
    /** Repositorio que determina si el intento ya fue evaluado. */
    private final EvaluationRepository evaluations;
    /** Contexto JPA para refrescar la fila después de bloquearla. */
    private final EntityManager entityManager;
    /** Reloj UTC usado para comprobar vencimientos. */
    private final Clock clock;

    /**
     * Construye la guarda compartida de operaciones del alumno.
     * @param draftRepository intentos del alumno
     * @param evaluationRepository cierres persistidos
     * @param persistence contexto JPA para releer el intento bloqueado
     * @param appClock reloj UTC del servicio
     */
    public AttemptWriteGuard(final DraftAttemptRepository draftRepository,
                             final EvaluationRepository evaluationRepository,
                             final EntityManager persistence, final Clock appClock) {
        this.drafts = draftRepository;
        this.evaluations = evaluationRepository;
        this.entityManager = persistence;
        this.clock = appClock;
    }

    /**
     * Bloquea y relee el intento; uno ajeno responde 403 con el mensaje de HU47.
     * @param attemptId intento solicitado
     * @param studentId alumno autenticado
     * @return intento del alumno
     */
    public DraftAttemptEntity lockOwn(final UUID attemptId, final String studentId) {
        return lockOwn(attemptId, studentId, HttpStatus.FORBIDDEN);
    }

    /**
     * Oculta al cliente la existencia de un intento ajeno (D8).
     * @param attemptId intento solicitado
     * @param studentId alumno autenticado
     * @return intento del alumno
     */
    public DraftAttemptEntity lockOwnConcealed(final UUID attemptId, final String studentId) {
        return lockOwn(attemptId, studentId, HttpStatus.NOT_FOUND);
    }

    private DraftAttemptEntity lockOwn(final UUID attemptId, final String studentId, final HttpStatus ownerStatus) {
        final DraftAttemptEntity draft = drafts.lockByDeliveryId(attemptId)
                .orElseThrow(AttemptNotFoundException::new);
        entityManager.refresh(draft);
        if (!studentId.equals(draft.getStudentId())) {
            // Issue #189: oculto, el intento ajeno sale con el mismo codigo que uno inexistente.
            throw ownerStatus == HttpStatus.NOT_FOUND
                    ? new OwnershipDeniedException(TheoryErrorCode.THEORY_ATTEMPT_NOT_FOUND, NO_ATTEMPT)
                    : new OwnershipDeniedException(ownerStatus, NOT_OWNER);
        }
        return draft;
    }

    /**
     * Rechaza intentos cerrados y borradores cuyas preguntas todavía no se presentaron.
     * @param draft intento bloqueado
     * @param attemptId intento solicitado
     */
    public void requireOpen(final DraftAttemptEntity draft, final UUID attemptId) {
        if (draft.isClosed() || evaluations.existsByDeliveryId(attemptId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "la entrega ya fue cerrada");
        }
        if (draft.getPresentedVersions() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, READ_FIRST);
        }
    }

    /**
     * Verifica que el plazo admita una escritura en el instante del servidor.
     * @param draft intento bloqueado
     * @param attemptId intento solicitado
     */
    public void requireWritable(final DraftAttemptEntity draft, final UUID attemptId) {
        requireWritable(draft, attemptId, clock.instant());
    }

    /**
     * Comprueba el plazo usando el mismo instante que guardará la operación.
     * @param draft intento bloqueado
     * @param attemptId intento solicitado
     * @param at instante de la escritura
     */
    public void requireWritable(final DraftAttemptEntity draft, final UUID attemptId, final Instant at) {
        AttemptDeadline.requireWritable(new AttemptAccess(draft.getStudentId(), draft.getContentId(), attemptId,
                draft.getClosesAt(), draft.getOnTimeLimit()), at);
    }
}
