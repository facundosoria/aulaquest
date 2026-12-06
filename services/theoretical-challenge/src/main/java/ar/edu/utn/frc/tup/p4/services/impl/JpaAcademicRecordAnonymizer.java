package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.RetentionSettings;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunResponse;
import ar.edu.utn.frc.tup.p4.entities.AnonymizationRunEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.repositories.AnonymizationRunRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository;
import ar.edu.utn.frc.tup.p4.services.AcademicRecordAnonymizer;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Anonimizacion del registro academico sobre JPA (HU19).
 *
 * <p>Todo el lote corre en una sola transaccion: la validacion de D13, el reemplazo de cada alumno y
 * el registro de la ejecucion. Si algo falla, no queda ningun alumno a medio anonimizar ni una
 * ejecucion registrada que no ocurrio.</p>
 *
 * <p>Dos ejecuciones simultaneas sobre el mismo alumno no se pisan: el {@code UPDATE} de la segunda
 * espera el bloqueo de la fila y, en {@code READ COMMITTED}, vuelve a evaluar su {@code WHERE} contra
 * el valor ya confirmado. Como el id original ya no esta, cambia 0 filas y ese alumno no suma en su
 * resumen.</p>
 *
 * <p>El identificador tambien se reemplaza en las apelaciones (HU122) y en las entregas (D22), con el mismo
 * codigo que sus intentos: las dos apuntan a la evaluacion y, con el id original, la volverian a nombrar.</p>
 *
 * <p>Una apertura de intento del motor en el medio de la ejecucion tampoco termina en un intento roto:
 * el {@code UPDATE} repite la regla de D13 y la verificacion final rechaza el lote si un alumno sigue
 * apareciendo (ver {@code requireNoActivityDuringRun}).</p>
 *
 * <p>Nada de lo que se loguea, se mide o se devuelve nombra a un alumno, ni por su id original ni por
 * su codigo nuevo (D12): solo conteos y el id de la ejecucion.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JpaAcademicRecordAnonymizer implements AcademicRecordAnonymizer {

    /** Codigo del 409 cuando algun alumno no cumple la regla de D13; el front no lo traduce, lo lee el ADMIN. */
    static final String RETENTION_NOT_MET = "anonymization.retention_not_met";

    /**
     * Codigo del 409 cuando un alumno dejo de cumplir D13 durante la ejecucion, por ejemplo porque el motor
     * le abrio un intento entre la validacion y el reemplazo.
     */
    static final String ACTIVITY_DURING_RUN = "anonymization.activity_during_run";

    /** Codigo del 400 cuando el lote supera el tamano maximo. */
    static final String BATCH_TOO_LARGE = "anonymization.batch_too_large";

    /** El campo del pedido que nombran los errores, tal como viaja (AGENTS.md §6.6). */
    static final String STUDENT_IDS_FIELD = "student_ids";

    /** Metrica de ejecuciones, con el tag {@code outcome}. */
    static final String RUNS_METRIC = "teoricos.anonymization.runs";

    /** Metrica de alumnos anonimizados. */
    static final String STUDENTS_METRIC = "teoricos.anonymization.students";

    /** Metrica de intentos anonimizados. */
    static final String ATTEMPTS_METRIC = "teoricos.anonymization.attempts";

    /** Tag de la metrica de ejecuciones. */
    static final String OUTCOME_TAG = "outcome";

    /** Valor del tag para una ejecucion que se completo. */
    static final String OUTCOME_COMPLETED = "completed";

    /** Valor del tag para un lote rechazado por D13. */
    static final String OUTCOME_REJECTED = "rejected";

    /** El tamano de pagina mas chico que se acepta en el historial. */
    private static final int MIN_PAGE_SIZE = 1;

    /** El tamano de pagina mas grande que se acepta en el historial, igual que el listado de contenidos. */
    private static final int MAX_PAGE_SIZE = 100;

    /** Los intentos del alumno: donde vive su identificador y su actividad. */
    private final DraftAttemptRepository drafts;

    /** Las apelaciones del alumno (HU122): tambien guardan su identificador. */
    private final GradeAppealRepository appeals;

    /** D22: las entregas del alumno tambien guardan su identificador. */
    private final EvaluationRepository evaluations;

    /** El registro de ejecuciones (D12). */
    private final AnonymizationRunRepository runs;

    /** Plazo de retencion y tope de lote (D13). */
    private final RetentionSettings settings;

    /** Reloj en microsegundos, el mismo que usa el resto del servicio (CI-76). */
    private final Clock clock;

    /** Para contar ejecuciones, alumnos e intentos, sin ids como tag. */
    private final MeterRegistry registry;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public AnonymizationRunResponse anonymize(final UUID organizationId, final String operatorId,
                                              final List<String> studentIds) {
        final Set<String> requested = new LinkedHashSet<>(studentIds);
        requireBatchSize(requested.size());

        final Instant now = clock.instant();
        final int years = settings.anonymizationYears();
        final Instant cutoff = RetentionRule.cutoff(now, years);

        final RetentionRule.Verdict verdict = RetentionRule.evaluate(requested, lastActivityOf(organizationId, requested),
                new HashSet<>(drafts.withOpenAttempt(organizationId, requested, now, cutoff)), cutoff);
        if (verdict.blocked()) {
            reject(requested.size(), verdict);
        }

        int anonymizedStudents = 0;
        int anonymizedAttempts = 0;
        for (final String student : requested) {
            final String code = newAnonymousCode();
            final int changed = drafts.replaceStudentId(organizationId, student, code, now, cutoff);
            // D22: la entrega guarda al alumno; toma el mismo codigo, solo donde su borrador ya lo recibio.
            evaluations.replaceStudentId(organizationId, student, code);
            // Las apelaciones van sin repetir D13: si el alumno dejo de cumplirla durante la ejecucion, sus intentos
            // no cambiaron y la verificacion final revierte tambien esto.
            final int changedAppeals = appeals.replaceStudentId(organizationId, student, code);
            if (changed > 0 || changedAppeals > 0) {
                anonymizedStudents++;
                anonymizedAttempts += changed;
            }
        }
        requireNoActivityDuringRun(organizationId, requested);

        final AnonymizationRunEntity run = runs.save(new AnonymizationRunEntity(UUID.randomUUID(), organizationId,
                operatorId, now, years,
                new AnonymizationRunEntity.Counts(requested.size(), anonymizedStudents, anonymizedAttempts)));

        registry.counter(RUNS_METRIC, OUTCOME_TAG, OUTCOME_COMPLETED).increment();
        registry.counter(STUDENTS_METRIC).increment(anonymizedStudents);
        registry.counter(ATTEMPTS_METRIC).increment(anonymizedAttempts);
        log.info("[HU19] Anonimizacion ejecutada | runId={} pedidos={} alumnos={} intentos={} retencionAnios={}",
                run.getId(), requested.size(), anonymizedStudents, anonymizedAttempts, years);
        return AnonymizationRunResponse.of(run);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public AnonymizationRunPageResponse history(final UUID organizationId, final int page, final int size) {
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "la pagina no puede ser negativa");
        }
        if (size < MIN_PAGE_SIZE || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "el tamano de pagina tiene que estar entre " + MIN_PAGE_SIZE + " y " + MAX_PAGE_SIZE);
        }
        PageOffsets.requireFits(page, size);
        // El desempate por id hace que el orden no cambie entre dos pedidos con el mismo instante.
        final Sort newestFirst = Sort.by(Sort.Order.desc("executedAt"), Sort.Order.desc("id"));
        final Page<AnonymizationRunResponse> found = runs.findByOrganizationIdAndDeletedAtIsNull(organizationId,
                        PageRequest.of(page, size, newestFirst))
                .map(AnonymizationRunResponse::of);
        return new AnonymizationRunPageResponse(found.getContent(), page, size, found.getTotalElements(),
                found.getTotalPages());
    }

    /**
     * Un codigo nuevo para un alumno (D11).
     *
     * <p>Es un UUID version 4: 122 bits que salen del generador seguro de la JVM y no de ningun dato del
     * alumno. No es un hash ni un cifrado del id original, asi que no hay formula ni clave que permita
     * volver atras: la HU dice que si existiera, seria "solo un disfraz". Tampoco se distingue de un id
     * real, porque los ids de usuario de la plataforma tambien son UUID (sesion de integracion, S07):
     * mirando la columna no se sabe que filas se anonimizaron.</p>
     *
     * @return el codigo, como texto
     */
    private static String newAnonymousCode() {
        return UUID.randomUUID().toString();
    }

    /**
     * La ultima actividad de cada alumno, la mas reciente entre sus guardados y sus cierres (D13).
     *
     * @param organizationId HU112: the ADMIN's organization
     * @param requested los alumnos del lote
     * @return la ultima actividad de cada alumno que tiene alguna
     */
    private Map<String, Instant> lastActivityOf(final UUID organizationId, final Set<String> requested) {
        final Map<String, Instant> latest = new HashMap<>();
        final List<DraftAttemptRepository.StudentActivity> activity = new ArrayList<>(
                drafts.lastDraftActivityOf(organizationId, requested));
        activity.addAll(drafts.lastClosureActivityOf(organizationId, requested));
        for (final DraftAttemptRepository.StudentActivity row : activity) {
            if (row.lastActivity() != null) {
                latest.merge(row.studentId(), row.lastActivity(), (left, right) -> left.isAfter(right) ? left : right);
            }
        }
        return latest;
    }

    /**
     * Rechaza el lote entero cuando un alumno no cumple D13.
     *
     * <p>Es todo o nada a proposito: si se anonimizara a los que si cumplen, el ADMIN tendria que
     * averiguar a cuales, y la unica forma de decirselo seria nombrarlos en la respuesta o en el log
     * (D12). Con el rechazo completo, alcanza con los conteos para saber que corregir el lote.</p>
     *
     * @param requested cuantos alumnos se pidieron
     * @param verdict   cuantos bloquean y por que
     * @throws ResponseStatusException siempre, con 409
     */
    private void reject(final int requested, final RetentionRule.Verdict verdict) {
        registry.counter(RUNS_METRIC, OUTCOME_TAG, OUTCOME_REJECTED).increment();
        log.warn("[HU19] Anonimizacion rechazada | pedidos={} bloqueados={} conIntentoAbierto={} conActividadReciente={}",
                requested, verdict.blockedStudents(), verdict.withOpenAttempt(), verdict.withRecentActivity());
        throw new TheoryException(TheoryErrorCode.THEORY_ANONYMIZATION_RETENTION_NOT_MET,
                STUDENT_IDS_FIELD + ": " + RETENTION_NOT_MET
                        + "; blocked: " + verdict.blockedStudents()
                        + "; open_attempts: " + verdict.withOpenAttempt()
                        + "; recent_activity: " + verdict.withRecentActivity(),
                Map.of("blocked", verdict.blockedStudents(), "openAttempts", verdict.withOpenAttempt(),
                        "recentActivity", verdict.withRecentActivity()));
    }

    /**
     * La verificacion final: ningun alumno del lote puede seguir con su identificador original, ni en sus
     * intentos ni en sus apelaciones (HU122).
     *
     * <p>La validacion de D13 y los reemplazos son sentencias separadas, y el motor abre intentos sin
     * bloquear nada ({@code AttemptService.start}). El {@code UPDATE} ya repite la regla, asi que nunca
     * reescribe un intento que bloquea; pero entonces ese alumno queda con filas sin anonimizar. Si
     * alguno quedo, el lote se rechaza entero y la transaccion se revierte: tambien vuelven atras los
     * alumnos que ya se habian reemplazado, igual que con el 409 de la validacion.</p>
     *
     * <p>Queda una ventana de milisegundos entre esta consulta y el commit. Un intento abierto ahi
     * conserva su identificador (el {@code UPDATE} ya corrio), asi que ni el alumno ni el motor se
     * rompen, pero la historia vieja de ese alumno quedaria anonimizada estando activo. Cerrarla del
     * todo exige un bloqueo compartido con la apertura de HU65; esta documentado como residual en
     * {@code docs/app_doc/hu19-anonimizacion.md}.</p>
     *
     * @param organizationId HU112: the ADMIN's organization
     * @param requested los alumnos del lote, con su identificador original
     * @throws ResponseStatusException 409 si algun alumno todavia aparece en un intento o en una apelacion
     */
    private void requireNoActivityDuringRun(final UUID organizationId, final Set<String> requested) {
        final Set<String> present = new HashSet<>(drafts.stillPresent(organizationId, requested));
        present.addAll(appeals.stillPresent(organizationId, requested));
        present.addAll(evaluations.studentsStillPresent(organizationId, requested));
        final int stillPresent = present.size();
        if (stillPresent > 0) {
            registry.counter(RUNS_METRIC, OUTCOME_TAG, OUTCOME_REJECTED).increment();
            log.warn("[HU19] Anonimizacion rechazada por actividad durante la ejecucion | pedidos={} bloqueados={}",
                    requested.size(), stillPresent);
            throw new TheoryException(TheoryErrorCode.THEORY_ANONYMIZATION_ACTIVITY_DURING_RUN,
                    STUDENT_IDS_FIELD + ": " + ACTIVITY_DURING_RUN + "; blocked: " + stillPresent,
                    Map.of("blocked", stillPresent));
        }
    }

    /**
     * Rechaza un lote mas grande que el tope configurado.
     *
     * @param requested cuantos alumnos distintos se pidieron
     * @throws ResponseStatusException 400 si supera el tope
     */
    private void requireBatchSize(final int requested) {
        if (requested > settings.anonymizationMaxBatch()) {
            throw new TheoryException(TheoryErrorCode.THEORY_ANONYMIZATION_BATCH_TOO_LARGE,
                    STUDENT_IDS_FIELD + ": " + BATCH_TOO_LARGE + "; max: " + settings.anonymizationMaxBatch(),
                    Map.of("max", settings.anonymizationMaxBatch()));
        }
    }
}
