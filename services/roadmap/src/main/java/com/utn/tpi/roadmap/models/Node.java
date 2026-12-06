package com.utn.tpi.roadmap.models;

import lombok.Builder;
import lombok.Value;

import java.time.Instant;
import java.util.UUID;

/**
 * Nodo del grafo: unidad, contenido, desafío o examen.
 */
@Value
@Builder
public class Node {

    /** Identificador. */
    private UUID id;

    /** Sección dueña del nodo. */
    private UUID sectionId;

    /** Tipo de nodo. */
    private NodeType type;

    /** Nombre visible. */
    private String name;

    /** Posición dentro de la sección. */
    private int sortOrder;

    /** Desafío en el catálogo del motor de desafíos. */
    private UUID challengeId;

    /** Obligatorio para promocionar (RF-DES-07). Dueño: pendiente #5. */
    private boolean mandatory;

    /** Política de vidas: recuperación y LLM se inician sin vidas (RF-REC-04, T-15.4). */
    private LivesPolicy livesPolicy;

    /** Cómo combina sus prerrequisitos: todos (AND) o alguno (OR). */
    private PrerequisiteMode prerequisiteMode;

    /** Disponible para iniciar; lo apaga el profesor a mano (T-01.4). */
    private boolean available;

    /** Inicio de la ventana de disponibilidad; null = sin límite inferior. */
    private Instant availableFrom;

    /** Fin de la ventana de disponibilidad; null = sin límite superior. */
    private Instant availableUntil;

    /** Intentos permitidos; null = sin límite configurado. */
    private Integer allowedRetries;

    /** Tiempo límite en minutos; null = sin límite configurado. */
    private Integer timeLimitMinutes;

    /** Efectos de ítem permitidos, separados por coma; null = sin override. */
    private String allowedItemEffects;

    /**
     * El nodo se apoya en IA; {@code null} = sin override (hereda del desafío).
     */
    private Boolean usesAi;

    /** How the AI helps; {@code null} when the node does not choose. */
    private AiMode aiMode;

    /** Agent level; only with {@link AiMode#AGENT}. */
    private AgentLevel agentLevel;

    /** Asistentes del nodo separados por coma; {@code null} = sin override. */
    private String aiRoles;

    /** El Motor dio de baja el desafío (T-32.1, HU-01 CA8). */
    private boolean challengeUnavailable;

    /** Desafío publicado en el Motor (true sin desafío). */
    @Builder.Default
    private boolean challengePublished = true;

    /** Material de Courses vinculado al nodo de contenido (HU-04); null si no tiene. */
    private UUID contentId;

    /** Ícono del profesor; null usa el default por tipo (HU-43). */
    private IconKey iconKey;

    /** Descripción visible del nodo (HU-41, T-41.2); null si no se informó. */
    private String description;

    /** Clave de dificultad de PAR-01; el XP lo calcula el Motor. */
    private String difficulty;

    /** Enlace externo del material en nodos de contenido; null si no hay. */
    private String resourceUrl;

    /** Tipo del material externo; null si no hay. */
    private ResourceType resourceType;

    /** Posición X en el editor gráfico del profesor; null usa el default. */
    private Integer positionX;

    /** Posición Y en el editor gráfico del profesor; null usa el default. */
    private Integer positionY;

    /** Bioma visual del nodo (clave del front para el mundo 3D); null usa el default. */
    private String biome;

    /**
     * Si el nodo se puede iniciar en el motor de desafíos.
     * @return true si es un desafío con id en el motor
     */
    public boolean isStartable() {
        return type.supportsChallengeConfig() && challengeId != null;
    }
}
