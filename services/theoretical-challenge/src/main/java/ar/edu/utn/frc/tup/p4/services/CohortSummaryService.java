package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CohortSummarySettings;
import ar.edu.utn.frc.tup.p4.dtos.courses.CohortSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.courses.CohortSummaryResponse.PendingAnswers;
import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import ar.edu.utn.frc.tup.p4.models.CohortSummaryStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.PendingSummary;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Issue #169 (T04 del Backoffice) - El resumen de Teoricos de una cohorte, para el Resumen de cohorte del front.
 *
 * <p>Publica lo que solo sabe Teoricos: las respuestas abiertas que esperan nota y las apelaciones sin resolver. Las
 * notas no van aca: Backoffice las sigue leyendo de Engine. Todo se acota a la organizacion de quien llama y se cuenta
 * en PostgreSQL, sin traer filas al servicio.</p>
 *
 * <p>No es una foto: una cohorte archivada responde con las mismas reglas, y {@code total} y {@code due_soon} bajan a
 * medida que las respuestas vencen.</p>
 *
 * <p>Sin {@code @Transactional} a proposito: la validacion contra Cursos es una llamada HTTP de hasta 1,8 s, y dentro
 * de una transaccion retendria una conexion del pool mientras espera. Cada consulta corre en la transaccion de
 * solo lectura de su repositorio; juntarlas no daria una foto comun, porque en READ COMMITTED cada sentencia ve su
 * propio snapshot.</p>
 */
@Service
@RequiredArgsConstructor
public class CohortSummaryService {

    /** Quien puede leer el resumen, segun Cursos. */
    private final CourseBankGuard access;

    /** Si la cohorte tiene algo de Teoricos. */
    private final ContentRepository contents;

    /** Las respuestas que esperan nota. */
    private final ManualCorrectionRepository corrections;

    /** Las apelaciones sin resolver. */
    private final GradeAppealRepository appeals;

    /** La ventana de {@code due_soon}. */
    private final CohortSummarySettings settings;

    /** El reloj del servicio. */
    private final Clock clock;

    /**
     * Arma el resumen de la cohorte.
     *
     * @param organizationId HU112: la organizacion de quien llama
     * @param cohortId       la cohorte de Cursos
     * @param userId         quien llama, como lo identifica el gateway
     * @return el resumen; {@code NO_DATA} con los conteos en null si la cohorte no tiene nada de Teoricos
     */
    public CohortSummaryResponse summarize(final UUID organizationId, final UUID cohortId, final String userId) {
        access.requireCohortSummaryReader(organizationId, cohortId, userId);
        final Instant now = clock.instant();
        if (!contents.hasTheoryInCohort(organizationId, cohortId)) {
            return new CohortSummaryResponse(CohortSummaryStatus.NO_DATA, now, cohortId, PendingAnswers.NO_DATA, null);
        }
        final PendingSummary pending = corrections.summarizePendingInCourse(organizationId, cohortId, now,
                now.plus(settings.dueSoonWindow()));
        final long openAppeals = appeals.countPendingInCourse(organizationId, cohortId, AppealStatus.PENDING);
        return new CohortSummaryResponse(CohortSummaryStatus.OK, now, cohortId, pendingAnswers(pending), openAppeals);
    }

    /**
     * Los casos de {@code due_soon} acordados: sin pendientes es 0; con pendientes y ninguna con plazo es null, porque
     * no hay vencimiento que mirar; si alguna tiene plazo, el conteo, que puede ser 0.
     *
     * @param pending los conteos de la base
     * @return lo que se publica en {@code pending_answers}
     */
    private static PendingAnswers pendingAnswers(final PendingSummary pending) {
        final Long dueSoon = pending.total() > 0 && pending.withDeadline() == 0 ? null : pending.dueSoon();
        return new PendingAnswers(pending.total(), dueSoon, pending.oldestSubmittedAt());
    }
}
