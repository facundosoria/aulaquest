package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentDrawRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.DistributionMode;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reparto equitativo: con que conteo arranca cada pregunta de una regla equitativa al componer.
 */
class BalancedDistributionOffsetsTest {

    private static final BigDecimal POINTS = new BigDecimal("25.00");

    /** Un contenido con una regla y una pregunta por cada origen; la copia de cada una sale de ese origen. */
    private static ContentEntity content(final DistributionMode mode, final long... origins) {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "prof-1",
                Instant.parse("2026-11-10T00:00:00Z"));
        final ContentDrawRuleEntity rule = content.addDrawRule(1, 1, mode);
        for (int i = 0; i < origins.length; i++) {
            final ItemEntity copy = new ItemEntity();
            copy.setId(9000L + origins[i] * 10 + content.getItems().size());
            copy.setSourceItemId(origins[i]);
            final ItemVersionEntity version = new ItemVersionEntity();
            version.setItem(copy);
            content.addItem(version, i + 1, POINTS).setDrawRule(rule);
        }
        return content;
    }

    private static List<Integer> offsets(final ContentEntity content) {
        return content.getItems().stream().map(ContentItemEntity::getDistributionOffset).toList();
    }

    private static List<Long> effective(final ContentEntity content, final Map<Long, Long> received) {
        return content.getItems().stream().map(item -> item.effectiveCount(received)).toList();
    }

    @Test
    @DisplayName("Reparto equitativo: con 3 preguntas en 20 la nueva arranca en 20")
    void aNewQuestion_startsAtTheCountOfTheOthers() {
        final ContentEntity previous = content(DistributionMode.BALANCED, 1, 2, 3);
        final ContentEntity composed = content(DistributionMode.BALANCED, 1, 2, 3, 4);
        final Map<Long, Long> received = Map.of(1L, 20L, 2L, 20L, 3L, 20L);

        BalancedDistributionOffsets.assign(composed, previous, received);

        assertThat(offsets(composed)).containsExactly(0, 0, 0, 20);
        assertThat(effective(composed, received)).containsExactly(20L, 20L, 20L, 20L);
    }

    @Test
    @DisplayName("Reparto equitativo: si una de las que estaban va mas abajo, la nueva toma ese menor")
    void aNewQuestion_takesTheLowestCount() {
        final ContentEntity previous = content(DistributionMode.BALANCED, 1, 2, 3);
        final ContentEntity composed = content(DistributionMode.BALANCED, 1, 2, 3, 4);
        final Map<Long, Long> received = Map.of(1L, 20L, 2L, 20L, 3L, 19L);

        BalancedDistributionOffsets.assign(composed, previous, received);

        assertThat(effective(composed, received)).containsExactly(20L, 20L, 19L, 19L);
    }

    @Test
    @DisplayName("Reparto equitativo: las que siguen conservan su desplazamiento de la version anterior")
    void theCarriedQuestions_keepTheirOffset() {
        final ContentEntity previous = content(DistributionMode.BALANCED, 1, 2);
        previous.getItems().get(1).setDistributionOffset(5);
        final ContentEntity composed = content(DistributionMode.BALANCED, 1, 2, 3);
        final Map<Long, Long> received = Map.of(1L, 10L, 2L, 5L);

        BalancedDistributionOffsets.assign(composed, previous, received);

        assertThat(offsets(composed)).containsExactly(0, 5, 10);
        assertThat(effective(composed, received)).containsExactly(10L, 10L, 10L);
    }

    @Test
    @DisplayName("Reparto equitativo: una pregunta que vuelve con mas historia que el resto tambien arranca en el menor")
    void aReturningQuestion_withMoreHistory_startsAtTheLowest() {
        final ContentEntity previous = content(DistributionMode.BALANCED, 1, 2);
        final ContentEntity composed = content(DistributionMode.BALANCED, 1, 2, 3);
        final Map<Long, Long> received = Map.of(1L, 8L, 2L, 8L, 3L, 30L);

        BalancedDistributionOffsets.assign(composed, previous, received);

        assertThat(offsets(composed)).containsExactly(0, 0, -22);
        assertThat(effective(composed, received)).containsExactly(8L, 8L, 8L);
    }

    @Test
    @DisplayName("Reparto equitativo: si ninguna seguia en una regla, todas arrancan en 0")
    void aWhollyNewRule_startsEveryQuestionAtZero() {
        final ContentEntity previous = content(DistributionMode.BALANCED, 7);
        final ContentEntity composed = content(DistributionMode.BALANCED, 1, 2);
        final Map<Long, Long> received = Map.of(1L, 4L);

        BalancedDistributionOffsets.assign(composed, previous, received);

        assertThat(effective(composed, received)).containsExactly(0L, 0L);
    }

    @Test
    @DisplayName("Reparto equitativo: una regla al azar no recibe desplazamientos")
    void aRandomRule_isLeftAlone() {
        final ContentEntity previous = content(DistributionMode.RANDOM, 1);
        final ContentEntity composed = content(DistributionMode.RANDOM, 1, 2);

        BalancedDistributionOffsets.assign(composed, previous, Map.of(1L, 9L));

        assertThat(offsets(composed)).containsExactly(0, 0);
        assertThat(composed.hasBalancedRules()).isFalse();
    }
}
