package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.models.ChestAttemptState;
import com.utn.tpi.roadmap.models.ChestRewardStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.TenantId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Tabla {@code chest_attempt}. Guarda el reparto en el servidor para que el navegador
 * nunca conozca una carta antes de elegirla. Su id es el {@code attempt_id} de Accounting.
 */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "chest_attempt")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class ChestAttemptEntity extends BaseEntity {

    /** Separador de los símbolos en {@link #cards}. */
    private static final String CARD_SEPARATOR = ",";

    /** Organization that owns this attempt. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Cohorte (Courses, courseCohortId). */
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /** Alumno dueño del intento. */
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Etapa del intento. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChestAttemptState state;

    /** Símbolos en el orden repartido; null hasta que el alumno empieza. */
    @Column
    private String cards;

    /** Posición de la primera carta elegida. */
    @Column(name = "first_index")
    private Short firstIndex;

    /** Posición de la segunda carta elegida. */
    @Column(name = "second_index")
    private Short secondIndex;

    /** Estado del premio. */
    @Enumerated(EnumType.STRING)
    @Column(name = "reward_status", nullable = false)
    private ChestRewardStatus rewardStatus;

    /** Monedas ganadas, fijadas al momento de ganar. */
    @Column(name = "reward_amount")
    private BigDecimal rewardAmount;

    /** Asiento de Accounting. */
    @Column(name = "ledger_entry_id")
    private String ledgerEntryId;

    /** Saldo que dejó el asiento. */
    @Column(name = "balance_after")
    private BigDecimal balanceAfter;

    /** Momento en que el intento terminó. */
    @Column(name = "resolved_at")
    private Instant resolvedAt;

    /**
     * Guarda el reparto.
     * @param dealt símbolos en orden de posición
     */
    public void deal(List<String> dealt) {
        this.cards = String.join(CARD_SEPARATOR, dealt);
        this.state = ChestAttemptState.DEALT;
    }

    /**
     * Símbolo de una posición repartida.
     * @param index posición
     * @return símbolo de esa carta
     */
    public String symbolAt(int index) {
        return cards.split(CARD_SEPARATOR)[index];
    }

    /**
     * Símbolo que el alumno ya puede ver: la última carta que eligió.
     * @return símbolo de la segunda carta si la hay, o el de la primera
     */
    public String lastSymbol() {
        return symbolAt(secondIndex == null ? firstIndex : secondIndex);
    }
}
