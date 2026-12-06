package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.AffectedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemImpactResponse;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D23 (D-B): el impacto por pregunta suma el de las copias anteriores que el PUT tambien corrige.
 */
class RecalculationImpactMergeTest {

    private static final UUID COURSE = UUID.randomUUID();

    @Test
    @DisplayName("D23 (D-B): suma las entregas, une los contenidos y recalcula si alguna copia recalcula")
    void sumsSubmissionsAndJoinsContents() {
        final UUID current = UUID.randomUUID();
        final UUID earlier = UUID.randomUUID();
        final ItemImpactResponse own = new ItemImpactResponse(EditClassification.ERRATUM, 0, 0,
                List.of(new AffectedContentResponse(current, COURSE, 0)));
        final ItemImpactResponse older = new ItemImpactResponse(EditClassification.RECALCULATION, 2, 0,
                List.of(new AffectedContentResponse(earlier, COURSE, 2)));

        final ItemImpactResponse merged = RecalculationImpactEstimator.merge(own, older);

        assertThat(merged.editClassification()).isEqualTo(EditClassification.RECALCULATION);
        assertThat(merged.estimatedSubmissions()).isEqualTo(2);
        assertThat(merged.affectedContents()).extracting(AffectedContentResponse::contentId)
                .containsExactly(earlier, current);
    }

    @Test
    @DisplayName("D23 (D-B): un contenido que aparece en las dos copias suma sus entregas una sola fila")
    void aSharedContentSumsItsSubmissionsInOneRow() {
        final UUID shared = UUID.randomUUID();
        final ItemImpactResponse first = new ItemImpactResponse(EditClassification.RECALCULATION, 1, 0,
                List.of(new AffectedContentResponse(shared, COURSE, 1)));
        final ItemImpactResponse second = new ItemImpactResponse(EditClassification.RECALCULATION, 2, 0,
                List.of(new AffectedContentResponse(shared, COURSE, 2)));

        final ItemImpactResponse merged = RecalculationImpactEstimator.merge(first, second);

        assertThat(merged.affectedContents()).singleElement()
                .extracting(AffectedContentResponse::submissions).isEqualTo(3);
        assertThat(merged.estimatedSubmissions()).isEqualTo(3);
    }
}
