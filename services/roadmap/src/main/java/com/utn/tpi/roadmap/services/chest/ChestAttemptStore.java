package com.utn.tpi.roadmap.services.chest;

import com.utn.tpi.roadmap.clients.accounting.ChestRewardReceipt;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.StudentChestStatus;
import com.utn.tpi.roadmap.entities.ChestAttemptEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.ChestAttemptState;
import com.utn.tpi.roadmap.models.ChestRewardStatus;
import com.utn.tpi.roadmap.repositories.ChestAttemptRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Transacciones cortas del intento. Vive aparte de {@link ChestGameService} para que
 * la llamada a Accounting nunca ocurra con la fila bloqueada.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class ChestAttemptStore {

    /** Clave del error de intento inexistente. */
    private static final String NOT_FOUND = "chest.attempt-not-found";

    /** Intentos del cofre. */
    private final ChestAttemptRepository attempts;

    /** Matrículas por cohorte, para serializar la apertura por alumno hasta el commit. */
    private final StudentCourseRepository studentCourses;

    /** Servicio de configuración y disponibilidad del cofre. */
    private final ChestConfigService configService;

    /** Reloj de la plataforma. */
    private final Clock clock;

    /**
     * Crea un intento nuevo serializando por alumno y cohorte en la base
     * ({@code SELECT … FOR UPDATE} sobre la inscripción) para que el bloqueo
     * dure hasta el commit y dos pedidos simultáneos no abran dos intentos.
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @return el intento en vista previa
     */
    @Transactional
    public ChestAttemptEntity create(UUID courseCohortId, UUID studentId) {
        studentCourses.findWithLockByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .filter(StudentCourseEntity::isActive)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseCohortId));
        if (!configService.isEnabled(courseCohortId)) {
            throw new ApiException(HttpStatus.CONFLICT, "chest.disabled");
        }
        StudentChestStatus availability = configService.checkStatus(courseCohortId, studentId);
        if (!availability.available()) {
            throw new ApiException(HttpStatus.CONFLICT, "chest.cooldown-active");
        }

        ChestAttemptEntity attempt = new ChestAttemptEntity();
        attempt.setCourseCohortId(courseCohortId);
        attempt.setStudentId(studentId);
        attempt.setState(ChestAttemptState.READY);
        attempt.setRewardStatus(ChestRewardStatus.NONE);
        return attempts.save(attempt);
    }

    /**
     * Reparte las cartas una sola vez: repetir el pedido no vuelve a barajar.
     * @param owner cohorte, alumno e intento
     * @param dealt reparto a guardar si todavía no empezó
     * @return el intento repartido
     * @throws ApiException 404 si el intento no es del alumno
     */
    @Transactional
    public ChestAttemptEntity deal(ChestAttemptKey owner, List<String> dealt) {
        ChestAttemptEntity attempt = locked(owner);
        if (attempt.getState() == ChestAttemptState.READY) {
            attempt.deal(dealt);
        }
        return attempt;
    }

    /**
     * Registra una elección. Con el intento terminado devuelve el resultado guardado,
     * para que un reintento del navegador nunca resuelva dos veces. Mientras la partida
     * sigue abierta, cada elección vuelve a exigir lo que se pidió al abrirla: entre la
     * apertura y la elección el profesor puede apagar el cofre o el alumno darse de baja.
     * @param owner cohorte, alumno e intento
     * @param index posición elegida
     * @param rewardAmount monedas a fijar si esta elección gana
     * @return el intento actualizado
     * @throws ApiException 404 si no es del alumno, 400 si la posición no existe,
     *                      409 si todavía no se repartió o el cofre se apagó,
     *                      403 si el alumno ya no está matriculado
     */
    @Transactional
    public ChestAttemptEntity pick(ChestAttemptKey owner, int index, BigDecimal rewardAmount) {
        ChestAttemptEntity attempt = locked(owner);
        if (index < 0 || index >= ChestDeck.SIZE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "chest.card-out-of-range", ChestDeck.SIZE - 1);
        }
        switch (attempt.getState()) {
            case READY -> throw new ApiException(HttpStatus.CONFLICT, "chest.not-started");
            case DEALT -> {
                requireStillPlayable(attempt);
                attempt.setFirstIndex((short) index);
                attempt.setState(ChestAttemptState.FIRST);
            }
            case FIRST -> {
                requireStillPlayable(attempt);
                if (index != attempt.getFirstIndex()) {
                    resolve(attempt, index, rewardAmount);
                }
            }
            default -> { }
        }
        return attempt;
    }

    private void requireStillPlayable(ChestAttemptEntity attempt) {
        boolean enrolled = studentCourses
                .findByCourseCohortIdAndStudentId(attempt.getCourseCohortId(), attempt.getStudentId())
                .filter(StudentCourseEntity::isActive)
                .isPresent();
        if (!enrolled) {
            throw new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", attempt.getCourseCohortId());
        }
        if (!configService.isEnabled(attempt.getCourseCohortId())) {
            throw new ApiException(HttpStatus.CONFLICT, "chest.disabled");
        }
    }

    private void resolve(ChestAttemptEntity attempt, int index, BigDecimal rewardAmount) {
        attempt.setSecondIndex((short) index);
        attempt.setResolvedAt(Instant.now(clock));
        if (attempt.symbolAt(attempt.getFirstIndex()).equals(attempt.symbolAt(index))) {
            attempt.setState(ChestAttemptState.WON);
            attempt.setRewardStatus(ChestRewardStatus.PENDING);
            attempt.setRewardAmount(rewardAmount);
        } else {
            attempt.setState(ChestAttemptState.LOST);
        }
    }

    /**
     * Registra la confirmación de Accounting. Solo actúa sobre un premio pendiente:
     * el pedido y el job pueden terminar a la vez con el mismo comprobante.
     * @param attemptId intento
     * @param receipt comprobante
     * @return el intento actualizado
     */
    @Transactional
    public ChestAttemptEntity confirm(UUID attemptId, ChestRewardReceipt receipt) {
        ChestAttemptEntity attempt = forSettlement(attemptId);
        if (attempt.getRewardStatus() == ChestRewardStatus.PENDING) {
            attempt.setRewardStatus(ChestRewardStatus.CONFIRMED);
            attempt.setLedgerEntryId(receipt.ledgerEntryId());
            attempt.setBalanceAfter(receipt.balanceAfter());
        }
        return attempt;
    }

    /**
     * Registra un rechazo definitivo de Accounting.
     * @param attemptId intento
     * @return el intento actualizado
     */
    @Transactional
    public ChestAttemptEntity fail(UUID attemptId) {
        ChestAttemptEntity attempt = forSettlement(attemptId);
        if (attempt.getRewardStatus() == ChestRewardStatus.PENDING) {
            attempt.setRewardStatus(ChestRewardStatus.FAILED);
        }
        return attempt;
    }

    /**
     * Lee un intento sin bloquearlo.
     * @param owner cohorte, alumno e intento
     * @return el intento
     * @throws ApiException 404 si el intento no es del alumno
     */
    @Transactional(readOnly = true)
    public ChestAttemptEntity read(ChestAttemptKey owner) {
        return attempts.findByIdAndCourseCohortIdAndStudentId(owner.attemptId(), owner.courseCohortId(),
                        owner.studentId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, NOT_FOUND, owner.attemptId()));
    }

    /**
     * Premios pendientes de la organización actual con antigüedad suficiente.
     * @param resolvedBefore solo intentos terminados antes de este momento
     * @param limit tope de la corrida
     * @return los intentos, los más viejos primero
     */
    @Transactional(readOnly = true)
    public List<ChestAttemptEntity> pending(Instant resolvedBefore, int limit) {
        return attempts.findByRewardStatusAndResolvedAtBeforeOrderByResolvedAtAsc(ChestRewardStatus.PENDING,
                resolvedBefore, PageRequest.of(0, limit));
    }

    private ChestAttemptEntity locked(ChestAttemptKey owner) {
        return attempts.findForUpdate(owner.attemptId(), owner.courseCohortId(), owner.studentId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, NOT_FOUND, owner.attemptId()));
    }

    private ChestAttemptEntity forSettlement(UUID attemptId) {
        return attempts.findForSettlement(attemptId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, NOT_FOUND, attemptId));
    }
}
