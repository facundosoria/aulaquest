package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortStreakSettings;
import ar.edu.utn.frc.tup.p4.entities.StreakDayRule;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.exceptions.FieldValidationException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortStreakSettingsRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortStreakSettingsServiceTest {

    private static final String DEFAULT_ZONE = "America/Argentina/Cordoba";
    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID TEACHER_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-29T15:00:00Z");

    @Mock
    private CourseCohortRepository cohortRepository;
    @Mock
    private CourseCohortStreakSettingsRepository settingsRepository;
    @Mock
    private CohortMembershipResolver membershipResolver;
    @Mock
    private CurrentUserProvider currentUserProvider;

    private CohortStreakSettingsService service;

    @BeforeEach
    void setUp() {
        service = new CohortStreakSettingsService(cohortRepository, settingsRepository, membershipResolver,
                currentUserProvider, Clock.fixed(NOW, ZoneOffset.UTC), DEFAULT_ZONE);
    }

    private static CourseCohort cohort(CohortStatus status) {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(COHORT_ID);
        cohort.setStatus(status);
        return cohort;
    }

    private void cohortExists(CohortStatus status) {
        when(cohortRepository.findByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.of(cohort(status)));
    }

    private void caller(boolean canWrite) {
        when(membershipResolver.getMembership(COHORT_ID)).thenReturn(new CohortMembership(COHORT_ID,
                canWrite ? CohortMembershipRole.PROFESSOR : CohortMembershipRole.PROFESSOR_READ_ONLY,
                true, canWrite));
    }

    private static StreakSettings changed() {
        return new StreakSettings("UTC",
                new StreakSettings.DailyGoal(true, 4, new StreakSettings.Bonus(60, 0)),
                new StreakSettings.DailyStreak(true, StreakDayRule.DAILY_GOAL, 2,
                        new StreakSettings.Bonus(0, 15), new StreakSettings.Boost(7, 3, 21)),
                new StreakSettings.ChallengeStreak(false, 6,
                        new StreakSettings.Bonus(8, 9), new StreakSettings.Boost(4, 2, 12)));
    }

    @Test
    void theEngineGetsTheDefaultsOfACohortNeverSaved() {
        cohortExists(CohortStatus.ACTIVE);
        when(settingsRepository.findById(COHORT_ID)).thenReturn(Optional.empty());

        assertThat(service.getForService(COHORT_ID)).isEqualTo(StreakSettings.defaults(DEFAULT_ZONE));
        verifyNoInteractions(membershipResolver);
    }

    @Test
    void theEngineGetsWhatTheTeacherSaved() {
        cohortExists(CohortStatus.ACTIVE);
        CourseCohortStreakSettings saved = new CourseCohortStreakSettings(COHORT_ID);
        saved.apply(changed(), TEACHER_ID, LocalDateTime.now());
        when(settingsRepository.findById(COHORT_ID)).thenReturn(Optional.of(saved));

        assertThat(service.getForService(COHORT_ID)).isEqualTo(changed());
    }

    @Test
    void aCohortThatIsMissingOrOfAnotherOrganizationIsNotFound() {
        when(cohortRepository.findByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getForService(COHORT_ID))
                .isInstanceOfSatisfying(CourseException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(error.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND);
                });
        verifyNoInteractions(settingsRepository);
    }

    @Test
    void aTeacherWhoCanConfigureTheCohortReadsIt() {
        caller(true);
        cohortExists(CohortStatus.DRAFT);
        when(settingsRepository.findById(COHORT_ID)).thenReturn(Optional.empty());

        assertThat(service.get(COHORT_ID)).isEqualTo(StreakSettings.defaults(DEFAULT_ZONE));
    }

    @Test
    void aReadOnlyTeacherReadsThemButDoesNotChangeThem() {
        caller(false);
        cohortExists(CohortStatus.ACTIVE);
        when(settingsRepository.findById(COHORT_ID)).thenReturn(Optional.empty());

        assertThat(service.get(COHORT_ID)).isEqualTo(StreakSettings.defaults(DEFAULT_ZONE));
        assertThatThrownBy(() -> service.update(COHORT_ID, changed()))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(settingsRepository, never()).save(any());
    }

    @Test
    void aStudentOfTheCohortReadsThemButDoesNotChangeThem() {
        when(membershipResolver.getMembership(COHORT_ID)).thenReturn(
                new CohortMembership(COHORT_ID, CohortMembershipRole.STUDENT, true, false));
        cohortExists(CohortStatus.ACTIVE);
        when(settingsRepository.findById(COHORT_ID)).thenReturn(Optional.empty());

        assertThat(service.get(COHORT_ID)).isEqualTo(StreakSettings.defaults(DEFAULT_ZONE));
        assertThatThrownBy(() -> service.update(COHORT_ID, changed()))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(settingsRepository, never()).save(any());
    }

    @Test
    void whoCannotReadTheCohortDoesNotReadThem() {
        when(membershipResolver.getMembership(COHORT_ID)).thenReturn(
                new CohortMembership(COHORT_ID, CohortMembershipRole.STUDENT, false, false));

        assertThatThrownBy(() -> service.get(COHORT_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(settingsRepository);
    }

    @Test
    void theFirstSaveCreatesTheRowWithWhoAndWhen() {
        caller(true);
        cohortExists(CohortStatus.ACTIVE);
        when(currentUserProvider.getUserId()).thenReturn(TEACHER_ID);
        when(settingsRepository.findById(COHORT_ID)).thenReturn(Optional.empty());
        when(settingsRepository.save(any(CourseCohortStreakSettings.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        StreakSettings saved = service.update(COHORT_ID, changed());

        assertThat(saved).isEqualTo(changed());
        ArgumentCaptor<CourseCohortStreakSettings> row = ArgumentCaptor.forClass(CourseCohortStreakSettings.class);
        verify(settingsRepository).save(row.capture());
        assertThat(row.getValue().getCourseCohortId()).isEqualTo(COHORT_ID);
        assertThat(row.getValue().getUpdatedBy()).isEqualTo(TEACHER_ID);
        assertThat(row.getValue().getUpdatedAt()).isEqualTo(LocalDateTime.of(2026, 10, 29, 15, 0));
    }

    @Test
    void theLastSaveWins() {
        caller(true);
        cohortExists(CohortStatus.ACTIVE);
        CourseCohortStreakSettings existing = new CourseCohortStreakSettings(COHORT_ID);
        existing.apply(StreakSettings.defaults(DEFAULT_ZONE), UUID.randomUUID(), LocalDateTime.MIN);
        when(settingsRepository.findById(COHORT_ID)).thenReturn(Optional.of(existing));
        when(settingsRepository.save(existing)).thenReturn(existing);

        assertThat(service.update(COHORT_ID, changed())).isEqualTo(changed());
        assertThat(existing.toSettings()).isEqualTo(changed());
    }

    @Test
    void invalidSettingsAreRejectedFieldByFieldAndNothingIsSaved() {
        caller(true);
        cohortExists(CohortStatus.ACTIVE);
        StreakSettings invalid = new StreakSettings("Mars/Olympus",
                new StreakSettings.DailyGoal(true, 0, new StreakSettings.Bonus(50, 100)),
                changed().dailyStreak(), changed().challengeStreak());

        assertThatThrownBy(() -> service.update(COHORT_ID, invalid))
                .isInstanceOfSatisfying(FieldValidationException.class, error ->
                        assertThat(error.getErrors()).extracting(FieldValidationErrorDto::getField)
                                .containsExactly("timezone", "dailyGoal.targetChallenges"));
        verify(settingsRepository, never()).save(any());
    }

    @Test
    void anArchivedCohortCannotBeChanged() {
        caller(true);
        cohortExists(CohortStatus.ARCHIVED);

        assertThatThrownBy(() -> service.update(COHORT_ID, changed()))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verify(settingsRepository, never()).save(any());
    }
}
