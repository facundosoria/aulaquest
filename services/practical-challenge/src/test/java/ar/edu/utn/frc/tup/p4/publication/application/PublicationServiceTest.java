package ar.edu.utn.frc.tup.p4.publication.application;

import ar.edu.utn.frc.tup.p4.publication.application.PublicationService.Result;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationService.Status;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence.ComponentEvidence;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PublicationServiceTest {

    private static final String MAIN = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final UUID VERSION = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final FakeStore store = new FakeStore();
    private PublicationService service;

    @BeforeEach
    void setUp() {
        service = new PublicationService(store, Clock.fixed(Instant.parse("2026-10-27T00:00:00Z"), ZoneOffset.UTC));
    }

    private static PublicationRequest request(String operationId, String tests) {
        return new PublicationRequest("challenge-1", operationId, "draft-1", MAIN, tests, VERSION, "1".repeat(64),
                "2".repeat(64), "3".repeat(64));
    }

    private static PublicationEvidence evidence(String tests) {
        return new PublicationEvidence(MAIN, tests, VERSION, "1".repeat(64), "2".repeat(64), "3".repeat(64), true,
                List.of(new ComponentEvidence("api", "spring-boot", "java-21", "BACKEND", ".", null,
                        "sha256:" + "d".repeat(64))));
    }

    @Test
    void freezesOnceAndStoresTheSnapshot() {
        Result result = service.freeze(request("op-1", TESTS), evidence(TESTS));

        assertThat(result.status()).isEqualTo(Status.FROZEN);
        assertThat(result.publication().snapshot().revision()).matches("[0-9a-f]{64}");
        assertThat(store.saved).hasSize(1);
    }

    @Test
    void replayingTheSameOperationReturnsTheStoredFreezeEvenAfterTheRefsMoved() {
        Result first = service.freeze(request("op-1", TESTS), evidence(TESTS));

        Result replay = service.freeze(request("op-1", TESTS), evidence("c".repeat(40)));

        assertThat(replay.status()).isEqualTo(Status.REPLAYED);
        assertThat(replay.publication()).isEqualTo(first.publication());
        assertThat(store.saved).hasSize(1);
    }

    @Test
    void reusingAnOperationIdWithADifferentRequestIsAConflict() {
        service.freeze(request("op-1", TESTS), evidence(TESTS));

        Result result = service.freeze(request("op-1", "c".repeat(40)), evidence("c".repeat(40)));

        assertThat(result.status()).isEqualTo(Status.CONFLICT);
        assertThat(result.diagnostics()).extracting(PublicationDiagnostic::code).containsExactly("OPERATION_REUSED");
        assertThat(store.saved).hasSize(1);
    }

    @Test
    void aNewOperationForTheSameFreezeReturnsTheExistingPublication() {
        Result first = service.freeze(request("op-1", TESTS), evidence(TESTS));

        Result second = service.freeze(request("op-2", TESTS), evidence(TESTS));

        assertThat(second.status()).isEqualTo(Status.REPLAYED);
        assertThat(second.publication()).isEqualTo(first.publication());
        assertThat(store.saved).hasSize(1);
    }

    @Test
    void anEditedPublishedChallengeAppendsTheNextRevisionAndKeepsTheFirst() {
        Result first = service.freeze(request("op-1", TESTS), evidence(TESTS));

        Result result = service.freeze(request("op-2", "c".repeat(40)), evidence("c".repeat(40)));

        assertThat(result.status()).isEqualTo(Status.FROZEN);
        assertThat(result.publication().revisionNumber()).isEqualTo(2);
        assertThat(result.publication().snapshot().testsSha()).isEqualTo("c".repeat(40));
        assertThat(result.publication().snapshot().publicationId())
                .isNotEqualTo(first.publication().snapshot().publicationId());
        assertThat(store.saved).hasSize(2);
        assertThat(store.findLatest(first.publication().snapshot().challengeId())).contains(result.publication());
    }

    @Test
    void theContentOfTheNewestRevisionIsReplayedAndAnOlderOperationStillAnswersItsOwn() {
        Result first = service.freeze(request("op-1", TESTS), evidence(TESTS));
        Result second = service.freeze(request("op-2", "c".repeat(40)), evidence("c".repeat(40)));

        Result again = service.freeze(request("op-3", "c".repeat(40)), evidence("c".repeat(40)));
        Result firstReplay = service.freeze(request("op-1", TESTS), evidence(TESTS));

        assertThat(again.status()).isEqualTo(Status.REPLAYED);
        assertThat(again.publication()).isEqualTo(second.publication());
        assertThat(firstReplay.status()).isEqualTo(Status.REPLAYED);
        assertThat(firstReplay.publication()).isEqualTo(first.publication());
        assertThat(store.saved).hasSize(2);
    }

    @Test
    void goingBackToAnEarlierContentIsANewRevisionWithThatContent() {
        Result first = service.freeze(request("op-1", TESTS), evidence(TESTS));
        service.freeze(request("op-2", "c".repeat(40)), evidence("c".repeat(40)));

        Result back = service.freeze(request("op-3", TESTS), evidence(TESTS));

        assertThat(back.status()).isEqualTo(Status.FROZEN);
        assertThat(back.publication().revisionNumber()).isEqualTo(3);
        assertThat(back.publication().snapshot().revision()).isEqualTo(first.publication().snapshot().revision());
    }

    @Test
    void aRefusedFreezeStoresNothingAndCanBeRetried() {
        Result refused = service.freeze(request("op-1", TESTS), evidence("c".repeat(40)));

        assertThat(refused.status()).isEqualTo(Status.REJECTED);
        assertThat(refused.publication()).isNull();
        assertThat(store.saved).isEmpty();

        assertThat(service.freeze(request("op-1", TESTS), evidence(TESTS)).status()).isEqualTo(Status.FROZEN);
    }

    @Test
    void aLostInsertRaceResolvesToTheWinnerInsteadOfFailing() {
        store.raceWith(request("op-9", TESTS), evidence(TESTS), service);

        Result result = service.freeze(request("op-1", TESTS), evidence(TESTS));

        assertThat(result.status()).isEqualTo(Status.REPLAYED);
        assertThat(store.saved).hasSize(1);
    }

    private static final class FakeStore implements PublicationStore {
        private final List<StoredPublication> saved = new ArrayList<>();
        private Runnable beforeSave;

        void raceWith(PublicationRequest request, PublicationEvidence evidence, PublicationService other) {
            beforeSave = () -> {
                beforeSave = null;
                other.freeze(request, evidence);
            };
        }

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
            if (beforeSave != null) {
                beforeSave.run();
            }
            String challengeId = publication.snapshot().challengeId();
            if (findByOperation(challengeId, publication.operationId()).isPresent()
                    || findAll(challengeId).stream()
                            .anyMatch(item -> item.revisionNumber() == publication.revisionNumber())) {
                throw new PublicationStore.DuplicatePublicationException();
            }
            saved.add(publication);
            return publication;
        }
    }
}
