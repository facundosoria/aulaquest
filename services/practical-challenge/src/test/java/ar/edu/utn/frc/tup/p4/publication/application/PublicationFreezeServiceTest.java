package ar.edu.utn.frc.tup.p4.publication.application;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationEvidenceSource.Observation;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationFreezeService.Answer;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationFreezeService.Outcome;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.DuplicatePublicationException;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence.ComponentEvidence;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Disabled, replay, conflict and refusal semantics of the Motor-facing freeze. */
class PublicationFreezeServiceTest {

    private static final String MAIN = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final UUID VERSION = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String DIGEST = "sha256:" + "d".repeat(64);

    private static final UUID ORG = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID FOREIGN = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

    private final InMemoryStore store = new InMemoryStore();
    private final AtomicBoolean enabled = new AtomicBoolean(true);
    private PublicationEvidenceSource evidence;
    private PublicationFreezeService service;
    private final List<PublicationDiagnostic> contentProblems = new ArrayList<>();

    @BeforeEach
    void setUp() {
        evidence = mock(PublicationEvidenceSource.class);
        PublicationService freezer = new PublicationService(store,
                Clock.fixed(Instant.parse("2026-10-28T00:00:00Z"), ZoneOffset.UTC));
        service = new PublicationFreezeService(enabled::get, evidence, freezer, store,
                (challengeId, organizationId) -> "c1".equals(challengeId) && ORG.equals(organizationId),
                (challengeId, seen, files) -> List.copyOf(contentProblems));
    }

    private static Observation present(String main, String digest) {
        return new Observation(PublicationEvidenceSource.PRESENT, new PublicationEvidence(main, TESTS, VERSION,
                "1".repeat(64), "2".repeat(64), "3".repeat(64), true,
                List.of(new ComponentEvidence("api", "spring-boot", "java", "BACKEND", ".", null, digest))));
    }

    private static Answer freeze(PublicationFreezeService target, String operation, String draft) {
        return target.freeze("c1", operation, draft, "prof-1", ORG);
    }

    @Test
    void aChallengeOfAnotherOrganizationOrAnUnknownOneIsTheGenericNotFoundBeforeAnythingIsReadOrStored() {
        assertThatThrownBy(() -> service.freeze("c1", "op-1", "draft-1", "prof-1", FOREIGN))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.freeze("c1", "op-1", "draft-1", "prof-1", null))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.freeze("unknown", "op-1", "draft-1", "prof-1", ORG))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(evidence);
        assertThat(store.saved).isEmpty();
    }

    @Test
    void aForeignOrganizationCannotReplayAFrozenPublicationNorLearnItsConflict() {
        when(evidence.observe("c1", "prof-1")).thenReturn(present(MAIN, DIGEST));
        freeze(service, "op-1", "draft-1");

        assertThatThrownBy(() -> service.freeze("c1", "op-1", "draft-1", "anyone", FOREIGN))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.freeze("c1", "op-1", "draft-2", "anyone", FOREIGN))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(freeze(service, "op-1", "draft-1").outcome()).isEqualTo(Outcome.REPLAYED);
    }

    @Test
    void whileDisabledNothingIsReadOrStored() {
        enabled.set(false);

        Answer answer = freeze(service, "op-1", "draft-1");

        assertThat(answer.outcome()).isEqualTo(Outcome.DISABLED);
        assertThat(answer.diagnostics()).extracting(item -> item.code()).containsExactly("PUBLICATION_FREEZE_DISABLED");
        verifyNoInteractions(evidence);
        assertThat(store.saved).isEmpty();
    }

    @Test
    void aRequestMissingAnyFieldIsRejectedBeforeGitIsRead() {
        assertThat(service.freeze("c1", "op-1", "draft-1", " ", ORG).outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(service.freeze("c1", null, "draft-1", "prof-1", ORG).outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(service.freeze(null, "op-1", "draft-1", "prof-1", ORG).outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(service.freeze("c1", "op-1", "", "prof-1", ORG).diagnostics()).extracting(item -> item.code())
                .containsExactly("REQUEST_INVALID");
        verifyNoInteractions(evidence);
    }

    @Test
    void aLegacyChallengeIsRefusedAndNothingIsManufactured() {
        when(evidence.observe("c1", "prof-1")).thenReturn(new Observation(PublicationEvidenceSource.ABSENT, null));

        Answer answer = freeze(service, "op-1", "draft-1");

        assertThat(answer.outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(answer.diagnostics()).extracting(item -> item.code()).containsExactly("COMPOSITION_ABSENT_LEGACY");
        assertThat(store.saved).isEmpty();
    }

    @Test
    void anUnreadableCompositionIsNotPublishable() {
        when(evidence.observe("c1", "prof-1")).thenReturn(new Observation(PublicationEvidenceSource.INVALID, null));

        Answer answer = freeze(service, "op-1", "draft-1");

        assertThat(answer.outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(answer.diagnostics()).extracting(item -> item.code()).containsExactly("COMPOSITION_NOT_PUBLISHABLE");
    }

    @Test
    void freezesWhatPracticalObservedAndPinsTheCallersDraftRevision() {
        when(evidence.observe("c1", "prof-1")).thenReturn(present(MAIN, DIGEST));

        Answer answer = freeze(service, "op-1", "draft-1");

        assertThat(answer.outcome()).isEqualTo(Outcome.FROZEN);
        assertThat(answer.publication().snapshot().draftRevision()).isEqualTo("draft-1");
        assertThat(answer.publication().snapshot().mainSha()).isEqualTo(MAIN);
        assertThat(answer.publication().snapshot().components().get(0).runtimeDigest()).isEqualTo(DIGEST);
        assertThat(store.saved).hasSize(1);
    }

    @Test
    void aTemplateWithoutAFinalizedVersionIsRefusedAsPendingInsteadOfAnInvalidField() {
        when(evidence.observe("c1", "prof-1")).thenReturn(new Observation(PublicationEvidenceSource.PRESENT,
                new PublicationEvidence(MAIN, TESTS, null, "1".repeat(64), "2".repeat(64), "3".repeat(64), true,
                        List.of(new ComponentEvidence("api", "spring-boot", "java", "BACKEND", ".", null, DIGEST)))));

        Answer answer = freeze(service, "op-1", "draft-1");

        assertThat(answer.outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(answer.diagnostics()).extracting(item -> item.code()).containsExactly("TEMPLATE_VERSION_PENDING");
        assertThat(answer.diagnostics().get(0).message()).contains("save or sync is still running");
        assertThat(store.saved).isEmpty();
    }

    @Test
    void aChallengeWithoutAProvisionedRepositoryIsRefusedAsNotProvisioned() {
        when(evidence.observe("c1", "prof-1")).thenReturn(new Observation(PublicationEvidenceSource.PRESENT,
                new PublicationEvidence(null, TESTS, null, "1".repeat(64), "2".repeat(64), "3".repeat(64), true,
                        List.of(new ComponentEvidence("api", "spring-boot", "java", "BACKEND", ".", null, DIGEST)))));

        Answer answer = freeze(service, "op-1", "draft-1");

        assertThat(answer.diagnostics()).extracting(item -> item.code()).containsExactly("TEMPLATE_NOT_PROVISIONED");
    }

    @Test
    void aTemplateThatLacksRequiredFilesIsRefusedWithEveryMissingPathAndStoresNothing() {
        when(evidence.observe("c1", "prof-1")).thenReturn(present(MAIN, DIGEST));
        contentProblems.add(new PublicationDiagnostic("TEMPLATE_CONTENT_MISSING", null,
                "Required file is missing or empty: tests/refactoring.yml"));

        Answer answer = freeze(service, "op-1", "draft-1");

        assertThat(answer.outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(answer.diagnostics()).extracting(item -> item.code()).containsExactly("TEMPLATE_CONTENT_MISSING");
        assertThat(answer.diagnostics().get(0).message()).contains("tests/refactoring.yml");
        assertThat(store.saved).isEmpty();
    }

    @Test
    void aMissingRuntimeDigestRefusesAndStoresNothingSoTheSameOperationCanRetry() {
        when(evidence.observe("c1", "prof-1")).thenReturn(present(MAIN, null)).thenReturn(present(MAIN, DIGEST));

        Answer refused = freeze(service, "op-1", "draft-1");
        Answer retried = freeze(service, "op-1", "draft-1");

        assertThat(refused.outcome()).isEqualTo(Outcome.REJECTED);
        assertThat(refused.diagnostics()).extracting(item -> item.code()).contains("RUNTIME_DIGEST_UNVERIFIED");
        assertThat(retried.outcome()).isEqualTo(Outcome.FROZEN);
    }

    @Test
    void replayingAFrozenOperationIsAnsweredFromTheStoreEvenAfterTheRefsMoved() {
        when(evidence.observe("c1", "prof-1")).thenReturn(present(MAIN, DIGEST));
        Answer first = freeze(service, "op-1", "draft-1");
        when(evidence.observe("c1", "prof-1")).thenReturn(present("c".repeat(40), DIGEST));

        Answer replay = freeze(service, "op-1", "draft-1");

        assertThat(replay.outcome()).isEqualTo(Outcome.REPLAYED);
        assertThat(replay.publication()).isEqualTo(first.publication());
        verify(evidence, times(1)).observe("c1", "prof-1");
        assertThat(store.saved).hasSize(1);
    }

    @Test
    void theSameOperationWithAnotherDraftRevisionIsOperationReused() {
        when(evidence.observe("c1", "prof-1")).thenReturn(present(MAIN, DIGEST));
        freeze(service, "op-1", "draft-1");

        Answer answer = freeze(service, "op-1", "draft-2");

        assertThat(answer.outcome()).isEqualTo(Outcome.CONFLICT);
        assertThat(answer.publication()).isNull();
        assertThat(answer.diagnostics()).extracting(item -> item.code()).containsExactly("OPERATION_REUSED");
    }

    @Test
    void anotherOperationForTheSameFreezeReplaysAndForDifferentContentFreezesTheNextRevision() {
        when(evidence.observe("c1", "prof-1")).thenReturn(present(MAIN, DIGEST));
        Answer first = freeze(service, "op-1", "draft-1");

        Answer same = freeze(service, "op-2", "draft-1");
        when(evidence.observe("c1", "prof-1")).thenReturn(present("c".repeat(40), DIGEST));
        Answer moved = freeze(service, "op-3", "draft-1");

        assertThat(same.outcome()).isEqualTo(Outcome.REPLAYED);
        assertThat(same.publication().snapshot().revision()).isEqualTo(first.publication().snapshot().revision());
        assertThat(moved.outcome()).isEqualTo(Outcome.FROZEN);
        assertThat(moved.publication().revisionNumber()).isEqualTo(2);
        assertThat(moved.publication().snapshot().mainSha()).isEqualTo("c".repeat(40));
        assertThat(store.saved).hasSize(2);
    }

    /** Append-only store with the two unique keys of the real one: revision number and operation. */
    private static final class InMemoryStore implements PublicationStore {

        private final List<StoredPublication> saved = new ArrayList<>();

        @Override
        public Optional<StoredPublication> findByOperation(String challengeId, String operationId) {
            return saved.stream().filter(item -> item.snapshot().challengeId().equals(challengeId)
                    && item.operationId().equals(operationId)).findFirst();
        }

        @Override
        public Optional<StoredPublication> findLatest(String challengeId) {
            List<StoredPublication> all = findAll(challengeId);
            return all.isEmpty() ? Optional.empty() : Optional.of(all.get(all.size() - 1));
        }

        @Override
        public List<StoredPublication> findAll(String challengeId) {
            return saved.stream().filter(item -> item.snapshot().challengeId().equals(challengeId))
                    .sorted(java.util.Comparator.comparingInt(StoredPublication::revisionNumber)).toList();
        }

        @Override
        public StoredPublication save(StoredPublication publication) {
            String challengeId = publication.snapshot().challengeId();
            if (findByOperation(challengeId, publication.operationId()).isPresent()
                    || findAll(challengeId).stream()
                            .anyMatch(item -> item.revisionNumber() == publication.revisionNumber())) {
                throw new DuplicatePublicationException();
            }
            saved.add(publication);
            return publication;
        }
    }
}
