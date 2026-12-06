package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.RankingVisibility;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Configuración del ranking para una cohorte.
 * @param visibility detalle permitido al alumno
 * @param order criterio de orden del ranking del curso
 * @param compactHiddenFields campos ocultos en la vista compacta
 * @param fullHiddenFields campos ocultos en completa; NAME se ignora
 * @param rules umbrales nuevos; null para conservar los actuales
 */
public record RankingSettings(@NotNull @JsonProperty("visibility") RankingVisibility visibility,
                              @NotNull @JsonProperty("order") RankingOrder order,
                              @JsonProperty("compact_hidden_fields") Set<RankingField> compactHiddenFields,
                              @JsonProperty("full_hidden_fields") Set<RankingField> fullHiddenFields,
                              @Valid @JsonProperty("rules") Rules rules) {
    /** Ajustes de un curso sin preferencias guardadas. */
    public static final RankingSettings DEFAULT = new RankingSettings(RankingVisibility.COMPACT, RankingOrder.XP);

    /**
     * Condiciones académicas que se aplican dentro de las zonas del ranking.
     * @param maxLostLives máximo de vidas perdidas para promoción
     * @param promotionPct porcentaje mínimo de obligatorios aprobados para promoción
     * @param riskPct porcentaje por debajo del cual se considera al alumno en riesgo
     */
    public record Rules(@Min(0) @JsonProperty("max_lost_lives") int maxLostLives,
                        @Min(0) @Max(Rules.FULL_PERCENTAGE) @JsonProperty("promotion_pct") int promotionPct,
                        @Min(0) @Max(Rules.FULL_PERCENTAGE) @JsonProperty("risk_pct") int riskPct) {
        /** Máximo porcentaje de desafíos obligatorios aprobados. */
        private static final int FULL_PERCENTAGE = 100;

        /** Umbrales para cursos sin condiciones personalizadas. */
        public static final Rules DEFAULT = new Rules(0, FULL_PERCENTAGE, FULL_PERCENTAGE);

        /**
         * Lee un conjunto completo de umbrales enteros.
         * @param lives máximo de vidas perdidas para promoción
         * @param promotion porcentaje mínimo para promoción
         * @param risk porcentaje excluyente para riesgo
         * @return umbrales pedidos
         */
        @JsonCreator
        public static Rules fromJson(@JsonProperty(value = "max_lost_lives", required = true) BigDecimal lives,
                                     @JsonProperty(value = "promotion_pct", required = true) BigDecimal promotion,
                                     @JsonProperty(value = "risk_pct", required = true) BigDecimal risk) {
            if (lives == null || promotion == null || risk == null) {
                throw new IllegalArgumentException("Se requieren los tres umbrales del ranking");
            }
            return new Rules(lives.intValueExact(), promotion.intValueExact(), risk.intValueExact());
        }
    }

    /**
     * Construye ajustes sin cambios sobre los umbrales.
     * @param requestedVisibility modo visible para el alumno
     * @param requestedOrder criterio de orden
     * @param compact campos ocultos en la vista compacta
     * @param full campos ocultos en la vista completa
     */
    public RankingSettings(RankingVisibility requestedVisibility, RankingOrder requestedOrder,
                           Set<RankingField> compact, Set<RankingField> full) {
        this(requestedVisibility, requestedOrder, compact, full, null);
    }
    /** Normaliza las colecciones opcionales enviadas por clientes anteriores. */
    @SuppressWarnings("PMD.UnusedAssignment")
    public RankingSettings {
        compactHiddenFields = compactHiddenFields == null ? Set.of() : Set.copyOf(compactHiddenFields);
        fullHiddenFields = fullHiddenFields == null ? Set.of() : fullHiddenFields.stream()
                .filter(field -> field != RankingField.NAME).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Construye ajustes sin campos ocultos.
     * @param requestedVisibility modo visible para el alumno
     * @param requestedOrder criterio de orden
     */
    public RankingSettings(RankingVisibility requestedVisibility, RankingOrder requestedOrder) {
        this(requestedVisibility, requestedOrder, Set.of(), Set.of());
    }

    /**
     * Campos ocultos para una vista concreta.
     * @param mode vista consultada
     * @return campos ocultos
     */
    public Set<RankingField> hiddenFieldsFor(RankingVisibility mode) {
        return mode == RankingVisibility.COMPACT ? compactHiddenFields : fullHiddenFields;
    }

    /** Campos de otros alumnos que el profesor puede ocultar. */
    public enum RankingField { NAME, LEVEL, XP, BADGES, PERCENTILE, STATE }
}
