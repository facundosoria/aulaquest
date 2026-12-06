package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditActorNameLookup;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Verifies best-effort historic course and person name resolution. */
@Tag("unit")
@DisplayName("Course audit name resolver")
@ExtendWith(MockitoExtension.class)
class CourseAuditNameResolverTest {

    /** Organization used for directory isolation. */
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();
    /** Course whose historic label is requested. */
    private static final UUID COURSE_ID = UUID.randomUUID();
    /** Event author identifier. */
    private static final String ACTOR_ID = "actor";
    /** Course professor identifier. */
    private static final String PROFESSOR_ID = "professor";
    /** Batched directory dependency. */
    @Mock
    private AuditActorNameLookup actorNameLookup;
    /** Course name dependency, including its disabled implementation. */
    @Mock
    private ExportNameResolver exportNameResolver;
    /** Resolver under test with every dependency mocked. */
    @InjectMocks
    private CourseAuditNameResolver resolver;

    /** Both distinct people are requested in one batch. */
    @Test
    @DisplayName("Resolves the course and both people with one distinct batch")
    void resolve_distinctPeople_resolvesAllNames() {
        // GIVEN
        when(actorNameLookup.namesOf(List.of(ACTOR_ID, PROFESSOR_ID), ORGANIZATION_ID))
                .thenReturn(Map.of(ACTOR_ID, "An Author", PROFESSOR_ID, "A Professor"));
        when(exportNameResolver.courseName(COURSE_ID.toString(), ORGANIZATION_ID))
                .thenReturn(Optional.of("Java"));
        // WHEN
        CourseAuditNames names = resolver.resolve(ORGANIZATION_ID, COURSE_ID, ACTOR_ID, PROFESSOR_ID);
        // THEN
        assertThat(names.getCourseName()).isEqualTo("Java");
        assertThat(names.getActorName()).isEqualTo("An Author");
        assertThat(names.getProfessorName()).isEqualTo("A Professor");
        verify(actorNameLookup).namesOf(List.of(ACTOR_ID, PROFESSOR_ID), ORGANIZATION_ID);
        verify(exportNameResolver).courseName(COURSE_ID.toString(), ORGANIZATION_ID);
        verifyNoMoreInteractions(actorNameLookup, exportNameResolver);
    }

    /** The same person must not be requested twice. */
    @Test
    @DisplayName("Identical actor and professor identifiers produce one directory id")
    void resolve_samePerson_resolvesBothFromOneId() {
        // GIVEN
        when(actorNameLookup.namesOf(List.of(ACTOR_ID), ORGANIZATION_ID))
                .thenReturn(Map.of(ACTOR_ID, "One Person"));
        // WHEN
        CourseAuditNames names = resolver.resolve(ORGANIZATION_ID, null, ACTOR_ID, ACTOR_ID);
        // THEN
        assertThat(names.getActorName()).isEqualTo("One Person");
        assertThat(names.getProfessorName()).isEqualTo("One Person");
        assertThat(names.getCourseName()).isNull();
        verify(actorNameLookup).namesOf(List.of(ACTOR_ID), ORGANIZATION_ID);
        verifyNoMoreInteractions(actorNameLookup);
        verifyNoInteractions(exportNameResolver);
    }

    /** Null, empty and whitespace-only people are never looked up. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n"})
    @DisplayName("Absent person identifiers skip the directory")
    void resolve_blankPeople_skipsDirectory(String personId) {
        // GIVEN
        when(exportNameResolver.courseName(COURSE_ID.toString(), ORGANIZATION_ID))
                .thenReturn(Optional.of("Java"));
        // WHEN
        CourseAuditNames names = resolver.resolve(ORGANIZATION_ID, COURSE_ID, personId, personId);
        // THEN
        assertThat(names.getActorName()).isNull();
        assertThat(names.getProfessorName()).isNull();
        assertThat(names.getCourseName()).isEqualTo("Java");
        verifyNoInteractions(actorNameLookup);
    }

    /** Filtering must preserve a nonblank professor without an actor. */
    @Test
    @DisplayName("An absent actor does not prevent resolving the professor")
    void resolve_missingActor_resolvesProfessorOnly() {
        // GIVEN
        when(actorNameLookup.namesOf(List.of(PROFESSOR_ID), ORGANIZATION_ID))
                .thenReturn(Map.of(PROFESSOR_ID, "A Professor"));
        // WHEN
        CourseAuditNames names = resolver.resolve(ORGANIZATION_ID, null, null, PROFESSOR_ID);
        // THEN
        assertThat(names.getActorName()).isNull();
        assertThat(names.getProfessorName()).isEqualTo("A Professor");
        verify(actorNameLookup).namesOf(List.of(PROFESSOR_ID), ORGANIZATION_ID);
    }

    /** Disabled and unavailable ports expose empty results. */
    @Test
    @DisplayName("Disabled or unavailable lookups leave every name null")
    void resolve_disabledLookups_returnsNullNames() {
        // GIVEN
        when(actorNameLookup.namesOf(List.of(ACTOR_ID, PROFESSOR_ID), ORGANIZATION_ID)).thenReturn(Map.of());
        when(exportNameResolver.courseName(COURSE_ID.toString(), ORGANIZATION_ID)).thenReturn(Optional.empty());
        // WHEN
        CourseAuditNames names = assertDoesNotThrow(
                () -> resolver.resolve(ORGANIZATION_ID, COURSE_ID, ACTOR_ID, PROFESSOR_ID));
        // THEN
        assertThat(names.getActorName()).isNull();
        assertThat(names.getProfessorName()).isNull();
        assertThat(names.getCourseName()).isNull();
    }

    /** A directory exception does not suppress a known course. */
    @Test
    @DisplayName("Directory failures leave people null while retaining the course")
    void resolve_directoryThrows_preservesCourseName() {
        // GIVEN
        when(actorNameLookup.namesOf(List.of(ACTOR_ID, PROFESSOR_ID), ORGANIZATION_ID))
                .thenThrow(new IllegalStateException("Directory unavailable"));
        when(exportNameResolver.courseName(COURSE_ID.toString(), ORGANIZATION_ID))
                .thenReturn(Optional.of("Java"));
        // WHEN
        CourseAuditNames names = assertDoesNotThrow(
                () -> resolver.resolve(ORGANIZATION_ID, COURSE_ID, ACTOR_ID, PROFESSOR_ID));
        // THEN
        assertThat(names.getActorName()).isNull();
        assertThat(names.getProfessorName()).isNull();
        assertThat(names.getCourseName()).isEqualTo("Java");
    }

    /** Course exceptions do not discard known people. */
    @Test
    @DisplayName("Course failures leave only the course name null")
    void resolve_courseThrows_preservesPersonNames() {
        // GIVEN
        when(actorNameLookup.namesOf(List.of(ACTOR_ID, PROFESSOR_ID), ORGANIZATION_ID))
                .thenReturn(Map.of(ACTOR_ID, "An Author", PROFESSOR_ID, "A Professor"));
        when(exportNameResolver.courseName(COURSE_ID.toString(), ORGANIZATION_ID))
                .thenThrow(new IllegalStateException("Course unavailable"));
        // WHEN
        CourseAuditNames names = assertDoesNotThrow(
                () -> resolver.resolve(ORGANIZATION_ID, COURSE_ID, ACTOR_ID, PROFESSOR_ID));
        // THEN
        assertThat(names.getActorName()).isEqualTo("An Author");
        assertThat(names.getProfessorName()).isEqualTo("A Professor");
        assertThat(names.getCourseName()).isNull();
    }

    /** HTTP timeout exceptions must not escape either lookup. */
    @Test
    @DisplayName("Timeouts in both lookups return null names without throwing")
    void resolve_bothLookupsTimeOut_returnsNullNames() {
        // GIVEN
        when(actorNameLookup.namesOf(List.of(ACTOR_ID, PROFESSOR_ID), ORGANIZATION_ID))
                .thenThrow(new ResourceAccessException("Directory read timed out"));
        when(exportNameResolver.courseName(COURSE_ID.toString(), ORGANIZATION_ID))
                .thenThrow(new ResourceAccessException("Course read timed out"));
        // WHEN
        CourseAuditNames names = assertDoesNotThrow(
                () -> resolver.resolve(ORGANIZATION_ID, COURSE_ID, ACTOR_ID, PROFESSOR_ID));
        // THEN
        assertThat(names.getActorName()).isNull();
        assertThat(names.getProfessorName()).isNull();
        assertThat(names.getCourseName()).isNull();
    }

    /** Blank labels are unknown, not historic names. */
    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t\n"})
    @DisplayName("Blank directory and course labels become null")
    void resolve_blankResults_returnsNullNames(String label) {
        // GIVEN
        when(actorNameLookup.namesOf(List.of(ACTOR_ID, PROFESSOR_ID), ORGANIZATION_ID))
                .thenReturn(Map.of(ACTOR_ID, label, PROFESSOR_ID, label));
        when(exportNameResolver.courseName(COURSE_ID.toString(), ORGANIZATION_ID))
                .thenReturn(Optional.of(label));
        // WHEN
        CourseAuditNames names = resolver.resolve(ORGANIZATION_ID, COURSE_ID, ACTOR_ID, PROFESSOR_ID);
        // THEN
        assertThat(names.getActorName()).isNull();
        assertThat(names.getProfessorName()).isNull();
        assertThat(names.getCourseName()).isNull();
    }

    /** Even invalid adapter null results cannot break the consumer. */
    @Test
    @DisplayName("Unexpected null adapter responses degrade safely")
    void resolve_nullAdapterResults_returnsNullNames() {
        // GIVEN
        when(actorNameLookup.namesOf(List.of(ACTOR_ID), ORGANIZATION_ID)).thenReturn(null);
        when(exportNameResolver.courseName(COURSE_ID.toString(), ORGANIZATION_ID)).thenReturn(null);
        // WHEN
        CourseAuditNames names = assertDoesNotThrow(
                () -> resolver.resolve(ORGANIZATION_ID, COURSE_ID, ACTOR_ID, " "));
        // THEN
        assertThat(names.getActorName()).isNull();
        assertThat(names.getProfessorName()).isNull();
        assertThat(names.getCourseName()).isNull();
    }

    /** Fully absent inputs are safe without any remote call. */
    @Test
    @DisplayName("All null inputs return an empty snapshot without lookups")
    void resolve_nullInputs_skipsLookups() {
        // GIVEN
        // WHEN
        CourseAuditNames names = assertDoesNotThrow(() -> resolver.resolve(null, null, null, null));
        // THEN
        assertThat(names.getActorName()).isNull();
        assertThat(names.getProfessorName()).isNull();
        assertThat(names.getCourseName()).isNull();
        verifyNoInteractions(actorNameLookup, exportNameResolver);
    }

    /** Missing organization skips both lookups so no cross-tenant read happens. */
    @Test
    @DisplayName("Missing organization skips both external lookups")
    void resolve_nullOrganization_skipsLookups() {
        // GIVEN
        // WHEN
        CourseAuditNames names = resolver.resolve(null, COURSE_ID, ACTOR_ID, PROFESSOR_ID);
        // THEN
        assertThat(names.getActorName()).isNull();
        assertThat(names.getProfessorName()).isNull();
        assertThat(names.getCourseName()).isNull();
        verifyNoInteractions(actorNameLookup, exportNameResolver);
    }

    /** External NUL characters are stripped so audit persistence stays valid. */
    @Test
    @DisplayName("NUL characters are stripped from resolved course and person names")
    void resolve_nulCharacters_stripsBeforeReturning() {
        // GIVEN
        when(actorNameLookup.namesOf(List.of(ACTOR_ID, PROFESSOR_ID), ORGANIZATION_ID))
                .thenReturn(Map.of(ACTOR_ID, "Ana\u0000", PROFESSOR_ID, "\u0000"));
        when(exportNameResolver.courseName(COURSE_ID.toString(), ORGANIZATION_ID))
                .thenReturn(Optional.of("Prog\u0000 IV"));
        // WHEN
        CourseAuditNames names = resolver.resolve(ORGANIZATION_ID, COURSE_ID, ACTOR_ID, PROFESSOR_ID);
        // THEN
        assertThat(names.getActorName()).isEqualTo("Ana");
        assertThat(names.getProfessorName()).isNull();
        assertThat(names.getCourseName()).isEqualTo("Prog IV");
    }
}
