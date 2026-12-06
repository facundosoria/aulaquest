package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * HU51 (CI-54, CI-66): el orden de los rechazos de una edicion y la confirmacion del recalculo.
 */
@ExtendWith(MockitoExtension.class)
class ItemEditGuardsTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final ItemVersionView EDITED = new ItemVersionView(ItemType.MULTIPLE_CHOICE, "Pregunta",
            MAPPER.readTree("{\"options\":[\"a\",\"b\"],\"option_ids\":[\"a\",\"b\"]}"),
            MAPPER.readTree("{\"correct_index\":1}"));

    @Mock
    private ArchivedCourseGuard archivedCourseGuard;

    @Mock
    private ImmediateContentGuard immediateContentGuard;

    @Mock
    private WizardContentGuard wizardContentGuard;

    @Spy
    private OptionReuseDetector optionReuseDetector = new OptionReuseDetector();

    @InjectMocks
    private ItemEditGuards guards;

    @Test
    @DisplayName("HU51 CA2 (CI-66): un recalculo sin confirmar da 428; confirmado, pasa")
    void aRecalculationNeedsTheConfirmation() {
        assertThatThrownBy(() -> guards.requireConfirmation(EditClassification.RECALCULATION, null))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_RECALCULATION_NOT_CONFIRMED);
                    assertThat(ex.getStatusCode().value()).isEqualTo(428);
                    assertThat(ex.getReason()).isEqualTo(ItemEditGuards.CONFIRMATION_REQUIRED);
                });
        assertThatThrownBy(() -> guards.requireConfirmation(EditClassification.RECALCULATION, false))
                .isInstanceOf(TheoryException.class);
        assertThatCode(() -> guards.requireConfirmation(EditClassification.RECALCULATION, true)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("HU51 CA2: una errata no pide confirmacion")
    void anErratumNeedsNoConfirmation() {
        assertThatCode(() -> guards.requireConfirmation(EditClassification.ERRATUM, null)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("HU51 (CI-54): el curso archivado se mira primero; si rechaza, no se corre ningun otro guard")
    void theArchivedCourseIsCheckedFirst() {
        doThrow(new TheoryException(TheoryErrorCode.THEORY_ITEM_COURSE_ARCHIVED, ArchivedCourseGuard.REJECTION))
                .when(archivedCourseGuard).check(7L);

        assertThatThrownBy(() -> guards.rejectUneditable(7L, List.of(), EDITED, EditClassification.ERRATUM, false))
                .isInstanceOf(TheoryException.class);
        verify(immediateContentGuard, never()).check(anyLong(), any());
    }

    @Test
    @DisplayName("Bolsa de preguntas: una abierta puede editarse dentro de una regla; el modo lo decide cada intento")
    void aTeacherReviewedEditIsNotRejectedForAPool() {
        final ItemVersionView openAnswer = new ItemVersionView(ItemType.OPEN_ANSWER, "Explique",
                MAPPER.readTree("{}"), MAPPER.readTree("{\"keywords\":[\"a\"]}"));

        assertThatCode(() -> guards.rejectUneditable(7L, List.of(), openAnswer, EditClassification.ERRATUM, false))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("HU51: la vista del impacto usa el guard del mago sin bloqueo; el PUT, con bloqueo")
    void thePreviewDoesNotLock() {
        guards.rejectUneditable(7L, List.of(), EDITED, EditClassification.RECALCULATION, true);
        guards.rejectUneditable(7L, List.of(), EDITED, EditClassification.RECALCULATION, false);

        final InOrder order = inOrder(archivedCourseGuard, immediateContentGuard, wizardContentGuard);
        order.verify(archivedCourseGuard).check(7L);
        order.verify(immediateContentGuard).check(7L, ItemType.MULTIPLE_CHOICE);
        order.verify(wizardContentGuard).preview(7L, ItemType.MULTIPLE_CHOICE, EDITED.payload(), EDITED.criterion(),
                EditClassification.RECALCULATION);
        order.verify(wizardContentGuard).check(7L, ItemType.MULTIPLE_CHOICE, EDITED.payload(), EDITED.criterion(),
                EditClassification.RECALCULATION);
    }
}
