package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionCandidateEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionCandidateJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionChangeEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionChangeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionRefEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence.ChallengeTemplateVersionRefJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The autonomous recovery may only finalize a pending write when the complete
 * intended candidate map is observed upstream, including every branch of the
 * baseline the write did not touch. An old map or a touched-ref-only match is
 * not quiescence evidence.
 */
class TemplateWriteRecoveryServiceTest {

    private static final String CHALLENGE = "challenge-1";
    private static final String MAIN = "refs/heads/main";
    private static final String DEV = "refs/heads/dev";
    private static final String OLD_MAIN = "a".repeat(40);
    private static final String OLD_DEV = "b".repeat(40);
    private static final String CANDIDATE = "c".repeat(40);
    private static final String MOVED_DEV = "d".repeat(40);
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    private final ChallengeTemplateVersionJpaRepository versions =
            mock(ChallengeTemplateVersionJpaRepository.class);
    private final ChallengeTemplateVersionRefJpaRepository refs =
            mock(ChallengeTemplateVersionRefJpaRepository.class);
    private final ChallengeTemplateVersionChangeJpaRepository changes =
            mock(ChallengeTemplateVersionChangeJpaRepository.class);
    private final ChallengeTemplateVersionCandidateJpaRepository candidates =
            mock(ChallengeTemplateVersionCandidateJpaRepository.class);
    private final TemplateRefReader reader = mock(TemplateRefReader.class);
    private final TemplateWriteCoordinator coordinator = mock(TemplateWriteCoordinator.class);

    private final UUID versionId = UUID.randomUUID();
    private final UUID baselineId = UUID.randomUUID();

    private TemplateWriteRecoveryService service;

    @BeforeEach
    void setUp() {
        AuthoringGitProperties properties = new AuthoringGitProperties();
        service = new TemplateWriteRecoveryService(versions, refs, changes, candidates, reader, coordinator,
                properties);
        service.useClock(Clock.fixed(NOW, ZoneOffset.UTC));
        ChallengeTemplateVersionEntity pending = ChallengeTemplateVersionEntity.builder()
                .id(versionId)
                .challengeId(CHALLENGE)
                .source(TemplateVersionSource.WEB)
                .operationId("web-1")
                .state(TemplateVersionState.PENDING)
                .observedVersionId(baselineId)
                .leaseToken("token")
                .leaseExpiresAt(NOW.minusSeconds(1))
                .createdAt(NOW.minusSeconds(120))
                .build();
        when(versions.findFirstByChallengeIdAndState(CHALLENGE, TemplateVersionState.PENDING))
                .thenReturn(Optional.of(pending));
        when(refs.findByVersionIdOrderByRefNameAsc(baselineId)).thenReturn(List.of(
                ref(baselineId, MAIN, OLD_MAIN), ref(baselineId, DEV, OLD_DEV)));
        when(changes.findByVersionIdOrderByRefNameAsc(versionId)).thenReturn(List.of(
                ChallengeTemplateVersionChangeEntity.builder().versionId(versionId).refName(MAIN)
                        .expectedOldSha(OLD_MAIN).kind(TemplateRefChangeKind.CONTENT).build()));
        when(candidates.findByVersionIdOrderByRefNameAsc(versionId)).thenReturn(List.of(
                ChallengeTemplateVersionCandidateEntity.builder().versionId(versionId).refName(MAIN)
                        .candidateSha(CANDIDATE).recordedAt(NOW).build()));
    }

    @Test
    void anUntouchedBranchMovedUpstreamKeepsTheWriteUnknownInsteadOfCompleting() {
        when(reader.readBranchRefs(CHALLENGE)).thenReturn(new TemplateRefMap(Map.of(
                MAIN, CANDIDATE, DEV, MOVED_DEV)));

        service.reconcile(CHALLENGE);

        verify(coordinator, never()).complete(any(), any());
    }

    @Test
    void theExactFullCandidateMapIsCompletedIdempotently() {
        when(reader.readBranchRefs(CHALLENGE)).thenReturn(new TemplateRefMap(Map.of(
                MAIN, CANDIDATE, DEV, OLD_DEV)));
        when(coordinator.complete(any(), any())).thenReturn(new TemplateVersion(versionId, CHALLENGE, 1,
                TemplateVersionSource.WEB, "web-1", TemplateVersionState.ACCEPTED,
                new TemplateRefMap(Map.of(MAIN, CANDIDATE, DEV, OLD_DEV)), NOW, NOW, null));

        service.reconcile(CHALLENGE);

        verify(coordinator).complete(any(), any());
    }

    private static ChallengeTemplateVersionRefEntity ref(UUID version, String name, String sha) {
        return ChallengeTemplateVersionRefEntity.builder().versionId(version).refName(name).commitSha(sha).build();
    }
}
