package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewCommentInput;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Contract vector tests for submission hash canonicalization. */
class ReviewSubmissionHashSupportTest {
    private final ReviewSubmissionHashSupport hash =
            new ReviewSubmissionHashSupport(new ReviewSubmissionCommentNormalizer("\n"));

    @Test
    void usesUtf8ByteLengthsInTheCanonicalSubmissionVector() {
        ReviewSubmissionRequest request = ReviewSubmissionRequest.builder()
                .decision("APPROVE").summary("á").comments(List.of()).build();

        assertEquals("8fee3a45c56a072f2b4dc047277542e42e564a539f5285877b1afab8bbb1f193",
                hash.contentHash(request));
    }

    @Test
    void usesTheSpecifiedCommentFieldOrder() {
        ReviewSubmissionRequest request = ReviewSubmissionRequest.builder()
                .decision("APPROVE").summary("ok").comments(List.of(comment("Fix", "MAJOR"))).build();

        assertEquals("42782e24ec082849c74fd40528cb509d64bdb5553e35939922898c04a7b3902d",
                hash.contentHash(request));
    }

    @Test
    void normalizesLineEndingsAndTrimsText() {
        ReviewSubmissionRequest windows = ReviewSubmissionRequest.builder()
                .decision("APPROVE").summary(" ok ").comments(List.of(comment("Fix\r\n", "MAJOR"))).build();
        ReviewSubmissionRequest unix = ReviewSubmissionRequest.builder()
                .decision("APPROVE").summary("ok").comments(List.of(comment("Fix", "MAJOR"))).build();

        assertEquals(hash.contentHash(unix), hash.contentHash(windows));
    }

    @Test
    void changesWithCommentOrderContentAndSeverity() {
        ReviewSubmissionRequest first = ReviewSubmissionRequest.builder()
                .decision("APPROVE").summary("ok")
                .comments(List.of(comment("Fix", "MAJOR"), comment("Rename", "MINOR"))).build();
        ReviewSubmissionRequest reversed = ReviewSubmissionRequest.builder()
                .decision("APPROVE").summary("ok")
                .comments(List.of(comment("Rename", "MINOR"), comment("Fix", "MAJOR"))).build();
        ReviewSubmissionRequest changedBody = ReviewSubmissionRequest.builder()
                .decision("APPROVE").summary("ok")
                .comments(List.of(comment("Fix it", "MAJOR"), comment("Rename", "MINOR"))).build();
        ReviewSubmissionRequest changedSeverity = ReviewSubmissionRequest.builder()
                .decision("APPROVE").summary("ok")
                .comments(List.of(comment("Fix", "BLOCKER"), comment("Rename", "MINOR"))).build();

        assertNotEquals(hash.contentHash(first), hash.contentHash(reversed));
        assertNotEquals(hash.contentHash(first), hash.contentHash(changedBody));
        assertNotEquals(hash.contentHash(first), hash.contentHash(changedSeverity));
    }

    @Test
    void ignoresTheIdempotencyKey() {
        ReviewSubmissionRequest first = ReviewSubmissionRequest.builder()
                .decision("APPROVE").summary("ok").comments(List.of(comment("Fix", "MAJOR")))
                .idempotencyKey("one").build();
        ReviewSubmissionRequest second = ReviewSubmissionRequest.builder()
                .decision("APPROVE").summary("ok").comments(List.of(comment("Fix", "MAJOR")))
                .idempotencyKey("two").build();

        assertEquals(hash.contentHash(first), hash.contentHash(second));
    }

    private ReviewCommentInput comment(String body, String severity) {
        return ReviewCommentInput.builder().targetType("FILE").filePath("src/Main.java")
                .startLine(1).endLine(1).side("NEW").severity(severity).body(body).build();
    }
}
