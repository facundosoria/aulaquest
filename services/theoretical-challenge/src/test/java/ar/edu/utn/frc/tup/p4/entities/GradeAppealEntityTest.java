package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU122-CA8 - La apelacion protege su estado: una vez resuelta no se vuelve a resolver, aunque el servicio
 * no lo hubiera mirado antes.
 */
class GradeAppealEntityTest {

    private static final Instant NOW = Instant.parse("2026-10-24T12:00:00Z");

    private static GradeAppealEntity pending() {
        return new GradeAppealEntity(UUID.randomUUID(), UUID.randomUUID(), "student-1", "motivo",
                new BigDecimal("10.00"), NOW);
    }

    @Test
    @DisplayName("HU122-CA8: una apelacion mantenida no se puede modificar despues")
    void anUpheldAppealCannotBeModified() {
        final GradeAppealEntity appeal = pending();
        appeal.uphold("prof", "Se mantiene la nota", NOW);

        assertThatThrownBy(() -> appeal.modify(new BigDecimal("20.00"), "prof", "Cambio de idea", NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThat(appeal.getStatus()).isEqualTo(AppealStatus.UPHELD);
        assertThat(appeal.getNewPoints()).isNull();
    }

    @Test
    @DisplayName("HU122-CA8: una apelacion modificada no se puede mantener despues")
    void aModifiedAppealCannotBeUpheld() {
        final GradeAppealEntity appeal = pending();
        appeal.modify(new BigDecimal("20.00"), "prof", "Tenias razon", NOW);

        assertThatThrownBy(() -> appeal.uphold("prof", "Se mantiene la nota", NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThat(appeal.getStatus()).isEqualTo(AppealStatus.MODIFIED);
        assertThat(appeal.getNewPoints()).isEqualByComparingTo("20.00");
    }
}
