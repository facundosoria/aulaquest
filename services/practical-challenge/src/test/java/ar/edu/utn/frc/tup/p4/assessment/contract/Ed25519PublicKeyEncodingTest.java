package ar.edu.utn.frc.tup.p4.assessment.contract;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Base64;

import org.junit.jupiter.api.Test;

class Ed25519PublicKeyEncodingTest {

    private static final String RAW_PUBLIC_KEY_BASE64 = "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=";
    private static final String SPKI_PUBLIC_KEY_BASE64 = "MCowBQYDK2VwAyEAF23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=";

    @Test
    void convertsThePairingRawKeyToTheSharedSpkiEncoding() {
        assertEquals(SPKI_PUBLIC_KEY_BASE64,
                Ed25519PublicKeyEncoding.rawToSpkiBase64ForStoredRecordCompatibility(RAW_PUBLIC_KEY_BASE64));
    }

    @Test
    void rejectsMalformedOrNonCanonicalRawKeyEncodings() {
        assertThrows(IllegalArgumentException.class,
                () -> Ed25519PublicKeyEncoding.rawToSpkiBase64ForStoredRecordCompatibility("not-base64"));
        assertThrows(IllegalArgumentException.class,
                () -> Ed25519PublicKeyEncoding.rawToSpkiBase64ForStoredRecordCompatibility("AA=="));
        assertThrows(IllegalArgumentException.class,
                () -> Ed25519PublicKeyEncoding.rawToSpkiBase64ForStoredRecordCompatibility(RAW_PUBLIC_KEY_BASE64.replace("=", "")));
    }

    @Test
    void rejectsAMissingOrBlankRawKeyWithAnIllegalArgument() {
        assertThrows(IllegalArgumentException.class,
                () -> Ed25519PublicKeyEncoding.rawToSpkiBase64ForStoredRecordCompatibility(null));
        assertThrows(IllegalArgumentException.class,
                () -> Ed25519PublicKeyEncoding.rawToSpkiBase64ForStoredRecordCompatibility("  "));
    }

    @Test
    void readsTheRawKeyBackFromTheSharedSpkiEncoding() {
        byte[] spki = Base64.getDecoder().decode(SPKI_PUBLIC_KEY_BASE64);

        assertTrue(Ed25519PublicKeyEncoding.isSpki(spki));
        assertArrayEquals(Base64.getDecoder().decode(RAW_PUBLIC_KEY_BASE64),
                Ed25519PublicKeyEncoding.spkiToRaw(spki));
    }

    @Test
    void doesNotTakeAnotherAlgorithmOrSizeForAnEd25519Spki() {
        byte[] x25519 = Base64.getDecoder().decode(SPKI_PUBLIC_KEY_BASE64);
        x25519[8] = 0x6e;

        assertFalse(Ed25519PublicKeyEncoding.isSpki(x25519));
        assertFalse(Ed25519PublicKeyEncoding.isSpki(new byte[44]));
        assertFalse(Ed25519PublicKeyEncoding.isSpki(Base64.getDecoder().decode(RAW_PUBLIC_KEY_BASE64)));
        assertFalse(Ed25519PublicKeyEncoding.isSpki(null));
        assertThrows(IllegalArgumentException.class, () -> Ed25519PublicKeyEncoding.spkiToRaw(x25519));
    }
}
