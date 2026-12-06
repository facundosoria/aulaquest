package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.LineRange;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerRequest;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineResultResponse;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.InlineGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.InlineItemVerdictJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlTestProperties;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The flow of an inline challenge written in a language other than Java, with the real policy, grading
 * version service and attempt service: create, pin the grading version, open, autosave, submit.
 */
class NonJavaInlineFlowTest {

    private static final String CHALLENGE = "challenge-1";

    private static final String ATTEMPT = "attempt-1";

    private static final String STUDENT = "student-1";
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final String SOURCE = "const a = 1;\nconst b = a - 1;\nreturn b;\n";

    // No source: the grading version must read the main source of the challenge language.
    private static final String KEY = """
            schema_version: 1
            type: BUG_HUNTING
            bugs:
              - id: b1
                lines: { from: 2, to: 2 }
            """;

    private final WorkspaceService workspace = mock(WorkspaceService.class);

    private final InlineGradingVersionJpaRepository versionRows = mock(InlineGradingVersionJpaRepository.class);

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);

    private final InlineItemVerdictJpaRepository verdicts = mock(InlineItemVerdictJpaRepository.class);

    private final AttemptFreezeService freezes = mock(AttemptFreezeService.class);

    private final MotorCorrectionPublisher motor = mock(MotorCorrectionPublisher.class);

    private final EngineStubDataResolver engine = mock(EngineStubDataResolver.class);

    private final TeachingMembershipPort teachingMembership = mock(TeachingMembershipPort.class);

    private final InlineGradingVersionService versions = new InlineGradingVersionService(workspace, versionRows);

    private final InlineAttemptService service = new InlineAttemptService(attempts,
            new InlineAttemptGrader(attempts, verdicts, versions, motor), versions, freezes, engine,
            new TeachingCourseAccessPolicy(teachingMembership));

    @BeforeEach
    void stubsThePersistence() {
        when(engine.resolveFromBatchOrFallback(any(), eq(CHALLENGE))).thenReturn(
                StubEngineChallengeEntity.builder().id(CHALLENGE).title("Find the bug").build());
        when(attempts.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(verdicts.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(versionRows.findByPracticalChallengeIdAndTemplateCommitSha(CHALLENGE, "sha-1"))
                .thenReturn(Optional.empty());
        when(versionRows.saveAndFlush(any())).thenAnswer(invocation -> {
            InlineGradingVersionEntity saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", UUID.randomUUID());
            when(versionRows.findById(saved.getId())).thenReturn(Optional.of(saved));
            return saved;
        });
    }

    @Test
    void aJavaScriptBugHuntingChallengeIsCreatedOpenedAndGradedFromItsOwnSource() {
        ChallengeLanguagePolicy policy = new ChallengeLanguagePolicy(new ToolchainRegistry(
                List.of(new JavaToolchainModule(), new JavaScriptToolchainModule()),
                ToolchainProperties.from(new MockEnvironment()
                        .withProperty("app.toolchain.javascript.enabled", "true"))));
        policy.requireCreatable(ChallengeType.BUG_HUNTING, ProgrammingLanguage.JAVASCRIPT);
        String mainSource = JavaScriptProjectLayout.INSTANCE.mainSource();
        AttemptEntity attempt = open("javascript-bug-hunting-v1", "JAVASCRIPT",
                new InlineTemplateSnapshot("sha-1", List.of(new WorkspaceFile(mainSource, SOURCE)),
                        List.of(new WorkspaceFile(AnswerKey.PATH, KEY)), mainSource));

        assertThat(service.view(ATTEMPT, STUDENT).getSource()).isEqualTo(SOURCE);
        service.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, List.of(new LineRange(2, 2)), null));
        when(freezes.freezeInline(ATTEMPT, null, null)).thenAnswer(invocation -> {
            attempt.recordSubmission(null);
            return attempt;
        });
        InlineResultResponse result = service.submit(ATTEMPT, STUDENT);

        assertThat(result.status()).isEqualTo("GRADED");
        assertThat(result.quality()).isEqualByComparingTo("100");
        verify(motor).publish(ATTEMPT, EngineCorrectionStatus.COMPLETED, new BigDecimal("100.00"), null);
    }

    @Test
    void anSqlBugHuntingAttemptNeedsTheSqlSwitch() {
        open("sql-bug-hunting-v1", "SQL", new InlineTemplateSnapshot("sha-1",
                List.of(new WorkspaceFile("query.sql", SOURCE)),
                List.of(new WorkspaceFile(AnswerKey.PATH, KEY + "source: query.sql\n")), null));

        ReflectionTestUtils.setField(service, "sqlFeature", SqlFeature.disabled());
        assertThatThrownBy(() -> service.view(ATTEMPT, STUDENT)).isInstanceOf(UnsupportedLanguageException.class);
        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(0, List.of(new LineRange(2, 2)), null)))
                .isInstanceOf(UnsupportedLanguageException.class);
        assertThatThrownBy(() -> service.submit(ATTEMPT, STUDENT)).isInstanceOf(UnsupportedLanguageException.class);

        ReflectionTestUtils.setField(service, "sqlFeature", new SqlFeature(SqlTestProperties.enabled(),
                new ToolchainRegistry(List.of(new JavaToolchainModule()))));
        assertThat(service.view(ATTEMPT, STUDENT).getSource()).isEqualTo(SOURCE);
    }

    private AttemptEntity open(String typeId, String language, InlineTemplateSnapshot snapshot) {
        when(workspace.readInlineTemplate(CHALLENGE)).thenReturn(snapshot);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(CHALLENGE)
                .userCreatorId("teacher-1").organizationId(ORGANIZATION).statement("Find it")
                .challengeType(ChallengeTypeEntity.builder().id(typeId).profile(ProfileEntity.builder()
                        .language(LanguageEntity.builder().name(language).build()).build()).build())
                .build();
        InlineGradingVersionEntity version = versions.resolve(challenge, ChallengeType.BUG_HUNTING);
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT).practicalChallenge(challenge)
                .organizationId(ORGANIZATION).inlineGradingVersionId(version.getId())
                .creationDatetime(Instant.now()).build();
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        return attempt;
    }
}
