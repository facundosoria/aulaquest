package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.InvalidExchangeRequestException;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeviceKeyParserTest {

    private final DeviceKeyParser parser = new DeviceKeyParser();

    @Test
    void readsTheCanonicalSpkiKeyAnAppSends() {
        DeviceKeyFixture device = new DeviceKeyFixture();

        DeviceKey key = parser.parse(spki(device));

        assertThat(key.base64()).isEqualTo(spki(device));
        assertThat(key.spkiBase64()).isEqualTo(spki(device));
        assertThat(key.keyId()).isEqualTo(device.keyId()).matches("[0-9a-f]{64}");
    }

    @Test
    void readsTheRawKeyOfOlderAppsAsTheSameCanonicalSpkiKey() {
        DeviceKeyFixture device = new DeviceKeyFixture();

        DeviceKey key = parser.parse(device.publicKeyBase64());

        assertThat(key.base64()).isEqualTo(device.spkiPublicKeyBase64());
        assertThat(key.keyId()).isEqualTo(device.keyId());
        byte[] signature = Base64.getDecoder().decode(device.sign("hello"));
        assertThat(key.verify("hello".getBytes(StandardCharsets.UTF_8), signature)).isTrue();
    }

    @Test
    void refusesAnSpkiKeyOfAnotherAlgorithm() {
        byte[] x25519 = Base64.getDecoder().decode(new DeviceKeyFixture().spkiPublicKeyBase64());
        x25519[8] = 0x6e;

        assertThatThrownBy(() -> parser.parse(Base64.getEncoder().encodeToString(x25519)))
                .isInstanceOf(InvalidExchangeRequestException.class);
    }

    @Test
    void theParsedKeyVerifiesTheSignaturesOfItsOwner() {
        for (int i = 0; i < 20; i++) {
            DeviceKeyFixture device = new DeviceKeyFixture();
            DeviceKey key = parser.parse(spki(device));
            byte[] signature = Base64.getDecoder().decode(device.sign("hello"));

            assertThat(key.verify("hello".getBytes(StandardCharsets.UTF_8), signature)).isTrue();
        }
    }

    @Test
    void theParsedKeyRejectsAnotherMessageOrAnotherKey() {
        DeviceKeyFixture device = new DeviceKeyFixture();
        DeviceKey key = parser.parse(spki(device));
        byte[] signature = Base64.getDecoder().decode(device.sign("hello"));
        byte[] other = Base64.getDecoder().decode(new DeviceKeyFixture().sign("hello"));

        assertThat(key.verify("bye".getBytes(StandardCharsets.UTF_8), signature)).isFalse();
        assertThat(key.verify("hello".getBytes(StandardCharsets.UTF_8), other)).isFalse();
        assertThat(key.verify("hello".getBytes(StandardCharsets.UTF_8), new byte[3])).isFalse();
    }

    @Test
    void refusesAKeyThatIsNotBase64() {
        assertThatThrownBy(() -> parser.parse("not base64 ##"))
                .isInstanceOf(InvalidExchangeRequestException.class).hasMessageContaining("devicePublicKey");
    }

    @Test
    void refusesAKeyThatIsNot32Bytes() {
        String tooShort = Base64.getEncoder().encodeToString(new byte[31]);
        String tooLong = Base64.getEncoder().encodeToString(new byte[44]);

        assertThatThrownBy(() -> parser.parse(tooShort)).isInstanceOf(InvalidExchangeRequestException.class);
        assertThatThrownBy(() -> parser.parse(tooLong)).isInstanceOf(InvalidExchangeRequestException.class);
    }

    @Test
    void theErrorNeverEchoesTheValueSent() {
        assertThatThrownBy(() -> parser.parse("secret-looking-value##"))
                .hasMessageNotContaining("secret-looking-value");
    }

    @Test
    void decodesASignatureAndTurnsGarbageIntoNothingAKeyCanVerify() {
        DeviceKeyFixture device = new DeviceKeyFixture();
        DeviceKey key = parser.parse(spki(device));
        byte[] message = "hello".getBytes(StandardCharsets.UTF_8);

        assertThat(parser.decodeSignature(" " + device.sign("hello") + " ")).hasSize(64);
        assertThat(key.verify(message, parser.decodeSignature(device.sign("hello")))).isTrue();
        assertThat(parser.decodeSignature("not base64 ##")).isEmpty();
        assertThat(key.verify(message, parser.decodeSignature("not base64 ##"))).isFalse();
    }

    @Test
    void readsTheStoredLegacyRawKeyAsTheSameKeyIdAsItsSpki() {
        DeviceKeyFixture device = new DeviceKeyFixture();

        DeviceKey stored = parser.parseStoredRaw(device.publicKeyBase64());
        DeviceKey canonical = parser.parse(spki(device));

        assertThat(stored.keyId()).isEqualTo(canonical.keyId()).isEqualTo(device.keyId());
        assertThat(stored.base64()).isEqualTo(device.publicKeyBase64());
        byte[] signature = Base64.getDecoder().decode(device.sign("hello"));
        assertThat(stored.verify("hello".getBytes(StandardCharsets.UTF_8), signature)).isTrue();
    }

    @Test
    void parseStoredRawRejectsAKeyThatIsNot32Bytes() {
        String tooShort = Base64.getEncoder().encodeToString(new byte[31]);
        String tooLong = Base64.getEncoder().encodeToString(new byte[33]);

        assertThatThrownBy(() -> parser.parseStoredRaw(tooShort))
                .isInstanceOf(InvalidExchangeRequestException.class);
        assertThatThrownBy(() -> parser.parseStoredRaw(tooLong))
                .isInstanceOf(InvalidExchangeRequestException.class);
    }

    @Test
    void parseStoredRawRejectsAKeyThatIsNotBase64() {
        assertThatThrownBy(() -> parser.parseStoredRaw("not base64 ##"))
                .isInstanceOf(InvalidExchangeRequestException.class);
    }

    @Test
    void parseStoredRawRejectsANonCanonicalEncodingOfA32ByteKey() {
        assertThatThrownBy(() -> parser.parseStoredRaw(nonCanonical32Bytes()))
                .isInstanceOf(InvalidExchangeRequestException.class);
    }

    @Test
    void parseRejectsANonCanonicalEncodingOfA32ByteKey() {
        assertThatThrownBy(() -> parser.parse(nonCanonical32Bytes()))
                .isInstanceOf(InvalidExchangeRequestException.class)
                .hasMessageContaining("devicePublicKey");
    }

    private String nonCanonical32Bytes() {
        String canonical = Base64.getEncoder().encodeToString(new byte[32]);
        char[] chars = canonical.toCharArray();
        chars[canonical.indexOf('=') - 1] = 'B';
        return new String(chars);
    }

    private String spki(DeviceKeyFixture device) {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = Base64.getDecoder().decode(device.publicKeyBase64());
        byte[] value = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, value, prefix.length, raw.length);
        return Base64.getEncoder().encodeToString(value);
    }
}
