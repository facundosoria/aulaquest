package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.CorrectionSource;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.EngineProfileSeeder;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the teacher's requeue of a correction the sweeper gave up on: real security
 * filter, the teaching-course rule of the other protected reads, Problem Details for a state that
 * cannot be requeued, and the rows read back from the schema. Each test rolls its changes back.
 */
@SpringBootTest(properties = "eureka.client.enabled=false")
@AutoConfigureMockMvc
@Transactional
class CorrectionRequeueIntegrationTest {

    private static final String STUDENT = "10000000-0000-4000-8000-000000000002";

    private static final String TEACHER = "10000000-0000-4000-8000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuthzProperties authzProperties;

    @MockitoBean
    private PermissionSource permissions;

    @MockitoBean
    private TeachingMembershipPort teachingMembership;

    @Autowired
    private EngineProfileSeeder seeder;

    @Autowired
    private EvaluationProfileJpaRepository evaluationProfileRepository;

    @Autowired
    private EngineCorrectionJpaRepository correctionRepository;

    @Autowired
    private CorrectionDimensionJpaRepository dimensionRepository;

    @Autowired
    private ExecutionJpaRepository executionRepository;

    @Autowired
    private LanguageJpaRepository languageRepository;

    @Autowired
    private ProfileJpaRepository profileRepository;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypeRepository;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private EntityManager entityManager;

    private AttemptEntity attempt;

    private EvaluationProfileEntity profile;

    @BeforeEach
    void createsTheAttemptAndLoadsTheProfile() {
        seeder.seed();
        profile = evaluationProfileRepository.findFirstByNameAndActiveTrueOrderByVersionDesc("introductory")
                .orElseThrow();
        attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt(STUDENT);
    }

    @Test
    void anAssignedTeacherPutsAGivenUpCorrectionBackInTheQueue() throws Exception {
        assignedTeacher(TEACHER);
        EngineCorrectionEntity correction = givenUp();
        CorrectionDimensionEntity waiting = dimension(correction, "NOT_GRADED");

        mockMvc.perform(post(path(correction.getId())).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attempt.getId()))
                .andExpect(jsonPath("$.correction_id").value(correction.getId().toString()))
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.requeued").value(true));

        entityManager.flush();
        entityManager.clear();
        EngineCorrectionEntity stored = correctionRepository.findById(correction.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.PARTIAL, stored.getStatus());
        assertEquals(0, stored.getRetryCount());
        assertTrue(stored.isRequeued());
        assertEquals("PENDING_SANDBOX", dimensionRepository.findById(waiting.getId()).orElseThrow().getState());
    }

    @Test
    void repeatingTheRequestWhileItIsStillWaitingIsHarmless() throws Exception {
        assignedTeacher(TEACHER);
        EngineCorrectionEntity correction = givenUp();

        mockMvc.perform(post(path(correction.getId())).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requeued").value(true));
        entityManager.flush();
        entityManager.clear();
        Instant firstClock = correctionRepository.findById(correction.getId()).orElseThrow().queueClockStart();

        mockMvc.perform(post(path(correction.getId())).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.requeued").value(false));

        entityManager.flush();
        entityManager.clear();
        assertEquals(firstClock, correctionRepository.findById(correction.getId()).orElseThrow().queueClockStart());
    }

    @Test
    void aCorrectionThatIsNotGivenUpAnswersConflictWithProblemDetails() throws Exception {
        assignedTeacher(TEACHER);
        EngineCorrectionEntity completed = store(EngineCorrectionStatus.COMPLETED, null);

        mockMvc.perform(post(path(completed.getId())).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/correction-not-requeueable"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_CORRECTION_NOT_REQUEUEABLE"));

        assertEquals(EngineCorrectionStatus.COMPLETED,
                correctionRepository.findById(completed.getId()).orElseThrow().getStatus());
    }

    @Test
    void anErrorThatIsAVerdictAboutTheRunAnswersConflict() throws Exception {
        assignedTeacher(TEACHER);
        EngineCorrectionEntity environment = store(EngineCorrectionStatus.ERROR,
                CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT);

        mockMvc.perform(post(path(environment.getId())).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/correction-not-requeueable"));
    }

    @Test
    void aCorrectionClosedBecauseItsWebStackCouldNotTravelCanBeRequeued() throws Exception {
        assignedTeacher(TEACHER);
        EngineCorrectionEntity notDispatchable = store(EngineCorrectionStatus.ERROR,
                CorrectionReason.WEB_STACK_NOT_DISPATCHABLE);

        mockMvc.perform(post(path(notDispatchable.getId())).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.requeued").value(true));

        entityManager.flush();
        entityManager.clear();
        EngineCorrectionEntity stored = correctionRepository.findById(notDispatchable.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.PARTIAL, stored.getStatus());
        assertNull(stored.getReason());
    }

    @Test
    void aGivenUpCorrectionThatAlreadyHasASandboxRunIsReopenedThroughARegrade() throws Exception {
        assignedTeacher(TEACHER);
        EngineCorrectionEntity withRun = givenUpWithSandboxRun("run-42");

        mockMvc.perform(post(path(withRun.getId())).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.requeued").value(true));

        entityManager.flush();
        entityManager.clear();
        EngineCorrectionEntity stored = correctionRepository.findById(withRun.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.PARTIAL, stored.getStatus());
        assertEquals("run-42", stored.getExecution().getSandboxExecutionId());
        assertEquals(ExecutionStatus.WAITING, stored.getExecution().getStatus());
    }

    @Test
    void aCorrectionClosedByAnIdempotencyConflictAnswersTheOrdinaryConflict() throws Exception {
        assignedTeacher(TEACHER);
        EngineCorrectionEntity conflicted = store(EngineCorrectionStatus.ERROR,
                CorrectionReason.SANDBOX_IDEMPOTENCY_CONFLICT);

        mockMvc.perform(post(path(conflicted.getId())).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/correction-not-requeueable"));
    }

    @Test
    void aPartialCorrectionThatWasNeverGivenUpAnswersConflict() throws Exception {
        assignedTeacher(TEACHER);
        EngineCorrectionEntity partial = store(EngineCorrectionStatus.PARTIAL, null);

        mockMvc.perform(post(path(partial.getId())).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isConflict());
    }

    @Test
    void aProfessorWhoDoesNotTeachTheCourseIsDeniedAndNothingChanges() throws Exception {
        EngineCorrectionEntity correction = givenUp();

        mockMvc.perform(post(path(correction.getId())).headers(user("someone-else", "PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        assertEquals(EngineCorrectionStatus.ERROR,
                correctionRepository.findById(correction.getId()).orElseThrow().getStatus());
    }

    @Test
    void theOwnerStudentCannotRequeueTheirOwnCorrection() throws Exception {
        EngineCorrectionEntity correction = givenUp();

        mockMvc.perform(post(path(correction.getId())).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isForbidden());

        assertEquals(EngineCorrectionStatus.ERROR,
                correctionRepository.findById(correction.getId()).orElseThrow().getStatus());
    }

    @ParameterizedTest
    @CsvSource({"OFF,false", "OFF,true", "SHADOW,false", "SHADOW,true", "ON,false", "ON,true"})
    void anOwnerWithoutTeachingMembershipCannotRequeueEvenWhenTheEndpointAllowsIt(
            AuthzProperties.Mode mode, boolean sandboxRun) throws Exception {
        EngineCorrectionEntity correction = sandboxRun ? givenUpWithSandboxRun("run-42") : givenUp();
        UUID owner = UUID.fromString(STUDENT);
        when(permissions.load(owner)).thenReturn(new PermissionSnapshot(owner, attempt.getOrganizationId(), 1,
                Set.of("practical-challenge.correction.requeue")));
        var headers = user(STUDENT, mode == AuthzProperties.Mode.ON ? "STUDENT" : "PROFESSOR");
        headers.set(IdentityHeaders.ORGANIZATION_ID, attempt.getOrganizationId().toString());
        AuthzProperties.Mode previous = authzProperties.getMode();
        authzProperties.setMode(mode);
        try {
            mockMvc.perform(post(path(correction.getId())).headers(headers))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
            assertEquals(EngineCorrectionStatus.ERROR,
                    correctionRepository.findById(correction.getId()).orElseThrow().getStatus());
            if (sandboxRun) {
                assertEquals(ExecutionStatus.DONE, correction.getExecution().getStatus());
            }
            assignedTeacher(STUDENT);
            mockMvc.perform(post(path(correction.getId())).headers(headers))
                    .andExpect(status().isOk());
        } finally {
            authzProperties.setMode(previous);
        }
    }

    @Test
    void aServiceCallerCannotRequeue() throws Exception {
        EngineCorrectionEntity correction = givenUp();

        mockMvc.perform(post(path(correction.getId())).headers(service("practical-challenge.corrections.read")))
                .andExpect(status().isForbidden());
    }

    @Test
    void anUnauthenticatedCallerIsRejected() throws Exception {
        mockMvc.perform(post(path(UUID.randomUUID())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anUnknownAttemptIsNotFound() throws Exception {
        mockMvc.perform(post("/api/practical-challenge/attempts/does-not-exist/corrections/" + UUID.randomUUID()
                        + "/requeue").headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-not-found"));
    }

    @Test
    void aCorrectionOfAnotherAttemptIsNotFound() throws Exception {
        assignedTeacher(TEACHER);

        mockMvc.perform(post(path(UUID.randomUUID())).headers(user(TEACHER, "PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/correction-not-found"));
    }

    private String path(UUID correctionId) {
        return "/api/practical-challenge/attempts/" + attempt.getId() + "/corrections/" + correctionId + "/requeue";
    }

    private void assignedTeacher(String userId) {
        when(teachingMembership.teachingMembershipOf(attempt.getCourseCohortId(), userId)).thenReturn(
                Optional.of(new TeachingMembershipPort.TeachingMembership(attempt.getCourseCohortId(), userId,
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
    }

    private EngineCorrectionEntity givenUp() {
        return store(EngineCorrectionStatus.ERROR, CorrectionReason.RETRY_EXHAUSTED);
    }

    private EngineCorrectionEntity givenUpWithSandboxRun(String sandboxExecutionId) {
        ExecutionEntity execution = executionRepository.save(ExecutionEntity.builder()
                .attempt(attempt)
                .type(ExecutionType.SUBMIT)
                .status(ExecutionStatus.DONE)
                .sandboxExecutionId(sandboxExecutionId)
                .creationDatetime(Instant.parse("2026-09-25T10:00:00Z"))
                .build());
        return correctionRepository.save(EngineCorrectionEntity.builder()
                .attempt(attempt)
                .execution(execution)
                .evaluationProfile(profile)
                .profileVersion(profile.getVersion())
                .engineVersion("1")
                .status(EngineCorrectionStatus.ERROR)
                .feedback("given up")
                .reason(CorrectionReason.RETRY_EXHAUSTED)
                .creationDatetime(Instant.parse("2026-09-25T10:00:00Z"))
                .build());
    }

    private EngineCorrectionEntity store(EngineCorrectionStatus status, CorrectionReason reason) {
        return correctionRepository.save(EngineCorrectionEntity.builder()
                .attempt(attempt)
                .evaluationProfile(profile)
                .profileVersion(profile.getVersion())
                .engineVersion("1")
                .status(status)
                .feedback(reason == null ? null : "given up")
                .reason(reason)
                .creationDatetime(Instant.parse("2026-09-25T10:00:00Z"))
                .build());
    }

    private CorrectionDimensionEntity dimension(EngineCorrectionEntity correction, String state) {
        return dimensionRepository.save(CorrectionDimensionEntity.builder()
                .engineCorrection(correction)
                .dimension("CORRECTNESS")
                .source(CorrectionSource.SANDBOX)
                .state(state)
                .weight(60.0)
                .build());
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        headers.add(IdentityHeaders.ORGANIZATION_ID, attempt.getOrganizationId().toString());
        return headers;
    }

    private HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "motor-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, attempt.getOrganizationId().toString());
        return headers;
    }
}
