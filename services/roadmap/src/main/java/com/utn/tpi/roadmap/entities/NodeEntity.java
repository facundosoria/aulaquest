package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.models.AgentLevel;
import com.utn.tpi.roadmap.models.AiMode;
import com.utn.tpi.roadmap.models.AiRoles;
import com.utn.tpi.roadmap.models.IconKey;
import com.utn.tpi.roadmap.models.ResourceType;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code node}.
 */
@Entity
@Table(name = "node")
@SQLRestriction("deleted_at IS NULL")
// Sólo escribe las columnas que cambiaron: una edición no pisa lo que otra
// transacción confirmó en el mismo nodo (por ejemplo la recuperación).
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
public class NodeEntity extends BaseEntity {

    /** Largo máximo de una clave de dificultad de PAR-01. */
    private static final int DIFFICULTY_MAX_LENGTH = 32;

    /** Largo máximo de la clave de bioma del front. */
    private static final int BIOME_MAX_LENGTH = 32;

    /** Largo máximo de la columna de efectos de ítem permitidos. */
    private static final int ALLOWED_ITEM_EFFECTS_MAX_LENGTH = 128;

    /** Column length of {@code ai_mode} (TUTOR, AGENT). */
    private static final int AI_MODE_MAX_LENGTH = 8;

    /** Column length of {@code agent_level} (ASSISTED, AGENTIC). */
    private static final int AGENT_LEVEL_MAX_LENGTH = 10;

    /** Sección que lo contiene. */
    @ManyToOne(optional = false)
    @JoinColumn(name = "section_id")
    private SectionEntity section;

    /** Tipo de nodo. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NodeType type;

    /** Nombre visible. */
    @Column(nullable = false)
    private String name;

    /** Posición dentro de la sección. */
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    /** Desafío en el motor de desafíos. */
    @Column(name = "challenge_id")
    private UUID challengeId;

    /** Obligatorio para promocionar. */
    @Column(nullable = false)
    private boolean mandatory;

    /** Cómo trata las vidas al iniciarse (T-15.4). */
    @Enumerated(EnumType.STRING)
    @Column(name = "lives_policy", nullable = false)
    private LivesPolicy livesPolicy = LivesPolicy.STANDARD;

    /** Cómo combina sus prerrequisitos (D-01). */
    @Enumerated(EnumType.STRING)
    @Column(name = "prerequisite_mode", nullable = false)
    private PrerequisiteMode prerequisiteMode = PrerequisiteMode.AND;

    /**
     * Disponible para iniciar. El profesor lo apaga a mano (T-01.4): el nodo
     * sigue visible y no toca el progreso ya alcanzado, solo bloquea el inicio.
     */
    @Column(nullable = false)
    private boolean available = true;

    /** Inicio de la ventana de disponibilidad; null = sin límite inferior. */
    @Column(name = "available_from")
    private Instant availableFrom;

    /** Fin de la ventana de disponibilidad; null = sin límite superior. */
    @Column(name = "available_until")
    private Instant availableUntil;

    /** Intentos permitidos; null = sin límite configurado. */
    @Column(name = "allowed_retries")
    private Integer allowedRetries;

    /** Tiempo límite en minutos; null = sin límite configurado. */
    @Column(name = "time_limit_minutes")
    private Integer timeLimitMinutes;

    /**
     * Efectos de ítem permitidos en el intento, separados por coma
     * ({@code ABSORB_FAILURE,XP_MULTIPLIER,COIN_MULTIPLIER}); {@code null} = sin
     * override (decide Motor), {@code ""} = ninguno. Los ítems de vida quedan
     * fuera: son consumibles fuera del intento.
     */
    @Column(name = "allowed_item_effects", length = ALLOWED_ITEM_EFFECTS_MAX_LENGTH)
    private String allowedItemEffects;

    /**
     * El docente fijó {@link #allowedItemEffects} con el contrato de
     * reemplazo. Una lista no vacía guardada antes solo estrechaba la
     * política del desafío: sin esta marca no se manda
     * {@code items_allowed=true} y el Motor sigue intersectando.
     */
    @Column(name = "item_effects_decided", nullable = false)
    private boolean itemEffectsDecided;

    /**
     * El nodo se apoya en IA; lo marca el profesor desde el editor.
     * {@code null} = sin override: la decisión vuelve al desafío y a la cohorte.
     */
    @Column(name = "uses_ai")
    private Boolean usesAi;

    /** How the AI helps; {@code null} = no choice (off or inherited). */
    @Enumerated(EnumType.STRING)
    @Column(name = "ai_mode", length = AI_MODE_MAX_LENGTH)
    private AiMode aiMode;

    /** Agent level; only set when {@link #aiMode} is {@code AGENT}. */
    @Enumerated(EnumType.STRING)
    @Column(name = "agent_level", length = AGENT_LEVEL_MAX_LENGTH)
    private AgentLevel agentLevel;

    /**
     * Asistentes que el nodo puede pedir ({@code TUTOR,CORRECTOR}); {@code null} = sin
     * override (hereda los del desafío), {@code ""} = ninguno.
     */
    @Column(name = "ai_roles", length = AiRoles.MAX_LENGTH)
    private String aiRoles;

    /**
     * El Motor dio de baja el desafío (T-32.1, HU-01 CA8). El gate responde
     * {@code challenge_unavailable}; se borra al cambiar el desafío del nodo.
     */
    @Column(name = "challenge_unavailable", nullable = false)
    private boolean challengeUnavailable;

    /**
     * Espejo del estado del desafío en el Motor: true si está publicado (o el nodo no
     * tiene desafío). El nodo abre solo si available y este espejo van juntos.
     */
    @Column(name = "challenge_published", nullable = false)
    private boolean challengePublished = true;

    /** Última vez que el barrido reconsultó al Motor por este nodo; ordena la rotación. */
    @Column(name = "challenge_published_checked_at")
    private Instant challengePublishedCheckedAt;

    /** Material de Courses que muestra el nodo de contenido (HU-04); sin FK. */
    @Column(name = "content_id")
    private UUID contentId;

    /** Ícono del profesor; null usa el default por tipo (HU-43). */
    @Enumerated(EnumType.STRING)
    @Column(name = "icon_key")
    private IconKey iconKey;

    /** Descripción visible del nodo (HU-41, T-41.2); null si no se informó. */
    @Column
    private String description;

    /** Clave de dificultad de PAR-01; el XP lo calcula el Motor. */
    @Column(length = DIFFICULTY_MAX_LENGTH)
    private String difficulty;

    /** Enlace externo del material en nodos de contenido; null si no hay. */
    @Column(name = "resource_url")
    private String resourceUrl;

    /** Tipo del material externo; null si no hay. */
    @Enumerated(EnumType.STRING)
    @Column(name = "resource_type")
    private ResourceType resourceType;

    /** Posición X en el editor gráfico del profesor; null usa el default. */
    @Column(name = "position_x")
    private Integer positionX;

    /** Posición Y en el editor gráfico del profesor; null usa el default. */
    @Column(name = "position_y")
    private Integer positionY;

    /** Bioma visual del nodo (clave del front para el mundo 3D); null usa el default. */
    @Column(length = BIOME_MAX_LENGTH)
    private String biome;

    /**
     * Arma el modelo.
     * @return el modelo
     */
    public Node toModel() {
        return Node.builder()
                .id(getId())
                .sectionId(section == null ? null : section.getId())
                .type(type)
                .name(name)
                .sortOrder(sortOrder)
                .challengeId(challengeId)
                .mandatory(mandatory)
                .livesPolicy(livesPolicy)
                .prerequisiteMode(prerequisiteMode)
                .available(available)
                .availableFrom(availableFrom)
                .availableUntil(availableUntil)
                .allowedRetries(allowedRetries)
                .timeLimitMinutes(timeLimitMinutes)
                .allowedItemEffects(allowedItemEffects)
                .usesAi(usesAi)
                .aiMode(aiMode)
                .agentLevel(agentLevel)
                .aiRoles(aiRoles)
                .challengeUnavailable(challengeUnavailable)
                .challengePublished(challengePublished)
                .contentId(contentId)
                .iconKey(iconKey)
                .description(description)
                .difficulty(difficulty)
                .resourceUrl(resourceUrl)
                .resourceType(resourceType)
                .positionX(positionX)
                .positionY(positionY)
                .biome(biome)
                .build();
    }

    /**
     * Material de un nodo de contenido: un {@code content_id} o una
     * {@code resource_url} no en blanco. Misma regla que la migración V122.
     * @return si el nodo tiene material
     */
    public boolean hasMaterial() {
        return contentId != null || (resourceUrl != null && !resourceUrl.isBlank());
    }
}
