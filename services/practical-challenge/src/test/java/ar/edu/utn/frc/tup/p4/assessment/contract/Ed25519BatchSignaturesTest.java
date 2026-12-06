package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.util.HexFormat;

import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CON-202 signature verification: the message is the raw 32 bytes of the batch digest, not its
 * hexadecimal text.
 */
class Ed25519BatchSignaturesTest {

    /** A valid lowercase SHA-256 digest used as the signed message. */
    private static final String BATCH_HASH = "a1".repeat(32);

    @Test
    void verifiesASignatureOverTheRawBatchDigest() {
        DeviceKeyFixture key = new DeviceKeyFixture();
        String signature = key.signRaw(HexFormat.of().parseHex(BATCH_HASH));
        String spki = key.spkiPublicKeyBase64();

        assertThat(Ed25519BatchSignatures.verify(spki, BATCH_HASH, signature)).isTrue();
    }

    @Test
    void rejectsAnotherDigestSignedWithTheSameKey() {
        DeviceKeyFixture key = new DeviceKeyFixture();
        String signature = key.signRaw(HexFormat.of().parseHex(BATCH_HASH));
        String spki = key.spkiPublicKeyBase64();

        assertThat(Ed25519BatchSignatures.verify(spki, "b1".repeat(32), signature)).isFalse();
    }

    @Test
    void returnsFalseInsteadOfThrowingForAMissingDigestKeyOrSignature() {
        DeviceKeyFixture key = new DeviceKeyFixture();
        String signature = key.signRaw(HexFormat.of().parseHex(BATCH_HASH));
        String spki = key.spkiPublicKeyBase64();

        assertThat(Ed25519BatchSignatures.verify(spki, null, signature)).isFalse();
        assertThat(Ed25519BatchSignatures.verify(null, BATCH_HASH, signature)).isFalse();
        assertThat(Ed25519BatchSignatures.verify(spki, BATCH_HASH, null)).isFalse();
        assertThat(Ed25519BatchSignatures.verify(spki, BATCH_HASH, " ")).isFalse();
    }

    @Test
    void rejectsASignatureOfTheWrongLength() {
        DeviceKeyFixture key = new DeviceKeyFixture();
        String shortSignature = java.util.Base64.getEncoder().encodeToString(new byte[63]);

        assertThat(Ed25519BatchSignatures.verify(key.spkiPublicKeyBase64(), BATCH_HASH, shortSignature)).isFalse();
    }

    @Test
    void rejectsASignatureThatIsNotInCanonicalBase64() {
        DeviceKeyFixture key = new DeviceKeyFixture();
        String signature = key.signRaw(HexFormat.of().parseHex(BATCH_HASH));

        assertThat(Ed25519BatchSignatures.verify(key.spkiPublicKeyBase64(), BATCH_HASH,
                signature.replace("=", ""))).isFalse();
    }

    @Test
    void rejectsASignatureOverTheHexTextOfTheDigest() {
        DeviceKeyFixture key = new DeviceKeyFixture();
        String signature = key.sign(BATCH_HASH);
        String spki = key.spkiPublicKeyBase64();

        assertThat(Ed25519BatchSignatures.verify(spki, BATCH_HASH, signature)).isFalse();
    }
}
