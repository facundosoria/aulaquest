package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentFileEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies the omitted expected-findings authoring contract. */
class ReviewChallengeVersionSupportTest {
    private final ReviewContentVersionJpaRepository versions = mock(ReviewContentVersionJpaRepository.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final ReviewChallengeContentSupport contentSupport =
            new ReviewChallengeContentSupport(mapper, new ReviewDiffService());
    private final ReviewExpectedFindingSupport findingSupport = new ReviewExpectedFindingSupport(mapper);
    private final ReviewChallengeVersionSupport support =
            new ReviewChallengeVersionSupport(versions, contentSupport, findingSupport);

    @Test
    void omittedFindingsPreserveTheCurrentDraftInsteadOfCopyingThePreviousVersion() {
        UUID contentId = UUID.randomUUID();
        ReviewChallengeEntity aggregate = aggregate(contentId, 2);
        ReviewExpectedFindingEntity currentFinding = finding("current");
        ReviewContentVersionEntity current = version(2, "[]", currentFinding);
        ReviewExpectedFindingEntity previousFinding = finding("previous");
        ReviewContentVersionEntity previous = version(1, "[]", previousFinding);
        when(versions.findByContentIdAndVersionNumber(contentId, 2)).thenReturn(Optional.of(current));
        when(versions.findByContentIdAndVersionNumber(contentId, 1)).thenReturn(Optional.of(previous));

        support.persistDraftVersion(aggregate, requestWithoutFindings());

        assertSame(currentFinding, current.getExpectedFindings().getFirst());
        assertEquals("current", current.getExpectedFindings().getFirst().getTitle());
        verify(versions).save(current);
    }

    @Test
    void explicitEmptyFindingsClearsTheCurrentDraft() {
        UUID contentId = UUID.randomUUID();
        ReviewChallengeEntity aggregate = aggregate(contentId, 1);
        ReviewExpectedFindingEntity currentFinding = finding("current");
        ReviewContentVersionEntity current = version(1, "[]", currentFinding);
        when(versions.findByContentIdAndVersionNumber(contentId, 1)).thenReturn(Optional.of(current));

        ReviewChallengeRequest request = requestWithoutFindings();
        request.setExpectedFindings(List.of());
        support.persistDraftVersion(aggregate, request);

        assertEquals(List.of(), current.getExpectedFindings());
        verify(versions).save(current);
    }

    @Test
    void omittedFindingsOnANewVersionReconcilesThePreviousVersion() {
        UUID contentId = UUID.randomUUID();
        ReviewChallengeEntity aggregate = aggregate(contentId, 2);
        ReviewContentVersionEntity previous = version(1, "[]", finding("previous"));
        when(versions.findByContentIdAndVersionNumber(contentId, 2)).thenReturn(Optional.empty());
        when(versions.findByContentIdAndVersionNumber(contentId, 1)).thenReturn(Optional.of(previous));

        support.persistDraftVersion(aggregate, requestWithoutFindings());

        ArgumentCaptor<ReviewContentVersionEntity> saved = ArgumentCaptor.forClass(ReviewContentVersionEntity.class);
        verify(versions).save(saved.capture());
        assertEquals("previous", saved.getValue().getExpectedFindings().getFirst().getTitle());
    }

    private ReviewChallengeEntity aggregate(UUID id, int version) {
        return ReviewChallengeEntity.builder().id(id).versionNumber(version).build();
    }

    private ReviewContentVersionEntity version(int number, String diff, ReviewExpectedFindingEntity finding) {
        ReviewContentVersionEntity version = ReviewContentVersionEntity.builder().versionNumber(number)
                .status("DRAFT").title("Review").statement("Statement").diff(diff)
                .files(new ArrayList<>(List.of(ReviewContentFileEntity.builder().path("src/Main.java")
                        .position(0).originalContent("old").modifiedContent("new").build()))).build();
        finding.setVersion(version);
        version.setExpectedFindings(List.of(finding));
        return version;
    }

    private ReviewExpectedFindingEntity finding(String title) {
        return ReviewExpectedFindingEntity.builder().title(title).severity("MAJOR")
                .filePath("src/Main.java").build();
    }

    private ReviewChallengeRequest requestWithoutFindings() {
        return ReviewChallengeRequest.builder().title("Review").statement("Statement")
                .files(List.of(ReviewChallengeRequest.FileInput.builder().path("src/Main.java")
                        .originalContent("old").modifiedContent("new").build())).build();
    }
}
