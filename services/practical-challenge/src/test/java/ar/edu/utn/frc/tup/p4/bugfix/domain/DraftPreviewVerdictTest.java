package ar.edu.utn.frc.tup.p4.bugfix.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DraftPreviewVerdictTest {

    private static final List<String> PRIVATE = List.of("ar.edu.utn.hidden.HiddenTest");
    private static final String HIDDEN_FAIL = "ar.edu.utn.hidden.HiddenTest#fails";
    private static final String HIDDEN_PASS = "ar.edu.utn.hidden.HiddenTest#passes";
    private static final String VISIBLE_FAIL = "ar.edu.utn.visible.VisibleTest#fails";
    private static final String VISIBLE_PASS = "ar.edu.utn.visible.VisibleTest#passes";

    @Test
    void isReadyWhenAPrivateTestFails() {
        var outcome = new BaselineOutcome(BaselineStatus.READY, List.of(HIDDEN_FAIL, VISIBLE_FAIL),
                List.of(HIDDEN_PASS), null);

        assertThat(DraftPreviewVerdict.apply(outcome, PRIVATE).status()).isEqualTo(BaselineStatus.READY);
    }

    @Test
    void aFailingVisibleTestAloneDoesNotDetectTheBug() {
        var outcome = new BaselineOutcome(BaselineStatus.READY, List.of(VISIBLE_FAIL),
                List.of(HIDDEN_PASS, VISIBLE_PASS), null);

        var result = DraftPreviewVerdict.apply(outcome, PRIVATE);

        assertThat(result.status()).isEqualTo(BaselineStatus.INVALID);
        assertThat(result.reason()).isEqualTo(DraftPreviewVerdict.ONLY_VISIBLE_FAIL);
        assertThat(result.failingTests()).containsExactly(VISIBLE_FAIL);
    }

    @Test
    void isInvalidWhenEveryTestPasses() {
        var outcome = new BaselineOutcome(BaselineStatus.INVALID, List.of(), List.of(HIDDEN_PASS, VISIBLE_PASS),
                BaselineOutcome.NO_FAILING_TEST);

        var result = DraftPreviewVerdict.apply(outcome, PRIVATE);

        assertThat(result.status()).isEqualTo(BaselineStatus.INVALID);
        assertThat(result.reason()).isEqualTo(BaselineOutcome.NO_FAILING_TEST);
    }

    @Test
    void failsWhenNoPrivateTestRan() {
        var outcome = new BaselineOutcome(BaselineStatus.READY, List.of(VISIBLE_FAIL), List.of(VISIBLE_PASS), null);

        var result = DraftPreviewVerdict.apply(outcome, PRIVATE);

        assertThat(result.status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(result.reason()).isEqualTo(DraftPreviewVerdict.NO_PRIVATE_TEST);
    }

    @Test
    void keepsAFailedOutcome() {
        var failed = BaselineOutcome.failed(BaselineOutcome.COMPILATION_PREFIX + "boom");

        assertThat(DraftPreviewVerdict.apply(failed, PRIVATE)).isSameAs(failed);
    }
}
