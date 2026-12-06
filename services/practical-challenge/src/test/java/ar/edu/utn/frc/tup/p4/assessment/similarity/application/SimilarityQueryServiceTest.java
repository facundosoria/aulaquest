package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptSimilarityResponse;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityQueryRepository;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The stored pairs are returned from the side of the attempt that is read. */
class SimilarityQueryServiceTest {

    private static final String ATTEMPT = "attempt-b";
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final String FRAGMENTS = "[{\"file_a\":\"A.java\",\"start_line_a\":1,\"end_line_a\":4,"
            + "\"file_b\":\"B.java\",\"start_line_b\":10,\"end_line_b\":13,\"snippet_a\":\"mine\","
            + "\"snippet_b\":\"theirs\"}]";

    private final SimilarityQueryRepository repository = mock(SimilarityQueryRepository.class);
    private final SimilarityQueryService service = new SimilarityQueryService(repository,
            JsonMapper.builder().build(), ar.edu.utn.frc.tup.p4.assessment.similarity.SimilaritySettings.readPolicy());
    private static final String VERSION = ar.edu.utn.frc.tup.p4.assessment.similarity.SimilaritySettings.defaults()
            .algorithmVersion();

    private SimilarityQueryRepository.StoredPair pair(boolean requestedIsFirst) {
        return new SimilarityQueryRepository.StoredPair("attempt-a", "student-a", 0.82,
                Instant.parse("2026-10-30T12:00:00Z"), FRAGMENTS, requestedIsFirst);
    }

    @Test
    void pairsCarryTheOrdinalAndSubmissionOfTheOtherAttempt() {
        when(repository.findOrganization(ATTEMPT)).thenReturn(Optional.of(ORGANIZATION));
        when(repository.findJobStatus(ATTEMPT, ORGANIZATION)).thenReturn(Optional.of("DONE"));
        Instant submitted = Instant.parse("2026-10-30T11:00:00Z");
        when(repository.findPairs(ATTEMPT, VERSION)).thenReturn(List.of(new SimilarityQueryRepository.StoredPair(
                "attempt-a", "student-a", 0.82, Instant.parse("2026-10-30T12:00:00Z"), FRAGMENTS, true, 2, submitted)));

        AttemptSimilarityResponse response = service.read(ATTEMPT);

        assertThat(response.pairs()).singleElement().satisfies(found -> {
            assertThat(found.otherAttemptOrdinal()).isEqualTo(2);
            assertThat(found.otherSubmittedAt()).isEqualTo(submitted);
        });
    }

    @Test
    void whenTheAttemptReadIsTheFirstSideTheFragmentsAreReturnedAsStored() {
        when(repository.findOrganization(ATTEMPT)).thenReturn(Optional.of(ORGANIZATION));
        when(repository.findJobStatus(ATTEMPT, ORGANIZATION)).thenReturn(Optional.of("DONE"));
        when(repository.findPairs(ATTEMPT, VERSION)).thenReturn(List.of(pair(true)));

        AttemptSimilarityResponse response = service.read(ATTEMPT);

        assertThat(response.status()).isEqualTo("DONE");
        assertThat(response.algorithmVersion()).isEqualTo(VERSION);
        assertThat(response.pairs()).singleElement().satisfies(found -> {
            assertThat(found.otherAttemptId()).isEqualTo("attempt-a");
            assertThat(found.otherStudentId()).isEqualTo("student-a");
            assertThat(found.score()).isEqualTo(0.82);
            assertThat(found.level()).isEqualTo(SimilarityReadPolicy.HIGH);
            assertThat(found.fragments()).singleElement().satisfies(fragment -> {
                assertThat(fragment.fileA()).isEqualTo("A.java");
                assertThat(fragment.snippetA()).isEqualTo("mine");
            });
        });
    }

    @Test
    void whenTheAttemptReadIsTheSecondSideTheFragmentsAreSwappedSoAIsAlwaysTheAttemptRead() {
        when(repository.findOrganization(ATTEMPT)).thenReturn(Optional.of(ORGANIZATION));
        when(repository.findJobStatus(ATTEMPT, ORGANIZATION)).thenReturn(Optional.of("DONE"));
        when(repository.findPairs(ATTEMPT, VERSION)).thenReturn(List.of(pair(false)));

        var fragment = service.read(ATTEMPT).pairs().get(0).fragments().get(0);

        assertThat(fragment.fileA()).isEqualTo("B.java");
        assertThat(fragment.startLineA()).isEqualTo(10);
        assertThat(fragment.snippetA()).isEqualTo("theirs");
        assertThat(fragment.fileB()).isEqualTo("A.java");
        assertThat(fragment.snippetB()).isEqualTo("mine");
    }

    @Test
    void anAttemptNeverRegisteredSaysSoInsteadOfPretendingThereAreNoMatches() {
        when(repository.findOrganization(ATTEMPT)).thenReturn(Optional.empty());
        when(repository.findPairs(ATTEMPT, VERSION)).thenReturn(List.of());

        AttemptSimilarityResponse response = service.read(ATTEMPT);

        assertThat(response.status()).isEqualTo(SimilarityQueryService.NOT_REGISTERED);
        assertThat(response.pairs()).isEmpty();
    }

    @Test
    void anAttemptWhoseJobRowIsMissingIsNotRegistered() {
        when(repository.findOrganization(ATTEMPT)).thenReturn(Optional.of(ORGANIZATION));
        when(repository.findJobStatus(ATTEMPT, ORGANIZATION)).thenReturn(Optional.empty());

        assertThat(service.read(ATTEMPT).status()).isEqualTo(SimilarityQueryService.NOT_REGISTERED);
    }
}
