package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Which capture interruptions are firm proof of a disabled capture. */
class CaptureDisabledEvidenceTest {

    @Test
    void extensionDisabledAndHeartbeatLostWhileEditingAreFirm() {
        assertThat(CaptureDisabledEvidence.isFirm("ide-capture-extension", "extension-disabled")).isTrue();
        assertThat(CaptureDisabledEvidence.isFirm("ide-capture-extension", "heartbeat-lost-while-editing")).isFalse();
    }

    @Test
    void aPlainLostHeartbeatIsNotFirm() {
        assertThat(CaptureDisabledEvidence.isFirm("ide-capture-extension", "heartbeat-lost")).isFalse();
    }

    @Test
    void otherComponentsAndMissingReasonsAreNotFirm() {
        assertThat(CaptureDisabledEvidence.isFirm("agent", "extension-disabled")).isFalse();
        assertThat(CaptureDisabledEvidence.isFirm(null, "extension-disabled")).isFalse();
        assertThat(CaptureDisabledEvidence.isFirm("ide-capture-extension", null)).isFalse();
    }
}
