package com.utn.tpi.roadmap.clients.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/** Validación del contexto que impide compartir tokens entre destinos. */
class TechnicalTokenTargetTest {

    @Test
    void trimsConfirmedAudienceAndScope() {
        TechnicalTokenTarget target = new TechnicalTokenTarget(" accounting ", " lives.read ");

        assertThat(target.audience()).isEqualTo("accounting");
        assertThat(target.scope()).isEqualTo("lives.read");
    }

    @Test
    void rejectsMissingAudienceOrScope() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TechnicalTokenTarget(" ", "scope"))
                .withMessageContaining("audience");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TechnicalTokenTarget("audience", ""))
                .withMessageContaining("scope");
    }
}
