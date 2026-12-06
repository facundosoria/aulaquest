package ar.edu.utn.frc.tup.p4.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU107-CA1 - HU13 / HU7289: los tipos diferidos se reconocen solo por el nombre exacto en mayusculas.
 */
class DeferredItemTypeTest {

    @Test
    @DisplayName("HU107-CA1 · HU13 · el nombre exacto devuelve el tipo diferido")
    void exactNameIsRecognised() {
        assertThat(DeferredItemType.named("CONVERSATION")).contains(DeferredItemType.CONVERSATION);
        assertThat(DeferredItemType.named("STRUCTURED_DEBATE")).contains(DeferredItemType.STRUCTURED_DEBATE);
    }

    @Test
    @DisplayName("HU107-CA1 · HU7289 · null, minusculas, espanol o con espacios no son un tipo diferido")
    void anythingElseIsNotRecognised() {
        assertThat(DeferredItemType.named(null)).isEmpty();
        assertThat(DeferredItemType.named("conversation")).isEmpty();
        assertThat(DeferredItemType.named("conversacion")).isEmpty();
        assertThat(DeferredItemType.named(" CONVERSATION ")).isEmpty();
        assertThat(DeferredItemType.named("MULTIPLE_CHOICE")).isEmpty();
    }
}
