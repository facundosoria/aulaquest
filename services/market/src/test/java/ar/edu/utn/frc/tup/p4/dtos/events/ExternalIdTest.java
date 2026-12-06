package ar.edu.utn.frc.tup.p4.dtos.events;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExternalIdTest {

    @ParameterizedTest
    @ValueSource(strings = {"c73e1c66-419b-4b21-b0db-6e65b7f1165d", "C73E1C66-419B-4B21-B0DB-6E65B7F1165D",
        "00000000-0000-0000-0000-000000000000"})
    @DisplayName("A canonical UUID, in either case, is a UUID")
    void isUuid_should_acceptTheCanonicalForm(String value) {
        assertThat(ExternalId.isUuid(value)).isTrue();
        assertThat(ExternalId.requireUuid("studentId", value)).isEqualTo(value);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "student-1", "12345", "1-1-1-1-1", "c73e1c66419b4b21b0db6e65b7f1165d",
        "c73e1c66-419b-4b21-b0db-6e65b7f1165", "c73e1c66-419b-4b21-b0db-6e65b7f1165dd",
        "g73e1c66-419b-4b21-b0db-6e65b7f1165d", " c73e1c66-419b-4b21-b0db-6e65b7f1165d"})
    @DisplayName("Anything but a canonical UUID is rejected, naming the field")
    void requireUuid_should_rejectNonCanonicalValues(String value) {
        assertThat(ExternalId.isUuid(value)).isFalse();
        assertThatThrownBy(() -> ExternalId.requireUuid("courseId", value))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("courseId");
    }

    @Test
    @DisplayName("A null value is not a UUID")
    void requireUuid_should_rejectNull() {
        assertThat(ExternalId.isUuid(null)).isFalse();
        assertThatThrownBy(() -> ExternalId.requireUuid("studentId", null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("studentId");
    }

    @Test
    @DisplayName("A canonical UUID is exactly the 36-character maximum and is accepted")
    void acceptsCanonicalUuid() {
        String uuid = UUID.randomUUID().toString();

        assertThat(uuid).hasSize(ExternalId.MAX_LENGTH);
        assertThat(ExternalId.requireOrderId(uuid)).isEqualTo(uuid);
    }

    @Test
    @DisplayName("A legacy numeric id is accepted")
    void acceptsLegacyNumericId() {
        assertThat(ExternalId.requireOrderId(String.valueOf(Long.MAX_VALUE))).isEqualTo(String.valueOf(Long.MAX_VALUE));
    }

    @Test
    @DisplayName("Null, blank or longer than 36 characters is rejected, naming the field")
    void rejectsInvalid() {
        assertThatThrownBy(() -> ExternalId.requireOrderId(null)).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("orderId");
        assertThatThrownBy(() -> ExternalId.require("courseId", "  ")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("courseId");
        assertThatThrownBy(() -> ExternalId.require("studentId", "x".repeat(37)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("studentId")
                .hasMessageContaining("36");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 36})
    @DisplayName("fits accepts up to 36 characters")
    void fitsUpTo36(int length) {
        assertThat(ExternalId.fits("x".repeat(length))).isTrue();
    }

    @Test
    @DisplayName("fits rejects null and 37 characters")
    void fitsRejectsNullAndLonger() {
        assertThat(ExternalId.fits(null)).isFalse();
        assertThat(ExternalId.fits("x".repeat(37))).isFalse();
    }
}
