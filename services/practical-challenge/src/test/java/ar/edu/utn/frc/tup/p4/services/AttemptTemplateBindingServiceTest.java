package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptContextChangedException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttemptTemplateBindingServiceTest {

    private static final String TEMPLATE_REPOSITORY = "https://git.test/org/challenge-template";
    private static final String CERTIFIED_SHA = "a".repeat(40);

    @Mock
    private BugFixBaselineService bugFixBaselines;
    @Mock
    private PracticalChallengeJpaRepository challenges;
    @Mock
    private ReferenceSolutionJpaRepository references;
    @Mock
    private AttemptJpaRepository attempts;
    @Mock
    private AttemptTemplateBindingJpaRepository bindings;
    @Mock
    private EvaluationRubricService rubrics;

    private AttemptTemplateBindingService service;

    @BeforeEach
    void setUp() {
        service = new AttemptTemplateBindingService(bugFixBaselines, challenges, references, attempts, bindings,
                rubrics);
    }

    @Test
    void refusesANullSanitizedCertificateBeforeCapturingAnyFact() {
        assertThatThrownBy(() -> service.prepare(challenge(CERTIFIED_SHA, null),
                new ResolvedBaseTemplate(TEMPLATE_REPOSITORY, CERTIFIED_SHA)))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        verifyNoInteractions(references);
    }

    @Test
    void refusesABlankSanitizedCertificateBeforeCapturingAnyFact() {
        assertThatThrownBy(() -> service.prepare(challenge(CERTIFIED_SHA, " "),
                new ResolvedBaseTemplate(TEMPLATE_REPOSITORY, CERTIFIED_SHA)))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        verifyNoInteractions(references);
    }

    @Test
    void refusesASanitizedCertificateThatDiffersFromTheChallengeVersion() {
        assertThatThrownBy(() -> service.prepare(challenge(CERTIFIED_SHA, "b".repeat(40)),
                new ResolvedBaseTemplate(TEMPLATE_REPOSITORY, "b".repeat(40))))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        verifyNoInteractions(references);
    }

    @Test
    void refusesATemplateResolvedFromAnotherCommitThanTheCertificate() {
        assertThatThrownBy(() -> service.prepare(challenge(CERTIFIED_SHA, CERTIFIED_SHA),
                new ResolvedBaseTemplate(TEMPLATE_REPOSITORY, "b".repeat(40))))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        verifyNoInteractions(references);
    }

    @Test
    void capturesTheCertifiedSanitizedCommit() {
        PreparedTemplateBinding prepared = service.prepare(challenge(CERTIFIED_SHA, CERTIFIED_SHA),
                new ResolvedBaseTemplate(TEMPLATE_REPOSITORY, CERTIFIED_SHA));

        assertThat(prepared.getTemplateCommitSha()).isEqualTo(CERTIFIED_SHA);
        assertThat(prepared.getSanitizedTemplateCommitSha()).isEqualTo(CERTIFIED_SHA);
        assertThat(prepared.getChallengeCommitSha()).isEqualTo(CERTIFIED_SHA);
        assertThat(prepared.getTemplateRepository()).isEqualTo(TEMPLATE_REPOSITORY);
        assertThat(prepared.getTestsCommitSha()).isEqualTo("t".repeat(40));
    }

    @Test
    void refusesATestsCommitChangeDuringProvisioning() {
        PracticalChallengeEntity current = challenge(CERTIFIED_SHA, CERTIFIED_SHA);
        current.recordTestsVersionCommitSha("u".repeat(40));
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));
        when(references.findFirstByChallengeIdOrderByRevisionNumberDesc("challenge-1")).thenReturn(Optional.empty());
        PreparedTemplateBinding prepared = PreparedTemplateBinding.builder().challengeId("challenge-1")
                .courseId("course-1").challengeRepository(TEMPLATE_REPOSITORY)
                .challengeCommitSha(CERTIFIED_SHA).sanitizedTemplateCommitSha(CERTIFIED_SHA)
                .templateRepository(TEMPLATE_REPOSITORY).templateCommitSha(CERTIFIED_SHA)
                .testsCommitSha("t".repeat(40)).statementHash("different").build();
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").practicalChallenge(current).build();

        assertThatThrownBy(() -> service.persist(attempt, prepared, null))
                .isInstanceOf(AttemptContextChangedException.class)
                .hasMessageContaining("tests");
    }

    private PracticalChallengeEntity challenge(String version, String sanitized) {
        return PracticalChallengeEntity.builder()
                .id("challenge-1")
                .courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build())
                .repositoryUrl(TEMPLATE_REPOSITORY)
                .versionCommitSha(version)
                .testsVersionCommitSha("t".repeat(40))
                .sanitizedTemplateCommitSha(sanitized)
                .statement("statement")
                .creationDatetime(Instant.now())
                .version(1)
                .build();
    }
}
