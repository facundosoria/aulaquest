package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.services.NameConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CohortDisplayNameRulesTest {

    private CourseCohortRepository repository;

    private CourseBase english;

    private CourseBase french;

    @BeforeEach
    void setUp() {
        repository = mock(CourseCohortRepository.class);
        english = TestOrganization.courseBase(mock(Institution.class), "INGLES");
        french = TestOrganization.courseBase(mock(Institution.class), "FRANCES");
    }

    @Test
    void rejectsTheSameNameWrittenWithOtherCaseAccentsOrSeparators() {
        givenExistingCohorts(cohort(english, UUID.randomUUID(), "INGLES-2024"));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> CohortDisplayNameRules.assertAvailable(repository, cohort(english, null, " Inglés 2024 ")));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(NameConflictException.Code.COURSE_COHORT_NAME_TAKEN,
                ((NameConflictException) exception).getConflictCode());
    }

    @Test
    void rejectsANameUsedByAnArchivedCohort() {
        CourseCohort archived = cohort(english, UUID.randomUUID(), "INGLES-2024");
        archived.setStatus(CohortStatus.ARCHIVED);
        givenExistingCohorts(archived);

        assertThrows(ResponseStatusException.class,
                () -> CohortDisplayNameRules.assertAvailable(repository, cohort(english, null, "INGLES-2024")));
    }

    @Test
    void rejectsANameUsedByACohortOfAnotherCourseBase() {
        givenExistingCohorts(cohort(french, UUID.randomUUID(), "IDIOMAS-2024"));

        assertThrows(ResponseStatusException.class,
                () -> CohortDisplayNameRules.assertAvailable(repository, cohort(english, null, "idiomas_2024")));
    }

    @Test
    void acceptsANameNotUsedByAnyCohort() {
        givenExistingCohorts(cohort(english, UUID.randomUUID(), "INGLES-2024"));

        assertDoesNotThrow(() -> CohortDisplayNameRules.assertAvailable(repository, cohort(english, null, "INGLES-2025")));
    }

    @Test
    void acceptsKeepingItsOwnDisplayNameOnUpdate() {
        CourseCohort cohort = cohort(english, UUID.randomUUID(), "INGLES-2024");
        givenExistingCohorts(cohort);

        assertDoesNotThrow(() -> CohortDisplayNameRules.assertAvailable(repository, cohort));
    }

    @Test
    void ignoresACohortWithoutDisplayName() {
        assertDoesNotThrow(() -> CohortDisplayNameRules.assertAvailable(repository, cohort(english, null, null)));

        verifyNoInteractions(repository);
    }

    private void givenExistingCohorts(CourseCohort... cohorts) {
        when(repository.findAllByActiveTrue()).thenReturn(List.of(cohorts));
    }

    private CourseCohort cohort(CourseBase courseBase, UUID id, String displayName) {
        CourseCohort cohort = new CourseCohort(courseBase, LocalDate.now(), LocalDate.now().plusMonths(4));
        cohort.setId(id);
        Map<String, Object> settings = new HashMap<>();
        if (displayName != null) {
            settings.put(CohortSettingsValidator.DISPLAY_NAME_KEY, displayName);
        }
        cohort.setSettings(settings);
        return cohort;
    }
}
