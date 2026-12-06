package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ChallengeAudienceRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AudienceRuleKind;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRoster;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeAudienceRuleRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Etapa 1 de la audiencia: decide si un alumno puede abrir un desafio.
 *
 * <p>Sin reglas activas el desafio es para todos y no se consulta a Cursos. Con reglas, el alumno pasa si esta
 * como alumno suelto o si pertenece a alguno de los grupos de la audiencia (segun el roster de la cohorte del
 * cuestionario vigente). Un id de alumno que no es UUID no coincide con nada. Si Cursos no responde, el error sale
 * 503 y nunca se toma como un "si".</p>
 *
 * <p>La vista previa del profesor (quien puede escribir el cuestionario, con {@link CohortMembership#canWriteContent})
 * abre el desafio aunque no este en la audiencia. Es la misma decision para el arranque del intento, la elegibilidad
 * individual y la elegibilidad en lote: {@link #mayStart(ContentEntity, List, String, Rosters)} es el unico lugar donde
 * se decide.</p>
 *
 * <p>No abre una transaccion propia: consulta a Cursos por HTTP y no debe retener una conexion del pool. El llamador
 * tampoco debe invocarlo dentro de una transaccion.</p>
 */
@Component
@RequiredArgsConstructor
public class StudentAudienceGate {

    /** Mensaje del rechazo al arrancar un intento de un alumno fuera de la audiencia. */
    static final String NOT_AVAILABLE_MESSAGE = "el desafio no esta disponible para este alumno";

    /** Las reglas de cada desafio. */
    private final ChallengeAudienceRuleRepository rules;

    /** El cuestionario vigente, de donde sale la cohorte del desafio. */
    private final ContentRepository contents;

    /** Cursos: el roster y la pertenencia de la cohorte. */
    private final G02Port courses;

    /**
     * Como resolver el roster de una cohorte. En lote se pasa una version con cache, para no pedirlo una vez por
     * desafio.
     */
    @FunctionalInterface
    public interface Rosters {

        /**
         * @param organizationId la organizacion del cuestionario
         * @param cohortId       la cohorte del cuestionario
         * @return el roster, o vacio si Cursos no tiene la cohorte
         */
        Optional<CohortRoster> of(UUID organizationId, UUID cohortId);
    }

    /**
     * Rechaza el arranque de un intento si el alumno esta fuera de la audiencia. Sin reglas, pasa sin consultar a Cursos.
     *
     * @param challengeId el desafio del motor
     * @param studentId   el alumno del intento
     * @throws TheoryException 403 {@code CHALLENGE_NOT_AVAILABLE_FOR_STUDENT} si no puede abrirlo
     */
    public void requireAdmitted(final UUID challengeId, final String studentId) {
        if (!mayStart(challengeId, studentId)) {
            throw new TheoryException(TheoryErrorCode.CHALLENGE_NOT_AVAILABLE_FOR_STUDENT, NOT_AVAILABLE_MESSAGE);
        }
    }

    /**
     * Si el alumno puede abrir el desafio: la audiencia o la vista previa del profesor.
     *
     * @param challengeId el desafio del motor
     * @param studentId   el usuario del intento
     * @return {@code true} si puede abrirlo
     */
    public boolean mayStart(final UUID challengeId, final String studentId) {
        return mayStart(latestContent(challengeId), activeRules(challengeId), studentId, courses::rosterOf);
    }

    /**
     * Si el alumno puede abrir el desafio, con los datos ya leidos por el llamador. Es la unica decision de acceso: la
     * usan el arranque, la elegibilidad individual y la elegibilidad en lote.
     *
     * @param content  el cuestionario vigente del desafio, o {@code null} si no hay
     * @param active   las reglas activas del desafio; vacias significa para todos
     * @param studentId el usuario, como lo identifica la plataforma
     * @param rosters  como leer el roster de la cohorte
     * @return {@code true} si puede abrirlo
     */
    public boolean mayStart(final ContentEntity content, final List<ChallengeAudienceRuleEntity> active,
                            final String studentId, final Rosters rosters) {
        return ruleAdmits(content, active, studentId, rosters) || isPreviewExempt(content, studentId);
    }

    /**
     * Si el alumno puede abrir el desafio por la audiencia, sin la vista previa del profesor.
     *
     * @param challengeId el desafio del motor
     * @param studentId   el alumno, como lo identifica la plataforma
     * @return {@code true} si no hay reglas o el alumno esta en la audiencia
     */
    public boolean admits(final UUID challengeId, final String studentId) {
        return ruleAdmits(latestContent(challengeId), activeRules(challengeId), studentId, courses::rosterOf);
    }

    private boolean ruleAdmits(final ContentEntity content, final List<ChallengeAudienceRuleEntity> active,
                               final String studentId, final Rosters rosters) {
        if (active.isEmpty()) {
            return true;
        }
        final UUID student = asUuid(studentId);
        if (student == null) {
            return false;
        }
        if (active.stream().anyMatch(rule -> rule.getRuleKind() == AudienceRuleKind.STUDENT
                && student.equals(rule.getRefId()))) {
            return true;
        }
        final Set<UUID> groupRefs = new HashSet<>();
        active.stream().filter(rule -> rule.getRuleKind() == AudienceRuleKind.GROUP)
                .forEach(rule -> groupRefs.add(rule.getRefId()));
        if (groupRefs.isEmpty() || content == null || content.getCourseCohortId() == null) {
            return false;
        }
        return rosters.of(content.getOrganizationId(), content.getCourseCohortId())
                .map(roster -> roster.groupIdsOf(student))
                .filter(groups -> groups.stream().anyMatch(groupRefs::contains))
                .isPresent();
    }

    /**
     * Vista previa del profesor: quien puede escribir el cuestionario abre el desafio aunque no este en la audiencia.
     * Con cohorte, la exencion es la pertenencia de Cursos con escritura de contenido; sin cohorte, ser el autor del
     * cuestionario (el mismo criterio que {@code ContentAccessGuard.requireAuthor}). Un alumno nunca tiene escritura.
     * Solo se consulta cuando la audiencia rechaza: un error de Cursos sale 503 y nunca cuenta como "si".
     *
     * @param content   el cuestionario vigente, o {@code null}
     * @param studentId el usuario del intento
     * @return {@code true} si quien abre es quien puede escribir el cuestionario
     */
    private boolean isPreviewExempt(final ContentEntity content, final String studentId) {
        if (content == null || studentId == null) {
            return false;
        }
        if (content.getCourseCohortId() == null) {
            return studentId.equals(content.getAuthorId());
        }
        final UUID user = asUuid(studentId);
        return user != null && courses.membershipOf(content.getOrganizationId(), content.getCourseCohortId(), user)
                .filter(CohortMembership::canWriteContent)
                .isPresent();
    }

    private ContentEntity latestContent(final UUID challengeId) {
        return contents.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId).orElse(null);
    }

    private List<ChallengeAudienceRuleEntity> activeRules(final UUID challengeId) {
        return rules.findByChallengeIdAndDeletedAtIsNull(challengeId);
    }

    private static UUID asUuid(final String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException invalid) {
            // Un id que no es UUID no puede coincidir con ninguna regla ni con el roster de Cursos.
            return null;
        }
    }
}
