package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.clients.ActiveCalibration;
import ar.edu.utn.frc.tup.p4.clients.ActiveCalibrationClient;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCohortConfigurationServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CourseBaseRepository courseBaseRepository;

    @Mock
    private CohortMembershipResolver membershipResolver;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private CalibrationDueNotifier calibrationDue;

    @Mock
    private ActiveCalibrationClient activeCalibrationClient;

    @Mock
    private TransactionTemplate transactionTemplate;

    @Mock
    private CohortAiToggledNotifier aiToggledNotifier;

    private CourseCohortConfigurationService service;

    @BeforeEach
    void setUp() {
        lenient().when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(null);
        });
        service = new CourseCohortConfigurationService(
                courseCohortRepository, enrollmentRepository, membershipResolver, currentUserProvider,
                calibrationDue, new CourseCohortAiService(activeCalibrationClient, transactionTemplate));
        service.setCourseBaseRepository(courseBaseRepository);
        service.setAiToggledNotifier(aiToggledNotifier);
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private CourseCohort cohortWith(CohortStatus status, Map<String, Object> settings) {
        CourseCohort cohort = new CourseCohort();
        cohort.setCourseBase(TestOrganization.courseBase(new Institution("UTN", true), "Course"));
        cohort.setId(COHORT_ID);
        cohort.setStatus(status);
        cohort.setActive(true);
        cohort.setStartDate(LocalDate.of(2026, 4, 1));
        cohort.setEndDate(LocalDate.of(2026, 7, 31));
        cohort.setSettings(settings);
        return cohort;
    }

    private void allowWrite(CourseCohort cohort) {
        when(membershipResolver.getMembership(COHORT_ID))
                .thenReturn(new CohortMembership(COHORT_ID, CohortMembershipRole.PROFESSOR, true, true));
        lenient().when(courseCohortRepository.findByIdAndActiveTrueForUpdate(COHORT_ID))
                .thenReturn(Optional.of(cohort));
        lenient().when(courseCohortRepository.findByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.of(cohort));
    }

    private void allowSave() {
        when(currentUserProvider.getUserId()).thenReturn(USER_ID);
        when(courseCohortRepository.save(any(CourseCohort.class))).thenAnswer(i -> i.getArgument(0));
    }

    private UpdateCourseCohortRequestDto settingsRequest(String key, Object value) {
        Map<String, Object> settings = new HashMap<>();
        settings.put(key, value);
        return new UpdateCourseCohortRequestDto().settings(settings);
    }

    private void assertRejected(HttpStatus status, UpdateCourseCohortRequestDto request) {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.update(COHORT_ID, request));
        assertEquals(status, exception.getStatusCode());
        verify(courseCohortRepository, never()).save(any());
    }

    @Test
    void storesTrimmedSettingsKeepingTheOtherKeys() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>(Map.of("maxStudents", 40)));
        allowWrite(cohort);
        allowSave();

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().settings(Map.of(
                "displayName", "  Comisión 1  ",
                "description", "Martes y jueves",
                "color", "#3A86FF")));

        assertEquals("Comisión 1", updated.getSettings().get(CohortSettingsValidator.DISPLAY_NAME_KEY));
        assertEquals("Martes y jueves", updated.getSettings().get(CohortSettingsValidator.DESCRIPTION_KEY));
        assertEquals("#3A86FF", updated.getSettings().get(CohortSettingsValidator.COLOR_KEY));
        assertEquals(40, updated.getSettings().get("maxStudents"));
        assertEquals(USER_ID, updated.getLastUpdatedUser());
    }

    @Test
    void storesTheModalityAndTheEnrollmentRules() {
        allowWrite(cohortWith(CohortStatus.ACTIVE, new HashMap<>()));
        allowSave();
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                COHORT_ID, CohortEnrollmentRules.PLACE_HOLDING_STATUSES)).thenReturn(10L);

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().settings(Map.of(
                "modality", "HYBRID",
                "enrollmentStartDate", "2026-03-01",
                "enrollmentDeadline", "2026-04-15",
                "maxStudents", 40)));

        assertEquals(Map.of("modality", "HYBRID", "enrollmentStartDate", "2026-03-01",
                "enrollmentDeadline", "2026-04-15", "maxStudents", 40), updated.getSettings());
    }

    @Test
    void storesAnUnknownKeyAsReceived() {
        allowWrite(cohortWith(CohortStatus.DRAFT, null));
        allowSave();

        CourseCohort updated = service.update(COHORT_ID, settingsRequest("bibliography", "Apunte de cátedra"));

        assertEquals(Map.of("bibliography", "Apunte de cátedra"), updated.getSettings());
        verify(calibrationDue, never()).notifyChange(any(), anyBoolean());
    }

    @Test
    void storesTheScheduleAndTheClassroom() {
        allowWrite(cohortWith(CohortStatus.ACTIVE, new HashMap<>()));
        allowSave();

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().settings(Map.of(
                "startTime", "18:30",
                "endTime", "22:30",
                "classroom", " Aula 304 ")));

        assertEquals(Map.of("startTime", "18:30", "endTime", "22:30", "classroom", "Aula 304"),
                updated.getSettings());
    }

    @Test
    void removesAKeySentAsNullOrBlank() {
        allowWrite(cohortWith(CohortStatus.DRAFT, new HashMap<>(Map.of("color", "#000000", "maxStudents", 40))));
        allowSave();
        Map<String, Object> settings = new HashMap<>();
        settings.put("color", "   ");
        settings.put("maxStudents", null);

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().settings(settings));

        assertFalse(updated.getSettings().containsKey(CohortSettingsValidator.COLOR_KEY));
        assertFalse(updated.getSettings().containsKey(CohortEnrollmentRules.MAX_STUDENTS_KEY));
    }

    @Test
    void validatesAPartialDateChangeAgainstTheStoredDate() {
        allowWrite(cohortWith(CohortStatus.ACTIVE, new HashMap<>()));
        allowSave();

        CourseCohort updated = service.update(COHORT_ID,
                new UpdateCourseCohortRequestDto().startDate(LocalDate.of(2026, 5, 1)));

        assertEquals(LocalDate.of(2026, 5, 1), updated.getStartDate());
        assertEquals(LocalDate.of(2026, 7, 31), updated.getEndDate());
        verify(calibrationDue).notifyChange(updated, false);
    }

    @Test
    void announcesTheCalibrationChangeWhenADueCohortTurnsAiOff() {
        CourseCohort cohort = cohortWith(CohortStatus.DRAFT, new HashMap<>());
        cohort.setAiEnabled(true);
        allowWrite(cohort);
        allowSave();
        when(calibrationDue.requiresAlert(cohort)).thenReturn(true);

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(false));

        assertFalse(updated.isAiEnabled());
        verify(calibrationDue).notifyChange(updated, true);
    }

    @Test
    void rejectsAStartDateAfterTheStoredEndDate() {
        allowWrite(cohortWith(CohortStatus.DRAFT, new HashMap<>()));

        assertRejected(HttpStatus.BAD_REQUEST,
                new UpdateCourseCohortRequestDto().startDate(LocalDate.of(2026, 9, 1)));
    }

    @Test
    void rejectsInvalidValuesOfTheKnownKeys() {
        allowWrite(cohortWith(CohortStatus.DRAFT, new HashMap<>()));

        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("displayName", "x".repeat(101)));
        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("description", 42));
        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("color", "azul"));
        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("modality", "ONLINE"));
        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("enrollmentStartDate", "2026-02-31"));
        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("maxStudents", 351));
        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("maxStudents", "40"));
        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("startTime", "25:00"));
        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("endTime", "6pm"));
        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("classroom", "x".repeat(201)));
        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("shortDescription", "x".repeat(151)));
        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("longDescription", "x".repeat(1501)));
    }

    @Test
    void acceptsDescriptionsUpToTheCourseBaseLimits() {
        assertEquals("x".repeat(150), CohortSettingsValidator.normalize("shortDescription", "x".repeat(150)));
        assertEquals("x".repeat(1500), CohortSettingsValidator.normalize("longDescription", "x".repeat(1500)));
    }

    @Test
    void rejectsSettingsThatAreNotAnObject() {
        allowWrite(cohortWith(CohortStatus.DRAFT, new HashMap<>()));

        assertRejected(HttpStatus.BAD_REQUEST, new UpdateCourseCohortRequestDto().settings("color"));
    }

    @Test
    void rejectsAnEnrollmentEndBeforeItsStart() {
        allowWrite(cohortWith(CohortStatus.DRAFT, new HashMap<>()));

        assertRejected(HttpStatus.BAD_REQUEST, new UpdateCourseCohortRequestDto().settings(Map.of(
                "enrollmentStartDate", "2026-04-10",
                "enrollmentDeadline", "2026-04-01")));
    }

    @Test
    void rejectsAnEnrollmentEndAfterTheCohortEnd() {
        allowWrite(cohortWith(CohortStatus.DRAFT, new HashMap<>()));

        assertRejected(HttpStatus.BAD_REQUEST, settingsRequest("enrollmentDeadline", "2026-08-01"));
    }

    @Test
    void rejectsAMaximumBelowTheStudentsAlreadyEnrolled() {
        allowWrite(cohortWith(CohortStatus.ACTIVE, new HashMap<>()));
        when(enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                COHORT_ID, CohortEnrollmentRules.PLACE_HOLDING_STATUSES)).thenReturn(30L);

        assertRejected(HttpStatus.CONFLICT, settingsRequest("maxStudents", 20));
    }

    @Test
    void rejectsAnArchivedCohort() {
        allowWrite(cohortWith(CohortStatus.ARCHIVED, new HashMap<>()));

        CourseException exception = assertThrows(CourseException.class,
                () -> service.update(COHORT_ID, settingsRequest("displayName", "x")));
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_COHORT_ARCHIVED, exception.getCode());
    }

    @Test
    void rejectsANullOrEmptyRequest() {
        allowWrite(cohortWith(CohortStatus.DRAFT, new HashMap<>()));

        assertRejected(HttpStatus.BAD_REQUEST, null);
        assertRejected(HttpStatus.BAD_REQUEST, new UpdateCourseCohortRequestDto());
        assertRejected(HttpStatus.BAD_REQUEST, new UpdateCourseCohortRequestDto().settings(Map.of()));
    }

    @Test
    void rejectsAMemberWithoutWriteAccessBeforeLoadingTheCohort() {
        when(membershipResolver.getMembership(COHORT_ID)).thenReturn(
                new CohortMembership(COHORT_ID, CohortMembershipRole.PROFESSOR_READ_ONLY, true, false));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.update(COHORT_ID, settingsRequest("displayName", "x")));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verifyNoInteractions(courseCohortRepository);
    }

    @Test
    void propagatesTheOpaqueForbiddenForANonexistentCohort() {
        when(membershipResolver.getMembership(COHORT_ID)).thenThrow(new ResponseStatusException(
                HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.update(COHORT_ID, settingsRequest("displayName", "x")));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verifyNoInteractions(courseCohortRepository);
    }

    @Test
    void answersForbiddenWhenTheCohortIsDeactivatedAfterTheMembershipCheck() {
        when(membershipResolver.getMembership(COHORT_ID))
                .thenReturn(new CohortMembership(COHORT_ID, CohortMembershipRole.GESTOR, true, true));
        when(courseCohortRepository.findByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.update(COHORT_ID, settingsRequest("displayName", "x")));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void enablingAuthoringOnlySavesThePreferenceWithoutTouchingAi() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(false);
        allowWrite(cohort);
        allowSave();

        CourseCohort updated = service.update(COHORT_ID,
                new UpdateCourseCohortRequestDto().authoringEnabled(true));

        assertTrue(updated.isAuthoringEnabled());
        assertFalse(updated.isAiEnabled());
        assertEquals(USER_ID, updated.getLastUpdatedUser());
        verifyNoInteractions(activeCalibrationClient);
        verify(calibrationDue, never()).notifyChange(any(), anyBoolean());
    }

    @Test
    void disablingAuthoringOnlySavesFalse() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAuthoringEnabled(true);
        allowWrite(cohort);
        allowSave();

        CourseCohort updated = service.update(COHORT_ID,
                new UpdateCourseCohortRequestDto().authoringEnabled(false));

        assertFalse(updated.isAuthoringEnabled());
        verifyNoInteractions(activeCalibrationClient);
    }

    @Test
    void aNullAuthoringKeepsTheStoredPreferenceDuringAnotherChange() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAuthoringEnabled(true);
        allowWrite(cohort);
        allowSave();

        CourseCohort updated = service.update(COHORT_ID,
                new UpdateCourseCohortRequestDto().startDate(LocalDate.of(2026, 5, 1)));

        assertTrue(updated.isAuthoringEnabled());
    }

    @Test
    void aCombinedRequestKeepsAuthoringAndThePendingAiSemantics() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(false);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        allowWrite(cohort);
        allowSave();
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID)).thenReturn(Optional.empty());

        CourseCohort updated = service.update(COHORT_ID,
                new UpdateCourseCohortRequestDto().aiEnabled(true).authoringEnabled(true));

        assertTrue(updated.isAuthoringEnabled());
        assertFalse(updated.isAiEnabled());
        assertNotNull(updated.getAiRequestedAt());
        verify(activeCalibrationClient).findActive(COHORT_ID, TestOrganization.ID);
    }

    @Test
    void turningAiOffKeepsTheAuthoringPreference() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(true);
        cohort.setAuthoringEnabled(true);
        allowWrite(cohort);
        allowSave();

        CourseCohort updated = service.update(COHORT_ID,
                new UpdateCourseCohortRequestDto().aiEnabled(false));

        assertTrue(updated.isAuthoringEnabled());
        assertFalse(updated.isAiEnabled());
        verifyNoInteractions(activeCalibrationClient);
        verify(aiToggledNotifier).notifyIfChanged(any(), eq(true));
    }

    @Test
    void enablingAiWithAnActiveCalibrationTurnsItOnWithoutWaitingForTheEvent() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(false);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        cohort.setCalibrationActivationId(UUID.randomUUID());
        allowWrite(cohort);
        allowSave();
        Instant activatedAt = Instant.parse("2026-10-20T18:01:48Z");
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID)).thenReturn(
                Optional.of(new ActiveCalibration(COHORT_ID, UUID.randomUUID(), activatedAt)));

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(true));

        assertTrue(updated.isAiEnabled());
        assertEquals(CalibrationStatus.APPROVED, updated.getCalibrationStatus());
        assertEquals(activatedAt, updated.getCalibrationEventAt());
        assertNull(updated.getCalibrationActivationId());
        assertNotNull(updated.getCalibrationCheckedAt());
        assertNull(updated.getAiRequestedAt());
        verify(aiToggledNotifier).notifyIfChanged(any(), eq(false));
    }

    @Test
    void enablingAiOnAnActiveCohortWithoutCalibrationRecordsTheRequestForLater() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(false);
        cohort.setCalibrationStatus(CalibrationStatus.REJECTED);
        allowWrite(cohort);
        allowSave();
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID)).thenReturn(Optional.empty());

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(true));

        assertFalse(updated.isAiEnabled());
        assertEquals(CalibrationStatus.PENDING, updated.getCalibrationStatus());
        assertNotNull(updated.getAiRequestedAt());
        assertEquals(USER_ID, updated.getAiRequestedBy());
    }

    @Test
    void aNewRequestMovesAnApprovedCalibrationBackToPending() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(false);
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);
        allowWrite(cohort);
        allowSave();
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID)).thenReturn(Optional.empty());

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(true));

        assertFalse(updated.isAiEnabled());
        assertEquals(CalibrationStatus.PENDING, updated.getCalibrationStatus());
        assertNotNull(updated.getAiRequestedAt());
    }

    @Test
    void enablingAiOnADraftCohortWithoutCalibrationRecordsTheRequestAndReturns() {
        CourseCohort cohort = cohortWith(CohortStatus.DRAFT, new HashMap<>());
        cohort.setAiEnabled(false);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        allowWrite(cohort);
        allowSave();
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID)).thenReturn(Optional.empty());

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(true));

        assertFalse(updated.isAiEnabled());
        assertEquals(CalibrationStatus.PENDING, updated.getCalibrationStatus());
        assertNotNull(updated.getAiRequestedAt());
        assertEquals(USER_ID, updated.getAiRequestedBy());
    }

    @Test
    void turningAiOffCancelsAPendingRequestWithoutCallingLlm() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(false);
        cohort.setAiRequestedAt(Instant.now());
        allowWrite(cohort);
        allowSave();

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(false));

        assertNull(updated.getAiRequestedAt());
        assertFalse(updated.isAiEnabled());
        verifyNoInteractions(activeCalibrationClient);
    }

    @Test
    void aPendingRequestIsNotRegisteredAgain() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(false);
        Instant requestedAt = Instant.parse("2026-10-20T18:00:00Z");
        UUID firstTeacher = UUID.randomUUID();
        cohort.setAiRequestedAt(requestedAt);
        cohort.setAiRequestedBy(firstTeacher);
        allowWrite(cohort);
        allowSave();
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID)).thenReturn(Optional.empty());

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(true));

        assertEquals(requestedAt, updated.getAiRequestedAt());
        assertEquals(firstTeacher, updated.getAiRequestedBy());
        assertFalse(updated.isAiEnabled());
    }

    @Test
    void anUnavailableLlmKeepsAPendingRequestAndStillSavesTheOtherChanges() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(false);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        Instant requestedAt = Instant.parse("2026-10-20T18:00:00Z");
        UUID firstTeacher = UUID.randomUUID();
        cohort.setAiRequestedAt(requestedAt);
        cohort.setAiRequestedBy(firstTeacher);
        allowWrite(cohort);
        allowSave();
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID))
                .thenThrow(CalibrationStatusException.unverifiable(new RuntimeException("down")));
        Map<String, Object> settings = new HashMap<>();
        settings.put("description", "Nueva descripcion");

        CourseCohort updated = service.update(COHORT_ID,
                new UpdateCourseCohortRequestDto().aiEnabled(true).settings(settings));

        assertFalse(updated.isAiEnabled());
        assertEquals(CalibrationStatus.PENDING, updated.getCalibrationStatus());
        assertEquals(requestedAt, updated.getAiRequestedAt());
        assertEquals(firstTeacher, updated.getAiRequestedBy());
        assertEquals("Nueva descripcion", updated.getSettings().get("description"));
    }

    @Test
    void aPendingRequestTurnsAiOnWhenTheCalibrationIsAlreadyActive() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(false);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        cohort.setAiRequestedAt(Instant.parse("2026-10-20T18:00:00Z"));
        allowWrite(cohort);
        allowSave();
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID)).thenReturn(Optional.of(
                new ActiveCalibration(COHORT_ID, UUID.randomUUID(), Instant.parse("2026-10-20T19:00:00Z"))));

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(true));

        assertTrue(updated.isAiEnabled());
        assertEquals(CalibrationStatus.APPROVED, updated.getCalibrationStatus());
        assertNull(updated.getAiRequestedAt());
    }

    @Test
    void aNewerActivationDuringTheCheckStillTurnsAiOn() {
        CourseCohort snapshot = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        snapshot.setAiEnabled(false);
        snapshot.setCalibrationStatus(CalibrationStatus.PENDING);
        CourseCohort locked = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        locked.setAiEnabled(false);
        locked.setCalibrationStatus(CalibrationStatus.APPROVED);
        locked.setCalibrationEventAt(Instant.now().plusSeconds(60));
        allowWrite(snapshot);
        when(courseCohortRepository.findByIdAndActiveTrueForUpdate(COHORT_ID)).thenReturn(Optional.of(locked));
        allowSave();
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID)).thenReturn(Optional.empty());

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(true));

        assertTrue(updated.isAiEnabled());
        assertEquals(CalibrationStatus.APPROVED, updated.getCalibrationStatus());
        assertNull(updated.getAiRequestedAt());
    }

    @Test
    void aStaleVerifiedCalibrationOverAnApprovedCohortTurnsAiOn() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(false);
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);
        Instant projectedAt = Instant.parse("2026-10-20T19:00:00Z");
        cohort.setCalibrationEventAt(projectedAt);
        allowWrite(cohort);
        allowSave();
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID)).thenReturn(Optional.of(
                new ActiveCalibration(COHORT_ID, UUID.randomUUID(), projectedAt.minusSeconds(3600))));

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(true));

        assertTrue(updated.isAiEnabled());
        assertEquals(projectedAt, updated.getCalibrationEventAt());
    }

    @Test
    void recordingARequestOnADraftCohortAnnouncesTheCalibrationAlert() {
        CourseCohort cohort = cohortWith(CohortStatus.DRAFT, new HashMap<>());
        cohort.setAiEnabled(false);
        allowWrite(cohort);
        allowSave();
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID)).thenReturn(Optional.empty());

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(true));

        assertNotNull(updated.getAiRequestedAt());
        verify(calibrationDue).notifyChange(updated, false);
    }

    @Test
    void cancellingARequestOnADraftCohortAnnouncesTheChange() {
        CourseCohort cohort = cohortWith(CohortStatus.DRAFT, new HashMap<>());
        cohort.setAiEnabled(false);
        cohort.setAiRequestedAt(Instant.now());
        allowWrite(cohort);
        allowSave();
        when(calibrationDue.requiresAlert(cohort)).thenReturn(true);

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(false));

        assertNull(updated.getAiRequestedAt());
        verify(calibrationDue).notifyChange(updated, true);
    }

    @Test
    void anUnavailableLlmLeavesAiOffAndDoesNotSave() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(false);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        allowWrite(cohort);
        when(activeCalibrationClient.findActive(COHORT_ID, TestOrganization.ID))
                .thenThrow(CalibrationStatusException.unverifiable(new RuntimeException("down")));

        CalibrationStatusException exception = assertThrows(CalibrationStatusException.class,
                () -> service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(true)));

        assertEquals(CalibrationStatusException.CALIBRATION_UNVERIFIABLE, exception.getCode());
        assertFalse(cohort.isAiEnabled());
        verify(courseCohortRepository, never()).save(any());
    }

    @Test
    void disablingAiIsImmediateAndDoesNotCallLlm() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        cohort.setAiEnabled(true);
        cohort.setCalibrationStatus(CalibrationStatus.REJECTED);
        allowWrite(cohort);
        allowSave();

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto().aiEnabled(false));

        assertFalse(updated.isAiEnabled());
        assertNull(updated.getAiRequestedAt());
        verifyNoInteractions(activeCalibrationClient);
    }

    private CourseBase subject(String name, UUID organizationId) {
        CourseBase courseBase = new CourseBase(new Institution("UTN", true), null, name, null, null, null,
                organizationId);
        ReflectionTestUtils.setField(courseBase, "id", UUID.randomUUID());
        return courseBase;
    }

    private void requestFrom(UUID organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationScope.HEADER, organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @Test
    void movesTheCohortToAnotherActiveSubject() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>(Map.of("maxStudents", 40)));
        allowWrite(cohort);
        allowSave();
        CourseBase programming = subject("Programación IV", TestOrganization.ID);
        when(courseBaseRepository.findByIdAndActiveTrue(programming.getId())).thenReturn(Optional.of(programming));

        CourseCohort updated = service.update(COHORT_ID,
                new UpdateCourseCohortRequestDto().courseBaseId(programming.getId()));

        assertEquals(programming, updated.getCourseBase());
        assertEquals(Map.of("maxStudents", 40), updated.getSettings());
        assertEquals(LocalDate.of(2026, 4, 1), updated.getStartDate());
        assertEquals(USER_ID, updated.getLastUpdatedUser());
    }

    @Test
    void movesADraftCohortTogetherWithOtherChanges() {
        CourseCohort cohort = cohortWith(CohortStatus.DRAFT, new HashMap<>());
        allowWrite(cohort);
        allowSave();
        CourseBase english = subject("Inglés", TestOrganization.ID);
        when(courseBaseRepository.findByIdAndActiveTrue(english.getId())).thenReturn(Optional.of(english));

        CourseCohort updated = service.update(COHORT_ID, new UpdateCourseCohortRequestDto()
                .courseBaseId(english.getId())
                .settings(Map.of("color", "#3A86FF")));

        assertEquals(english, updated.getCourseBase());
        assertEquals("#3A86FF", updated.getSettings().get(CohortSettingsValidator.COLOR_KEY));
    }

    @Test
    void keepsTheSubjectWhenTheRequestSendsTheCurrentOne() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        CourseBase current = subject("Course", TestOrganization.ID);
        cohort.setCourseBase(current);
        allowWrite(cohort);
        allowSave();

        CourseCohort updated = service.update(COHORT_ID,
                new UpdateCourseCohortRequestDto().courseBaseId(current.getId()));

        assertEquals(current, updated.getCourseBase());
        verifyNoInteractions(courseBaseRepository);
    }

    @Test
    void rejectsAnUnknownOrInactiveSubjectWithoutSaving() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        CourseBase previous = cohort.getCourseBase();
        allowWrite(cohort);
        when(currentUserProvider.getUserId()).thenReturn(USER_ID);
        UUID inactive = UUID.randomUUID();
        when(courseBaseRepository.findByIdAndActiveTrue(inactive)).thenReturn(Optional.empty());

        CourseException exception = assertThrows(CourseException.class,
                () -> service.update(COHORT_ID, new UpdateCourseCohortRequestDto().courseBaseId(inactive)));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_BASE_NOT_FOUND, exception.getCode());
        assertEquals(previous, cohort.getCourseBase());
        verify(courseCohortRepository, never()).save(any());
    }

    @Test
    void hidesASubjectOfAnotherOrganization() {
        CourseCohort cohort = cohortWith(CohortStatus.ACTIVE, new HashMap<>());
        CourseBase previous = cohort.getCourseBase();
        allowWrite(cohort);
        when(currentUserProvider.getUserId()).thenReturn(USER_ID);
        CourseBase foreign = subject("Ajena", UUID.randomUUID());
        when(courseBaseRepository.findByIdAndActiveTrue(foreign.getId())).thenReturn(Optional.of(foreign));
        requestFrom(TestOrganization.ID);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> service.update(COHORT_ID, new UpdateCourseCohortRequestDto().courseBaseId(foreign.getId())));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertEquals(previous, cohort.getCourseBase());
        verify(courseCohortRepository, never()).save(any());
    }

    @Test
    void doesNotMoveAnArchivedCohort() {
        allowWrite(cohortWith(CohortStatus.ARCHIVED, new HashMap<>()));

        CourseException exception = assertThrows(CourseException.class, () -> service.update(COHORT_ID,
                new UpdateCourseCohortRequestDto().courseBaseId(UUID.randomUUID())));

        assertEquals(CourseErrorCodeDto.COURSE_COHORT_ARCHIVED, exception.getCode());
        verifyNoInteractions(courseBaseRepository);
    }
}
