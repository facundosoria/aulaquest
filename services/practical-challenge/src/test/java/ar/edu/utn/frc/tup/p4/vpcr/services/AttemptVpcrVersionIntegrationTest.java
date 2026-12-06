package ar.edu.utn.frc.tup.p4.vpcr.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/** Verifies the real Spring/H2 start flow for VPCR version pinning. */
@SpringBootTest
@Transactional
class AttemptVpcrVersionIntegrationTest {

    private static final String CHALLENGE_ID = "00000000-0000-0000-0000-000000000901";
    private static final String ATTEMPT_ID = "00000000-0000-0000-0000-000000000902";
    private static final String COHORT_ID = "00000000-0000-0000-0000-000000000903";
    private static final String NOT_READY_ATTEMPT_ID = "00000000-0000-0000-0000-000000000904";

    @Autowired
    private AttemptService attemptService;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private PracticalChallengeCatalog catalog;

    @Autowired
    private ReviewChallengeService reviewChallengeService;

    @Autowired
    private ReviewChallengeJpaRepository reviewChallengeRepository;

    @Autowired
    private ReviewContentVersionJpaRepository versionRepository;

    @Autowired
    private StubEngineChallengeJpaRepository engineRepository;

    @MockitoBean
    private TeachingMembershipPort teachingMembership;

    /** Creates a catalog challenge and its first READY VPCR content version. */
    @BeforeEach
    void prepareReadyChallenge() {
        when(teachingMembership.teachingMembershipOf(eq(COHORT_ID), eq("prof-1"))).thenReturn(
                Optional.of(new TeachingMembershipPort.TeachingMembership(COHORT_ID, "prof-1",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        ChallengeTypeEntity type = catalog.resolveType(ChallengeType.VIRTUAL_PEER_CODE_REVIEW,
                ProgrammingLanguage.JAVA);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .challengeId(CHALLENGE_ID)
                .courseId("course-1")
                .courseCohortId(COHORT_ID)
                .userCreatorId("prof-1")
                .challengeType(type)
                .statement("Review the change")
                .repositoryUrl("https://unused.example/review")
                .creationDatetime(Instant.now())
                .version(1)
                .build();
        challengeRepository.saveAndFlush(challenge);
        engineRepository.saveAndFlush(StubEngineChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .title("VPCR integration")
                .difficulty(Difficulty.MEDIUM)
                .build());

        ReviewChallengeEntity content = reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1",
                ReviewChallengeRequest.builder()
                .title("Review")
                .statement("Review the submitted change")
                .files(java.util.List.of(ReviewChallengeRequest.FileInput.builder().path("Main.java")
                        .originalContent("class Main {}\n")
                        .modifiedContent("class Main { int value; }\n").build()))
                .build());
        content.setChallengeId(CHALLENGE_ID);
        reviewChallengeRepository.saveAndFlush(content);
        ReviewContentVersionEntity readyVersion = versionRepository
                .findByContentIdAndVersionNumber(content.getId(), content.getVersionNumber()).orElseThrow();
        readyVersion.setStatus("READY");
        readyVersion.setReadyAt(Instant.now());
        readyVersion.setReadyBy("prof-1");
        readyVersion.setContentHash(new ReviewContentHashSupport(new ObjectMapper()).contentHash(readyVersion));
        content.setStatus("READY");
        content.setContentHash(readyVersion.getContentHash());
        reviewChallengeRepository.saveAndFlush(content);
        versionRepository.saveAndFlush(readyVersion);
    }

    @Test
    void normalStartPersistsReadyVersionAndKeepsItAfterLaterVersionExists() {
        UUID readyVersionId = versionRepository.findByContentIdAndVersionNumber(
                        reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow().getId(), 1)
                .orElseThrow()
                .getId();

        attemptService.start(new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, "student-1", COHORT_ID, null),
                "student-1", false);

        AttemptEntity started = attemptRepository.findById(ATTEMPT_ID).orElseThrow();
        assertThat(started.getVpcrContentVersionId()).isEqualTo(readyVersionId);
        assertThat(started.getRepositoryUrl()).isNull();

        ReviewChallengeEntity aggregate = reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow();
        aggregate.setVersionNumber(2);
        aggregate.setTitle("Review v2");
        ReviewContentVersionEntity later = ReviewContentVersionEntity.builder()
                .content(aggregate)
                .versionNumber(2)
                .status("READY")
                .title("Review v2")
                .statement("Review the newer change")
                .language("JAVA")
                .prNumber(0)
                .prTitle("Review v2")
                .prDescription("Review the newer change")
                .prAuthor("teacher")
                .prState("OPEN")
                .prHeadBranch("head")
                .prBaseBranch("main")
                .diff(aggregate.getDiff())
                .build();
        reviewChallengeRepository.saveAndFlush(aggregate);
        versionRepository.saveAndFlush(later);

        assertThat(attemptRepository.findById(ATTEMPT_ID).orElseThrow().getVpcrContentVersionId())
                .isEqualTo(readyVersionId);
    }

    @Test
    void savesIncompleteDraftWithPartialPullRequestMetadata() {
        ReviewChallengeEntity saved = reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1",
                incompleteDraft());

        ReviewContentVersionEntity version = versionRepository
                .findByContentIdAndVersionNumber(saved.getId(), saved.getVersionNumber()).orElseThrow();
        assertThat(version.getPrAuthor()).isNull();
        assertThat(version.getPrState()).isNull();
        assertThat(version.getPrHeadBranch()).isNull();
        assertThat(version.getPrBaseBranch()).isNull();
    }

    @Test
    void savesTheSameDraftTwiceWithoutDuplicatingFiles() {
        ReviewChallengeEntity first = reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1",
                incompleteDraft());
        ReviewChallengeEntity second = reviewChallengeService.createChallenge(CHALLENGE_ID, "prof-1",
                incompleteDraft());

        assertThat(second.getVersionNumber()).isEqualTo(first.getVersionNumber());
        ReviewContentVersionEntity version = versionRepository
                .findByContentIdAndVersionNumber(second.getId(), second.getVersionNumber()).orElseThrow();
        assertThat(version.getFiles()).hasSize(1);
        assertThat(version.getFiles().getFirst().getPath()).isEqualTo("Draft.java");
    }

    @Test
    void normalStartUsesTheNewestReadyVersionWhenAggregateHasDraftStatus() {
        ReviewChallengeEntity aggregate = reviewChallengeRepository.findByChallengeId(CHALLENGE_ID)
                .orElseThrow();
        aggregate.setStatus("DRAFT");
        reviewChallengeRepository.saveAndFlush(aggregate);

        attemptService.start(
                new AttemptCreateRequest(NOT_READY_ATTEMPT_ID, CHALLENGE_ID, "student-1", COHORT_ID, null),
                "student-1", false);

        assertThat(attemptRepository.findById(NOT_READY_ATTEMPT_ID).orElseThrow().getVpcrContentVersionId())
                .isNotNull();
    }

    private ReviewChallengeRequest incompleteDraft() {
        return ReviewChallengeRequest.builder()
                .statement("Incomplete draft")
                .lockVersion(reviewChallengeRepository.findByChallengeId(CHALLENGE_ID).orElseThrow()
                        .getLockVersion())
                .pullRequest(ReviewChallengeRequest.PullRequest.builder().number(1).title("Draft PR").build())
                .files(java.util.List.of(ReviewChallengeRequest.FileInput.builder()
                        .path("Draft.java").originalContent("class Draft {}\n")
                        .modifiedContent("class Draft { int value; }\n").build()))
                .build();
    }
}
