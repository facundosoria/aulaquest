package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeIconTier;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Value;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTOs de las insignias: catálogo del curso (HU-20) y vista del alumno (HU-22).
 */
@SuppressWarnings("PMD.CommentSize")
public interface BadgeDtos {

    /**
     * Alta o edición de una insignia del profesor (T-20.2). Un criterio fuera
     * del catálogo no se deserializa y responde 400.
     * @param name nombre visible, único en el curso
     * @param description descripción visible
     * @param type alcance: logro general o de un nodo
     * @param criterion criterio para ganarla
     * @param criterionValue valor del criterio; obligatorio en MIN_XP y LEVEL_REACHED
     * @param nodeId nodo del curso; obligatorio si es PER_NODE o SPECIFIC_MANDATORY_NODE
     * @param iconCode clave del ícono, del catálogo cerrado de insignias ({@code BadgeIconKey})
     * @param iconTier metal del ícono; opcional, sin él conserva sus colores
     */
    record BadgeRequest(@NotBlank @Size(max = BadgeValidation.NAME_MAX_LENGTH) String name,
                        @Size(max = BadgeValidation.DESCRIPTION_MAX_LENGTH) String description,
                        @NotNull BadgeType type,
                        @NotNull BadgeCriterion criterion,
                        @JsonProperty("criterion_value") Integer criterionValue,
                        @JsonProperty("node_id") UUID nodeId,
                        @NotBlank @JsonProperty("icon_code") String iconCode,
                        @JsonProperty("icon_tier") BadgeIconTier iconTier) {
    }

    /**
     * Insignia del catálogo vista por el profesor (T-20.2).
     * @param id insignia
     * @param origin SYSTEM (fija) o TEACHER (del curso)
     * @param type alcance
     * @param name nombre visible
     * @param description descripción visible
     * @param criterion criterio para ganarla
     * @param criterionValue valor del criterio, si lo pide
     * @param nodeId nodo, si apunta a uno
     * @param iconCode clave del ícono
     * @param iconTier metal del ícono, o null
     * @param hidden true si el profesor apagó esta insignia del sistema en el curso
     */
    record BadgeResponse(UUID id, BadgeOrigin origin, BadgeType type, String name, String description,
                         BadgeCriterion criterion, @JsonProperty("criterion_value") Integer criterionValue,
                         @JsonProperty("node_id") UUID nodeId,
                         @JsonProperty("icon_code") String iconCode,
                         @JsonProperty("icon_tier") BadgeIconTier iconTier,
                         boolean hidden) {

        /**
         * Arma la vista de una insignia del catálogo.
         * @param b insignia
         * @return la insignia en su vista
         */
        public static BadgeResponse of(BadgeEntity b) {
            return of(b, false);
        }

        /**
         * Arma la vista de una insignia indicando si está apagada en el curso.
         * @param b insignia
         * @param hidden si el profesor la apagó
         * @return la insignia en su vista
         */
        public static BadgeResponse of(BadgeEntity b, boolean hidden) {
            return new BadgeResponse(b.getId(), b.getOrigin(), b.getType(), b.getName(), b.getDescription(),
                    b.getCriterion(), b.getCriterionValue(), b.getNodeId(), b.getIconCode(),
                    b.getIconTier(), hidden);
        }
    }

    /**
     * Cuántos alumnos ganaron una insignia, para las estadísticas del profesor.
     * @param badgeId insignia
     * @param earned alumnos que la ganaron
     * @param totalStudents alumnos con matrícula activa en el curso
     */
    record BadgeStat(@JsonProperty("badge_id") UUID badgeId, long earned,
                     @JsonProperty("total_students") long totalStudents) {
    }

    /**
     * Apagar o volver a activar una insignia del sistema en el curso.
     * @param hidden {@code true} la apaga, {@code false} la vuelve a activar
     */
    record BadgeHiddenRequest(@NotNull Boolean hidden) {
    }

    /**
     * Insignias de un alumno en la cohorte (T-22.1).
     * @param earned ganadas, de la más reciente a la más vieja
     * @param pending todavía no ganadas, por nombre
     */
    record StudentBadges(List<StudentBadge> earned, List<StudentBadge> pending) {
    }

    /**
     * Una insignia vista por el alumno, con lo que necesita el front para
     * mostrarla sin cruzar con el catálogo.
     */
    @Value
    @Builder
    @JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY)
    class StudentBadge {

        /** Insignia del catálogo. */
        @JsonProperty("badge_id")
        private UUID badgeId;

        /** Nombre visible. */
        private String name;

        /** Descripción visible. */
        private String description;

        /** Clave del ícono que dibuja el front. */
        @JsonProperty("icon_code")
        private String iconCode;

        /** Metal del ícono; null conserva los colores originales. */
        @JsonProperty("icon_tier")
        private BadgeIconTier iconTier;

        /** Alcance: logro general o de un nodo. */
        private BadgeType type;

        /** Criterio para ganarla; null en las del sistema que no lo tienen. */
        private BadgeCriterion criterion;

        /** Valor del criterio, si lo pide (XP o nivel). */
        @JsonProperty("criterion_value")
        private Integer criterionValue;

        /** Nodo de la insignia, si apunta a uno. */
        @JsonProperty("node_id")
        private UUID nodeId;

        /** Momento del otorgamiento; null si está pendiente. */
        @JsonProperty("awarded_at")
        private Instant awardedAt;

        /** Nombre del nodo con el que se ganó, aunque ya no exista; null si no se guardó. */
        @JsonProperty("node_name")
        private String nodeName;

        /** Nombre de la unidad de ese nodo al ganarla. */
        @JsonProperty("unit_name")
        private String unitName;

        /**
         * Arma la vista de una insignia que el alumno todavía no ganó.
         * @param badge insignia del catálogo
         * @return la vista
         */
        public static StudentBadge pending(BadgeEntity badge) {
            return view(badge, null);
        }

        /**
         * Arma la vista de una insignia ganada, con el nodo como se llamaba al otorgarla.
         * @param badge insignia del catálogo
         * @param award otorgamiento del alumno
         * @return la vista
         */
        public static StudentBadge of(BadgeEntity badge, BadgeAwardEntity award) {
            return view(badge, award);
        }

        private static StudentBadge view(BadgeEntity badge, BadgeAwardEntity award) {
            return StudentBadge.builder()
                    .badgeId(badge.getId())
                    .name(badge.getName())
                    .description(badge.getDescription())
                    .iconCode(badge.getIconCode())
                    .iconTier(badge.getIconTier())
                    .type(badge.getType())
                    .criterion(badge.getCriterion())
                    .criterionValue(badge.getCriterionValue())
                    .nodeId(badge.getNodeId())
                    .awardedAt(award == null ? null : award.getAwardedAt())
                    .nodeName(award == null ? null : award.getNodeName())
                    .unitName(award == null ? null : award.getUnitName())
                    .build();
        }
    }
}
