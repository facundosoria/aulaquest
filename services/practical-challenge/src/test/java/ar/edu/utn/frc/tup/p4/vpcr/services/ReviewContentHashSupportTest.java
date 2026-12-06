package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentFileEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Verifies the canonical content hash used by VPCR versions. */
class ReviewContentHashSupportTest {
    private final ReviewContentHashSupport hashSupport = new ReviewContentHashSupport(new ObjectMapper());

    @Test
    void equivalentLineEndingsAndFileOrderHaveTheSameHash() {
        ReviewContentVersionEntity first = version(List.of(file("B.java", "b\n"), file("A.java", "a\n")));
        ReviewContentVersionEntity second = version(List.of(file("A.java", "a\r\n"), file("B.java", "b\r\n")));

        assertThat(hashSupport.contentHash(first)).isEqualTo(hashSupport.contentHash(second));
    }

    @Test
    void relevantContentChangesProduceDifferentHashes() {
        ReviewContentVersionEntity first = version(List.of(file("A.java", "a\n")));
        ReviewContentVersionEntity second = version(List.of(file("A.java", "changed\n")));

        assertThat(hashSupport.contentHash(first)).isNotEqualTo(hashSupport.contentHash(second));
        assertThat(hashSupport.contentHash(first)).hasSize(64).matches("[0-9a-f]{64}");
    }

    @Test
    void expectedFindingExplanationBreaksTiesDeterministically() {
        ReviewExpectedFindingEntity firstFinding = finding("First explanation");
        ReviewExpectedFindingEntity secondFinding = finding("Second explanation");
        ReviewContentVersionEntity first = version(List.of(file("A.java", "a\n")));
        ReviewContentVersionEntity second = version(List.of(file("A.java", "a\n")));
        first.setExpectedFindings(new ArrayList<>(List.of(firstFinding, secondFinding)));
        second.setExpectedFindings(new ArrayList<>(List.of(secondFinding, firstFinding)));

        assertThat(hashSupport.contentHash(first)).isEqualTo(hashSupport.contentHash(second));
    }

    @Test
    void readyVersionRejectsFileCollectionReplacement() {
        ReviewContentVersionEntity ready = version(List.of(file("A.java", "a\n")));
        ready.setStatus("READY");

        assertThatThrownBy(() -> ready.setFiles(List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("A READY VPCR content version is immutable");
    }

    private ReviewContentVersionEntity version(List<ReviewContentFileEntity> files) {
        return ReviewContentVersionEntity.builder().title("Review").statement("Statement")
                .language("JAVA").prNumber(1).prTitle("PR")
                .prDescription("Description").prAuthor("Author").prState("OPEN")
                .prHeadBranch("feature").prBaseBranch("main").files(new ArrayList<>(files)).build();
    }

    private ReviewContentFileEntity file(String path, String content) {
        return ReviewContentFileEntity.builder().path(path).originalContent(content)
                .modifiedContent(content + "changed").build();
    }

    private ReviewExpectedFindingEntity finding(String explanation) {
        return ReviewExpectedFindingEntity.builder().title("Finding").severity("MAJOR")
                .filePath("A.java").explanation(explanation).anchors(new ArrayList<>()).build();
    }
}
