package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CourseCohortIdsTest {

    @Test
    @DisplayName("A canonical identifier is returned in lower case, and an absent one stays absent")
    void normalizesCanonicalText() {
        assertThat(CourseCohortIds.canonical("0F6E2A4B-1C2D-4E5F-8A9B-0C1D2E3F4A5B"))
                .isEqualTo("0f6e2a4b-1c2d-4e5f-8a9b-0c1d2e3f4a5b");
        assertThat(CourseCohortIds.canonical(null)).isNull();
    }

    @Test
    @DisplayName("Text that is not a canonical UUID is rejected as a validation error")
    void rejectsAnythingButCanonicalUuid() {
        assertThatThrownBy(() -> CourseCohortIds.canonical("")).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> CourseCohortIds.canonical("not-a-uuid")).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> CourseCohortIds.canonical("0f6e2a4b1c2d4e5f8a9b0c1d2e3f4a5b"))
                .isInstanceOf(ValidationException.class);
    }
}
