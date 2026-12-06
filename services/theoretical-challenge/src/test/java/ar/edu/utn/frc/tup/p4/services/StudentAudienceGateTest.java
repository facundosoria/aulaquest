package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ChallengeAudienceRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AudienceRuleKind;
import ar.edu.utn.frc.tup.p4.models.CohortGroup;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.CohortRoster;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeAudienceRuleRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Etapa 1 de la audiencia: la regla que aplica al abrir un intento nuevo. Sin reglas pasa sin consultar a Cursos; con
 * reglas pasa el alumno suelto o el que esta en un grupo de la audiencia (union); el resto sale 403 y Cursos caido, 503.
 */
@ExtendWith(MockitoExtension.class)
class StudentAudienceGateTest {

    private static final UUID CHALLENGE = UUID.fromString("e1000000-0000-4000-8000-000000000001");
    private static final UUID COHORT = UUID.fromString("e1000000-0000-4000-8000-0000000000c0");
    private static final UUID GROUP_A = UUID.fromString("e1000000-0000-4000-8000-00000000000a");
    private static final UUID GROUP_B = UUID.fromString("e1000000-0000-4000-8000-00000000000b");
    private static final UUID IN_GROUP_A = UUID.fromString("e1000000-0000-4000-8000-000000000011");
    private static final UUID LOOSE = UUID.fromString("e1000000-0000-4000-8000-000000000012");
    private static final UUID OUTSIDER = UUID.fromString("e1000000-0000-4000-8000-000000000013");
    private static final Instant NOW = Instant.parse("2026-11-13T15:00:00Z");

    @Mock private ChallengeAudienceRuleRepository rules;
    @Mock private ContentRepository contents;
    @Mock private G02Port courses;
    @InjectMocks private StudentAudienceGate gate;

    private ContentEntity content;

    @BeforeEach
    void aCohortContent() {
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "docente", NOW);
        content.setCourseCohortId(COHORT);
        // Lenient: los casos sin reglas o solo de alumno no llegan a leer el contenido.
        lenient().when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.of(content));
    }

    @Test
    @DisplayName("Etapa 1: sin reglas el desafio es para todos, y no se consulta a Cursos")
    void withoutRulesAnyStudentIsAdmitted() {
        when(rules.findByChallengeIdAndDeletedAtIsNull(CHALLENGE)).thenReturn(List.of());

        assertTrue(gate.admits(CHALLENGE, OUTSIDER.toString()));
        verifyNoInteractions(courses);
    }

    @Test
    @DisplayName("Etapa 1: una regla de alumno suelto admite a ese alumno y a nadie mas, sin consultar grupos")
    void aStudentRuleAdmitsOnlyThatStudent() {
        when(rules.findByChallengeIdAndDeletedAtIsNull(CHALLENGE)).thenReturn(List.of(
                rule(AudienceRuleKind.STUDENT, LOOSE)));

        assertTrue(gate.admits(CHALLENGE, LOOSE.toString()));
        assertFalse(gate.admits(CHALLENGE, OUTSIDER.toString()));
        verifyNoInteractions(courses);
    }

    @Test
    @DisplayName("Etapa 1: una regla de grupo admite a los alumnos de ese grupo, segun el roster de Cursos")
    void aGroupRuleAdmitsTheMembersOfTheGroup() {
        when(rules.findByChallengeIdAndDeletedAtIsNull(CHALLENGE)).thenReturn(List.of(
                rule(AudienceRuleKind.GROUP, GROUP_A)));
        when(courses.rosterOf(TestOrganizations.PRIMARY, COHORT)).thenReturn(Optional.of(roster()));

        assertTrue(gate.admits(CHALLENGE, IN_GROUP_A.toString()));
        assertFalse(gate.admits(CHALLENGE, LOOSE.toString()), "el alumno suelto no esta en el grupo");
        assertFalse(gate.admits(CHALLENGE, OUTSIDER.toString()));
    }

    @Test
    @DisplayName("Etapa 1: la audiencia es la union: un grupo y un alumno suelto admiten a cada uno, y el resto no")
    void theAudienceIsTheUnion() {
        when(rules.findByChallengeIdAndDeletedAtIsNull(CHALLENGE)).thenReturn(List.of(
                rule(AudienceRuleKind.GROUP, GROUP_A), rule(AudienceRuleKind.STUDENT, LOOSE)));
        when(courses.rosterOf(TestOrganizations.PRIMARY, COHORT)).thenReturn(Optional.of(roster()));

        assertTrue(gate.admits(CHALLENGE, IN_GROUP_A.toString()));
        assertTrue(gate.admits(CHALLENGE, LOOSE.toString()));
        assertFalse(gate.admits(CHALLENGE, OUTSIDER.toString()));
    }

    @Test
    @DisplayName("Etapa 1: un id de alumno que no es UUID no coincide con ninguna regla")
    void aNonUuidStudentIsNotAdmitted() {
        when(rules.findByChallengeIdAndDeletedAtIsNull(CHALLENGE)).thenReturn(List.of(
                rule(AudienceRuleKind.STUDENT, LOOSE)));

        assertFalse(gate.admits(CHALLENGE, "7"));
        assertFalse(gate.admits(CHALLENGE, null));
    }

    @Test
    @DisplayName("Etapa 1: si la cohorte de Cursos no existe, una regla de grupo no admite a nadie")
    void aMissingCohortAdmitsNoGroupMember() {
        when(rules.findByChallengeIdAndDeletedAtIsNull(CHALLENGE)).thenReturn(List.of(
                rule(AudienceRuleKind.GROUP, GROUP_A)));
        when(courses.rosterOf(TestOrganizations.PRIMARY, COHORT)).thenReturn(Optional.empty());

        assertFalse(gate.admits(CHALLENGE, IN_GROUP_A.toString()));
    }

    @Test
    @DisplayName("Etapa 1: si Cursos no responde al consultar el roster, el error sale 503 y no admite")
    void coursesDownPropagatesAsUnavailable() {
        when(rules.findByChallengeIdAndDeletedAtIsNull(CHALLENGE)).thenReturn(List.of(
                rule(AudienceRuleKind.GROUP, GROUP_A)));
        when(courses.rosterOf(eq(TestOrganizations.PRIMARY), any())).thenThrow(
                new CoursesUnavailableException(Duration.ofSeconds(30), new IllegalStateException("caido")));

        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class,
                () -> gate.requireAdmitted(CHALLENGE, IN_GROUP_A.toString()));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
    }

    @Test
    @DisplayName("Etapa 1: el alumno fuera de la audiencia recibe 403 CHALLENGE_NOT_AVAILABLE_FOR_STUDENT")
    void anOutsiderIsRejectedWithItsCode() {
        when(rules.findByChallengeIdAndDeletedAtIsNull(CHALLENGE)).thenReturn(List.of(
                rule(AudienceRuleKind.STUDENT, LOOSE)));

        final TheoryException ex = assertThrows(TheoryException.class,
                () -> gate.requireAdmitted(CHALLENGE, OUTSIDER.toString()));
        assertEquals(TheoryErrorCode.CHALLENGE_NOT_AVAILABLE_FOR_STUDENT, ex.code());
        assertEquals(HttpStatus.FORBIDDEN, ex.code().status());
    }

    @Test
    @DisplayName("Vista previa: el profesor con escritura abre el desafio fuera de la audiencia, igual que el arranque")
    void aWriterProfessorOutsideTheAudienceMayStart() {
        final UUID teacher = UUID.fromString("e1000000-0000-4000-8000-000000000021");
        when(rules.findByChallengeIdAndDeletedAtIsNull(CHALLENGE)).thenReturn(List.of(
                rule(AudienceRuleKind.STUDENT, LOOSE)));
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, teacher)).thenReturn(Optional.of(
                new CohortMembership(COHORT, CohortRole.PROFESSOR, true, true)));

        assertTrue(gate.mayStart(CHALLENGE, teacher.toString()));
        gate.requireAdmitted(CHALLENGE, teacher.toString());
    }

    @Test
    @DisplayName("Vista previa: el profesor de solo lectura no abre el desafio aunque Cursos le marque escritura")
    void aReadOnlyProfessorIsNotExemptEvenWithCanWrite() {
        final UUID teacher = UUID.fromString("e1000000-0000-4000-8000-000000000022");
        when(rules.findByChallengeIdAndDeletedAtIsNull(CHALLENGE)).thenReturn(List.of(
                rule(AudienceRuleKind.STUDENT, LOOSE)));
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, teacher)).thenReturn(Optional.of(
                new CohortMembership(COHORT, CohortRole.PROFESSOR_READ_ONLY, true, true)));

        assertFalse(gate.mayStart(CHALLENGE, teacher.toString()));
        assertThrows(TheoryException.class, () -> gate.requireAdmitted(CHALLENGE, teacher.toString()));
    }

    private static ChallengeAudienceRuleEntity rule(final AudienceRuleKind kind, final UUID ref) {
        return new ChallengeAudienceRuleEntity(CHALLENGE, kind, ref, "docente", NOW);
    }

    private static CohortRoster roster() {
        return new CohortRoster(List.of(new CohortGroup(GROUP_A, "Grupo A"), new CohortGroup(GROUP_B, "Grupo B")),
                Map.of(IN_GROUP_A, Set.of(GROUP_A)));
    }
}
