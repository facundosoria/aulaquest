package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository.OpenAnswers;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU52 (CI-68) - Lo que una edicion no puede hacerle a una pregunta del mago (HU78): romper sus reglas,
 * ni (opcion C, elegida por el grupo) cambiar la correccion de una pregunta que un intento abierto ya
 * confirmo.
 */
class WizardContentGuardTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final long ITEM = 7L;

    /** La version de la pregunta en el contenido del mago. */
    private static final long SHOWN = 70L;

    private static final JsonNode FOUR_OPTIONS = MAPPER.readTree("{\"options\":[\"a\",\"b\",\"c\",\"d\"]}");

    private static final JsonNode KEY_FIX = MAPPER.readTree("{\"correct_index\":2}");

    private final ContentRepository contents = mock(ContentRepository.class);

    private final DraftAttemptRepository drafts = mock(DraftAttemptRepository.class);

    private final ItemRepository items = mock(ItemRepository.class);

    private final WizardContentGuard guard = new WizardContentGuard(contents, drafts, items,
            new WizardQuizRules(MAPPER), MAPPER);

    private void inAWizard(final boolean wizard) {
        when(contents.existsActiveContentUsingItemInQuizMode(ITEM, QuizMode.WIZARD)).thenReturn(wizard);
    }

    private void openDrafts(final String... answers) {
        when(drafts.openAnswersUsingItem(ITEM, QuizMode.WIZARD)).thenReturn(Arrays.stream(answers)
                .map(saved -> new OpenAnswers(saved, SHOWN)).toList());
    }

    private void fixTheKey() {
        guard.check(ITEM, ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, KEY_FIX, EditClassification.RECALCULATION);
    }

    @Test
    @DisplayName("HU52 (CI-68, HU78) - en un cuestionario del mago, pesos o penalizacion se rechazan con 409 y la clave del mago")
    void aWizardQuestionCannotGainPartialScoringOrAPenalty() {
        inAWizard(true);

        assertThatThrownBy(() -> guard.check(ITEM, ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS,
                MAPPER.readTree("{\"correct_index\":0,\"weights\":[50,50,0,0]}"), EditClassification.RECALCULATION))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode().value()).isEqualTo(409);
                    assertThat(ex.getReason()).isEqualTo("quiz_mode: content.wizard.single_correct");
                });
        assertThatThrownBy(() -> guard.check(ITEM, ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS,
                MAPPER.readTree("{\"correct_index\":0,\"scoring\":{\"mode\":\"SINGLE\",\"floor\":-100}}"),
                EditClassification.RECALCULATION))
                .hasMessageContaining("quiz_mode: content.wizard.penalty_not_allowed");
    }

    @Test
    @DisplayName("HU52 (CI-68, opcion C) - arreglar la clave de una pregunta que un intento abierto ya confirmo da 409")
    void fixingAKeyAlreadyConfirmedByAnOpenAttemptIsRejected() {
        inAWizard(true);
        openDrafts("[{\"item_version_id\":71,\"response\":{\"selected_index\":0}},"
                + "{\"item_version_id\":70,\"response\":{\"selected_index\":1}}]");

        assertThatThrownBy(this::fixTheKey)
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode().value()).isEqualTo(409);
                    assertThat(ex.getReason()).isEqualTo("quiz_mode: content.wizard.attempts_in_progress");
                });
    }

    @Test
    @DisplayName("HU52 (CI-68, opcion C) - la pregunta se bloquea antes de mirar los borradores")
    void theQuestionIsLockedBeforeReadingTheDrafts() {
        inAWizard(true);
        openDrafts();

        fixTheKey();

        final InOrder order = inOrder(items, drafts);
        order.verify(items).lockForEdit(ITEM);
        order.verify(drafts).openAnswersUsingItem(ITEM, QuizMode.WIZARD);
    }

    @Test
    @DisplayName("HU52 (CI-68, opcion C) - si los intentos abiertos todavia no llegaron a la pregunta, la clave se arregla")
    void aKeyNoOpenAttemptConfirmedYetCanBeFixed() {
        inAWizard(true);
        openDrafts(null, "[]", "[{\"item_version_id\":71,\"response\":{\"selected_index\":0}}]");

        assertThatCode(this::fixTheKey).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("HU52 (CI-68, opcion C) - un borrador ilegible cuenta como confirmado: ante la duda no se cambia la clave")
    void anUnreadableDraftBlocksTheFix() {
        inAWizard(true);
        openDrafts("no es json");

        assertThatThrownBy(this::fixTheKey).hasMessageContaining("content.wizard.attempts_in_progress");
    }

    @Test
    @DisplayName("HU52 (CI-68, opcion C) - una errata se permite aunque un intento abierto ya haya confirmado la pregunta")
    void anErratumIsAlwaysAllowed() {
        assertThatCode(() -> guard.check(ITEM, ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, KEY_FIX,
                EditClassification.ERRATUM)).doesNotThrowAnyException();
        verify(contents, never()).existsActiveContentUsingItemInQuizMode(anyLong(), any());
        verify(items, never()).lockForEdit(anyLong());
    }

    @Test
    @DisplayName("HU52 (CI-68, HU78) - fuera de un cuestionario del mago, cualquier edicion valida se acepta sin bloquear nada")
    void outsideAWizardNothingIsChecked() {
        inAWizard(false);

        assertThatCode(() -> guard.check(ITEM, ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS,
                MAPPER.readTree("{\"correct_index\":0,\"weights\":[50,50,0,0]}"), EditClassification.RECALCULATION))
                .doesNotThrowAnyException();
        verify(items, never()).lockForEdit(anyLong());
        verify(drafts, never()).openAnswersUsingItem(anyLong(), any());
    }

    @Test
    @DisplayName("HU52 (CI-68, opcion C) - sin intentos abiertos, la clave de una pregunta del mago se arregla")
    void withoutOpenAttemptsTheKeyCanBeFixed() {
        inAWizard(true);
        when(drafts.openAnswersUsingItem(ITEM, QuizMode.WIZARD)).thenReturn(List.of());

        assertThatCode(this::fixTheKey).doesNotThrowAnyException();
    }
}
