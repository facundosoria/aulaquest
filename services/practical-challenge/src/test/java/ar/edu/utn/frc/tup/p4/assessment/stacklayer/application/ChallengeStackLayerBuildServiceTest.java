package ar.edu.utn.frc.tup.p4.assessment.stacklayer.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.Toolchain;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure.ChallengeStackLayerEntity;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure.ChallengeStackLayerJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure.ChallengeStackLayerState;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure.StackLayerProperties;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ChallengeStackLayerBuildServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-27T12:00:00Z");
    private static final String CHALLENGE = "ch-1";
    private static final String COMMIT = "a".repeat(40);

    @TempDir
    Path volume;

    private ChallengeStackLayerJpaRepository layers;
    private PracticalChallengeJpaRepository challenges;
    private ChallengeEnvironmentPort environments;
    private ChallengeStackLayerBuildService service;
    private PlatformTransactionManager transactions;

    @BeforeEach
    void setUp() {
        transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(ignored -> new SimpleTransactionStatus());
        layers = mock(ChallengeStackLayerJpaRepository.class);
        challenges = mock(PracticalChallengeJpaRepository.class);
        environments = mock(ChallengeEnvironmentPort.class);
        when(layers.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(layers.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        when(challenge.getId()).thenReturn(CHALLENGE);
        when(challenge.getVersionCommitSha()).thenReturn(COMMIT);
        when(challenge.getRepositoryUrl()).thenReturn("https://git.example/org/challenge-ch-1-template.git");
        when(challenges.findByIdWithCatalog(CHALLENGE)).thenReturn(Optional.of(challenge));
        when(environments.toolchainsOf(challenge)).thenReturn(List.of(new Toolchain("maven",
                "registry.example/maven@sha256:" + "a".repeat(64))));
        service = new ChallengeStackLayerBuildService(layers, challenges,
                environments, new StackLayerProperties(volume.toString(), 1024L, 1073741824L), Clock.fixed(NOW, ZoneOffset.UTC), transactions);
    }

    private ChallengeStackLayerEntity held(String token) {
        ChallengeStackLayerEntity row = new ChallengeStackLayerEntity();
        row.setChallengeId(CHALLENGE);
        row.setCommitSha(COMMIT);
        row.setState(ChallengeStackLayerState.BUILDING);
        row.setClaimToken(token);
        row.setLeaseUntil(NOW.plusSeconds(60));
        row.setAttempts(1);
        when(layers.findById(CHALLENGE)).thenReturn(Optional.of(row));
        return row;
    }

    private void publish(String arch) throws Exception {
        Path dir = volume.resolve("challenges").resolve(CHALLENGE).resolve("builds").resolve("token-1").resolve("maven");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(arch + ".json"), "{}");
    }

    @Test
    void claimsNothingWhenTheFeatureIsOff() {
        ChallengeStackLayerBuildService off = new ChallengeStackLayerBuildService(layers, challenges,
                environments, new StackLayerProperties(null, 1024L, 1073741824L), Clock.fixed(NOW, ZoneOffset.UTC), transactions);

        assertThat(off.claim()).isEmpty();
        verifyNoInteractions(layers);
    }

    @Test
    void claimsTheFirstBuildableChallengeWithALease() {
        when(layers.findBuildableChallengeIds(any(), any(), any(), any(), anyInt(), any())).thenReturn(List.of(CHALLENGE));
        when(layers.findById(CHALLENGE)).thenReturn(Optional.empty());

        StackLayerBuildJob job = service.claim().orElseThrow();

        assertThat(job.challengeId()).isEqualTo(CHALLENGE);
        assertThat(job.commitSha()).isEqualTo(COMMIT);
        assertThat(job.aliases()).containsExactly("maven");
        assertThat(job.toolchains()).containsExactly(new Toolchain("maven",
                "registry.example/maven@sha256:" + "a".repeat(64)));
        assertThat(job.leaseUntil()).isEqualTo(NOW.plus(ChallengeStackLayerBuildService.LEASE));
        verify(layers).saveAndFlush(any());
    }

    @Test
    void claimsNothingWhenNoChallengeNeedsABuild() {
        when(layers.findBuildableChallengeIds(any(), any(), any(), any(), anyInt(), any())).thenReturn(List.of());

        assertThat(service.claim()).isEmpty();
    }

    @Test
    void conflictingClaimRollsBackAndTriesNextCandidate() {
        PracticalChallengeEntity other = mock(PracticalChallengeEntity.class);
        when(other.getId()).thenReturn("ch-2");
        when(other.getVersionCommitSha()).thenReturn(COMMIT);
        when(challenges.findByIdWithCatalog("ch-2")).thenReturn(Optional.of(other));
        when(environments.toolchainsOf(other)).thenReturn(List.of(new Toolchain("maven", "image")));
        when(layers.findBuildableChallengeIds(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(List.of(CHALLENGE, "ch-2"));
        when(layers.saveAndFlush(any())).thenThrow(new OptimisticLockingFailureException("race"))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.claim().orElseThrow().challengeId()).isEqualTo("ch-2");
        verify(transactions).rollback(any());
        verify(transactions).commit(any());
    }

    @Test
    void completesWhenTheClaimHoldsAndEveryLayerIsInTheVolume() throws Exception {
        ChallengeStackLayerEntity row = held("token-1");
        publish("aarch64");
        publish("x86_64");

        boolean done = service.complete(CHALLENGE, "token-1", COMMIT, List.of("aarch64", "x86_64"));

        assertThat(done).isTrue();
        assertThat(row.getState()).isEqualTo(ChallengeStackLayerState.READY);
        assertThat(row.getBuiltCommitSha()).isEqualTo(COMMIT);
        assertThat(row.getClaimToken()).isNull();
    }

    @Test
    void refusesToCompleteWithAnotherClaimOrAMissingLayer() throws Exception {
        held("token-1");
        publish("aarch64");

        assertThat(service.complete(CHALLENGE, "token-2", COMMIT, List.of("aarch64"))).isFalse();
        assertThat(service.complete(CHALLENGE, "token-1", COMMIT, List.of("aarch64", "x86_64"))).isFalse();
        assertThat(service.complete(CHALLENGE, "token-1", COMMIT, List.of("../etc"))).isFalse();
    }

    @Test
    void completingOneArchitectureNeverServesThePreviousBuildForAnother() throws Exception {
        held("token-1");
        Path stale = volume.resolve("challenges").resolve(CHALLENGE).resolve("manifests").resolve("maven");
        Files.createDirectories(stale);
        Files.writeString(stale.resolve("x86_64.json"), "stale");
        publish("aarch64");
        StackLayerVolume store = new StackLayerVolume(volume.toString(), null);

        assertThat(service.complete(CHALLENGE, "token-1", COMMIT, List.of("aarch64", "x86_64"))).isFalse();
        assertThat(service.complete(CHALLENGE, "token-1", COMMIT, List.of("aarch64"))).isTrue();
        Files.writeString(volume.resolve("challenges").resolve(CHALLENGE)
                .resolve("builds/token-1/maven/aarch64.json"), "late upload");
        assertThat(store.challengeManifest(CHALLENGE, "maven", "aarch64")).get()
                .isEqualTo("{}".getBytes());
        assertThat(store.challengeManifest(CHALLENGE, "maven", "x86_64")).isEmpty();
    }

    @Test
    void recordsAFailureWithItsAttemptAndAShortenedError() {
        ChallengeStackLayerEntity row = held("token-1");

        boolean recorded = service.fail(CHALLENGE, "token-1", "x".repeat(900));

        assertThat(recorded).isTrue();
        assertThat(row.getState()).isEqualTo(ChallengeStackLayerState.FAILED);
        assertThat(row.getAttempts()).isEqualTo(2);
        assertThat(row.getError()).hasSize(ChallengeStackLayerEntity.ERROR_LENGTH);
        assertThat(service.fail(CHALLENGE, "token-1", "again")).isFalse();
    }

    @Test
    void anSqlChallengeLeavesTheQueueWithoutALayerAndTheNextOneIsClaimed() {
        PracticalChallengeEntity sql = mock(PracticalChallengeEntity.class, RETURNS_DEEP_STUBS);
        when(sql.getId()).thenReturn("ch-sql");
        when(sql.getVersionCommitSha()).thenReturn(COMMIT);
        when(sql.getChallengeType().getProfile().getLanguage().getName()).thenReturn("SQL");
        when(challenges.findByIdWithCatalog("ch-sql")).thenReturn(Optional.of(sql));
        when(environments.toolchainsOf(sql)).thenReturn(List.of());
        when(layers.findBuildableChallengeIds(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(List.of("ch-sql", CHALLENGE));
        when(layers.findById(any())).thenReturn(Optional.empty());

        StackLayerBuildJob job = service.claim().orElseThrow();

        assertThat(job.challengeId()).isEqualTo(CHALLENGE);
        verify(layers).save(argThat(row -> "ch-sql".equals(row.getChallengeId())
                && row.getState() == ChallengeStackLayerState.READY && COMMIT.equals(row.getBuiltCommitSha())));
    }

    @Test
    void aMisconfiguredChallengeIsFailedAndDoesNotBlockTheNextCandidate() {
        PracticalChallengeEntity broken = mock(PracticalChallengeEntity.class);
        when(broken.getId()).thenReturn("ch-broken");
        when(broken.getVersionCommitSha()).thenReturn(COMMIT);
        when(challenges.findByIdWithCatalog("ch-broken")).thenReturn(Optional.of(broken));
        when(environments.toolchainsOf(broken)).thenThrow(new AssessmentMisconfiguredException(
                "app.assessment.stack.languages.csharp", "is not configured"));
        when(layers.findBuildableChallengeIds(any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(List.of("ch-broken", CHALLENGE));
        when(layers.findById(any())).thenReturn(Optional.empty());

        StackLayerBuildJob job = service.claim().orElseThrow();

        assertThat(job.challengeId()).isEqualTo(CHALLENGE);
        verify(layers).save(argThat(row -> "ch-broken".equals(row.getChallengeId())
                && row.getState() == ChallengeStackLayerState.FAILED
                && row.getError().contains("app.assessment.stack.languages.csharp")));
    }
}
