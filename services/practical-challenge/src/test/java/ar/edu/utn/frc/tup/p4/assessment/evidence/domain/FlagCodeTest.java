package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The presentation of the flag codes and what counts toward the review priority. */
class FlagCodeTest {

    @Test
    void aChangedDeviceIsAReviewSignalAndABlockedHostIsATechnicalNote() {
        assertThat(FlagCode.DEVICE_CHANGED.category()).isEqualTo(FlagCategory.REVIEW_SIGNAL);
        assertThat(FlagCode.EGRESS_BLOCKED.category()).isEqualTo(FlagCategory.TECHNICAL_NOTE);
        assertThat(FlagCode.EGRESS_TO_WATCHED_HOST.category()).isEqualTo(FlagCategory.REVIEW_SIGNAL);
    }

    @Test
    void thePasteInsertionAndCumulativeSignalsAreReviewSignals() {
        assertThat(FlagCode.LARGE_INSERTION.category()).isEqualTo(FlagCategory.REVIEW_SIGNAL);
        assertThat(FlagCode.CUMULATIVE_EXTERNAL_PASTE.category()).isEqualTo(FlagCategory.REVIEW_SIGNAL);
    }

    @Test
    void aChainBreakStaysAnIntegrityNoticeButCountsForThePriority() {
        assertThat(FlagCode.CHAIN_BREAK.category()).isEqualTo(FlagCategory.EVIDENCE_INTEGRITY);
        assertThat(FlagCode.countsForReviewPriority("CHAIN_BREAK")).isTrue();
        assertThat(FlagCode.countsForReviewPriority("EXTERNAL_PASTE")).isTrue();
    }

    @Test
    void technicalNotesIntegrityNoticesAndUnknownCodesDoNotCount() {
        assertThat(FlagCode.countsForReviewPriority("UNEXPLAINED_GAP")).isFalse();
        assertThat(FlagCode.countsForReviewPriority("IMAGE_DIGEST_MISMATCH")).isFalse();
        assertThat(FlagCode.countsForReviewPriority("SOMETHING_NEW")).isFalse();
        assertThat(FlagCode.countsForReviewPriority(null)).isFalse();
    }
}
