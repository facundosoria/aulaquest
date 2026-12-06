package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlertRecipients;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("ManualAlertFingerprint Tests")
class ManualAlertFingerprintTest {

    private static final UUID S1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID S2 = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private static ManualAlertRequestDto request(String title, String message, ManualAlertRecipients recipients) {
        ManualAlertRequestDto dto = new ManualAlertRequestDto();
        dto.setTitle(title);
        dto.setMessage(message);
        dto.setRecipients(recipients);
        return dto;
    }

    private static String of(ManualAlertRequestDto dto, List<UUID> students) {
        return ManualAlertFingerprint.of("C1", dto, students);
    }

    @Test
    @DisplayName("is a 64 character lowercase hex SHA-256 and deterministic")
    void shapeAndDeterminism() {
        ManualAlertRequestDto dto = request("t", "m", ManualAlertRecipients.SELECTED);

        String hash = of(dto, List.of(S1));

        assertTrue(hash.matches("[0-9a-f]{64}"));
        assertEquals(hash, of(dto, List.of(S1)));
    }

    @Test
    @DisplayName("ignores the order of students and surrounding whitespace in title and message")
    void normalizesInput() {
        String a = of(request("t", "m", ManualAlertRecipients.SELECTED), List.of(S1, S2));
        String b = of(request("  t ", " m  ", ManualAlertRecipients.SELECTED), List.of(S2, S1));

        assertEquals(a, b);
    }

    @Test
    @DisplayName("text moved between title and message changes the result")
    void lengthPrefixPreventsAmbiguity() {
        String a = of(request("ab", "c", ManualAlertRecipients.ALL_COURSE), List.of());
        String b = of(request("a", "bc", ManualAlertRecipients.ALL_COURSE), List.of());

        assertNotEquals(a, b);
    }

    @Test
    @DisplayName("course, recipients and chosen students all take part in the fingerprint")
    void everyPartMatters() {
        ManualAlertRequestDto dto = request("t", "m", ManualAlertRecipients.SELECTED);
        String base = of(dto, List.of(S1));

        assertNotEquals(base, ManualAlertFingerprint.of("C2", dto, List.of(S1)));
        assertNotEquals(base, of(request("t", "m", ManualAlertRecipients.ALL_COURSE), List.of(S1)));
        assertNotEquals(base, of(dto, List.of(S1, S2)));
    }
}
