package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Device proof verification on the Git transport (GIT-018, CON-209). */
class GitDeviceProofTest {

    private final DeviceKeyFixture device = new DeviceKeyFixture();

    @Test
    void acceptsASignatureOfTheRegisteredKey() {
        String challenge = "single-use-challenge";

        assertThat(GitDeviceProof.verify(spki(device), challenge, device.sign(challenge))).isTrue();
    }

    @Test
    void rejectsAnotherKeyAnotherMessageOrMalformedInput() {
        DeviceKeyFixture other = new DeviceKeyFixture();
        String challenge = "single-use-challenge";

        assertThat(GitDeviceProof.verify(spki(other), challenge, device.sign(challenge))).isFalse();
        assertThat(GitDeviceProof.verify(spki(device), "other", device.sign(challenge))).isFalse();
        assertThat(GitDeviceProof.verify(spki(device), challenge, "not-base64")).isFalse();
        assertThat(GitDeviceProof.verify(spki(device), challenge, "")).isFalse();
        assertThat(GitDeviceProof.verify(spki(device), null, device.sign(challenge))).isFalse();
        assertThat(GitDeviceProof.verify("short", challenge, device.sign(challenge))).isFalse();
    }

    private static String spki(DeviceKeyFixture device) {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = java.util.Base64.getDecoder().decode(device.publicKeyBase64());
        byte[] encoded = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
        return java.util.Base64.getEncoder().encodeToString(encoded);
    }
}
