package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** HU48 #4830 (CI-73): un contenido IMMEDIATE nunca pasa a esperar a un profesor por una edicion. */
class ImmediateContentGuardTest {

    private final ContentRepository contents = mock(ContentRepository.class);
    private final ImmediateContentGuard guard = new ImmediateContentGuard(contents);

    @Test
    @DisplayName("HU48 CA3 (CI-73): pasar a OPEN_ANSWER una pregunta de un contenido IMMEDIATE da 409 con clave i18n")
    void ci73TeacherReviewInAnImmediateContentIsRejected() {
        when(contents.existsActiveContentUsingItem(7L, CorrectionMode.IMMEDIATE)).thenReturn(true);

        assertThatThrownBy(() -> guard.check(7L, ItemType.OPEN_ANSWER))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("type: item.edit.teacher_review_in_immediate_content");
                });
    }

    @Test
    @DisplayName("HU48 (CI-73): pasar a OPEN_ANSWER una pregunta que no esta en un contenido IMMEDIATE se permite")
    void ci73TeacherReviewOutsideImmediateContentsIsAllowed() {
        when(contents.existsActiveContentUsingItem(7L, CorrectionMode.IMMEDIATE)).thenReturn(false);

        assertThatCode(() -> guard.check(7L, ItemType.OPEN_ANSWER)).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "HU48 (CI-73): {0} no espera a un profesor y no consulta los contenidos")
    @EnumSource(value = ItemType.class, names = "OPEN_ANSWER", mode = EnumSource.Mode.EXCLUDE)
    void ci73AutoGradedTypesAreAlwaysAllowed(final ItemType type) {
        assertThatCode(() -> guard.check(7L, type)).doesNotThrowAnyException();
        verifyNoInteractions(contents);
    }
}
