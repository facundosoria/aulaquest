package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;
import com.utn.tpi.roadmap.common.web.ApiException;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.http.HttpStatus;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.utn.tpi.roadmap.graph.schema.ClosedSchema;
import com.utn.tpi.roadmap.models.AgentLevel;
import com.utn.tpi.roadmap.models.AiMode;
import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.models.DifficultyKey;
import com.utn.tpi.roadmap.models.IconKey;
import com.utn.tpi.roadmap.models.AiRoles;
import com.utn.tpi.roadmap.models.ItemEffects;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.Node;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.ResourceType;
import com.utn.tpi.roadmap.models.Roadmap;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.services.groups.GroupSelection;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Contratos REST del editor y la vista del roadmap.
 */
// Un solo supresor para todo el archivo: los records de nodo documentan cada
// componente con @param, como pide Checkstyle, y eso no entra en las 6 líneas
// de CommentSize de PMD.
@SuppressWarnings("PMD.CommentSize")
public interface GraphDtos {

    /**
     * Alta o edición de sección (T-01.1: nombre 3-80, posición desde 1).
     * El PUT es reemplazo completo: sin {@code biome}, la sección vuelve a pradera.
     * @param name nombre visible, único entre las activas del roadmap
     * @param sortOrder posición en el roadmap
     * @param biome bioma visual del mapa (RF-CUR-04), opcional; null = pradera
     * @param availableFrom inicio de la ventana de disponibilidad; null = sin límite inferior
     * @param availableUntil fin de la ventana de disponibilidad; null = sin límite superior
     * @param parentSectionId unidad que la contiene (subsección, T-58.2); solo
     *                        cuenta en el alta, la edición no la mueve; null = raíz
     */
    @ClosedSchema
    record SectionRequest(@NotBlank(message = GraphValidation.NAME_REQUIRED_MESSAGE)
                          @Size(min = GraphValidation.NAME_MIN_LENGTH, max = GraphValidation.NAME_MAX_LENGTH,
                                  message = GraphValidation.NAME_SIZE_MESSAGE) String name,
                          @Min(value = 1, message = GraphValidation.POSITION_MIN_MESSAGE)
                          @JsonProperty(WireNames.SORT_ORDER) int sortOrder,
                          Biome biome,
                          @JsonProperty(WireNames.AVAILABLE_FROM) Instant availableFrom,
                          @JsonProperty(WireNames.AVAILABLE_UNTIL) Instant availableUntil,
                          @JsonProperty(WireNames.PARENT_SECTION_ID) UUID parentSectionId) {

        /**
         * Sección sin bioma elegido (pradera): plantillas y sync.
         * @param sectionName nombre visible
         * @param position posición en el roadmap
         */
        public SectionRequest(String sectionName, int position) {
            this(sectionName, position, null, null, null, null);
        }

        /**
         * Sección sin ventana de disponibilidad: el alta y la edición de antes.
         * @param sectionName nombre visible
         * @param position posición en el roadmap
         * @param sectionBiome bioma visual; null = pradera
         */
        public SectionRequest(String sectionName, int position, Biome sectionBiome) {
            this(sectionName, position, sectionBiome, null, null, null);
        }

        /**
         * Subsección: zona dentro de la unidad indicada (T-58.2).
         * @param sectionName nombre visible
         * @param position posición entre sus hermanas
         * @param parentId unidad raíz que la contiene
         * @return el pedido de alta
         */
        public static SectionRequest subsection(String sectionName, int position, UUID parentId) {
            return new SectionRequest(sectionName, position, null, null, null, parentId);
        }
    }

    /**
     * Copies a challenge node from a course the caller may clone.
     * @param sourceCourseId cohort containing the source node
     * @param sourceNodeId challenge node to copy
     * @param node copied node settings
     */
    @ClosedSchema
    record CloneNodeRequest(@NotNull @JsonProperty("source_course_id") UUID sourceCourseId,
                            @NotNull @JsonProperty("source_node_id") UUID sourceNodeId,
                            @NotNull @Valid NodeRequest node) {
    }

    /**
     * Edición parcial de sección: null no toca el campo (T-01.1).
     * @param name nombre único entre las activas
     * @param sortOrder posición en el roadmap
     * @param biome bioma visual del mapa (RF-CUR-04)
     * @param isVisible visibilidad de la sección en la vista del alumno
     */
    @ClosedSchema
    record SectionPatch(@Size(min = GraphValidation.NAME_MIN_LENGTH, max = GraphValidation.NAME_MAX_LENGTH,
            message = GraphValidation.NAME_SIZE_MESSAGE) String name,
                        @Min(value = 1, message = GraphValidation.POSITION_MIN_MESSAGE)
                        @JsonProperty(WireNames.SORT_ORDER) Integer sortOrder,
                        Biome biome,
                        @JsonProperty("is_visible") Boolean isVisible) {

        /**
         * Cambio de nombre y/o posición sin tocar el bioma.
         * @param sectionName nombre único entre las activas
         * @param position posición en el roadmap
         */
        public SectionPatch(String sectionName, Integer position) {
            this(sectionName, position, null, null);
        }

        /**
         * Cambio de nombre, posición o bioma sin modificar visibilidad.
         * @param sectionName nombre único entre las activas
         * @param position posición en el roadmap
         * @param sectionBiome bioma visual
         */
        public SectionPatch(String sectionName, Integer position, Biome sectionBiome) {
            this(sectionName, position, sectionBiome, null);
        }
    }

    // La ventana de disponibilidad y los parámetros del desafío son opcionales:
    // null en el body no cambia nada y null en la respuesta significa "sin
    // configurar" (el Motor o el default del tipo deciden).
    /**
     * Alta o edición de nodo (T-01.1). La ventana de disponibilidad y los
     * parámetros del desafío son opcionales: sin ellos el nodo conserva el
     * comportamiento de antes (el Motor decide XP e intentos).
     * @param type tipo de nodo
     * @param name nombre visible
     * @param sortOrder posición en la sección
     * @param challengeId desafío del Motor, o null
     * @param mandatory obligatorio para promocionar
     * @param livesPolicy política de vidas; null = STANDARD
     * @param iconKey ícono del profesor, o null
     * @param description descripción visible, o null
     * @param difficulty dificultad del desafío, o null
     * @param resourceUrl enlace del material externo, o null
     * @param resourceType tipo del material externo, o null
     * @param positionX posición X del editor, o null
     * @param positionY posición Y del editor, o null
     * @param biome bioma visual, o null
     * @param availableFrom inicio de la ventana de disponibilidad, o null
     * @param availableUntil fin de la ventana de disponibilidad, o null
     * @param allowedRetries intentos permitidos; null = sin límite
     * @param timeLimitMinutes tiempo límite en minutos; null = sin límite
     * @param prerequisiteMode modo inicial de la regla; null = sin regla inicial
     * @param prerequisiteNodeIds nodos que la regla inicial exige; null = sin regla inicial
     * @param rule árbol inicial de la regla; null = sin regla inicial
     * @param aiRoles asistentes de IA del nodo; null = hereda los del desafío, vacío = ninguno
     * @param available solo en el alta: false nace visible pero no iniciable; true y false se respetan;
     *        null = disponible, salvo un {@code CONTENT} sin material, que nace no disponible
     * @param contentId material de Courses a vincular en el alta; null = sin material
     */
    @ClosedSchema
    record NodeRequest(@NotNull NodeType type,
                       @NotBlank(message = GraphValidation.NAME_REQUIRED_MESSAGE)
                       @Size(min = GraphValidation.NODE_NAME_MIN_LENGTH, max = GraphValidation.NAME_MAX_LENGTH,
                               message = GraphValidation.NAME_SIZE_MESSAGE) String name,
                       @Min(value = 1, message = GraphValidation.POSITION_MIN_MESSAGE)
                       @JsonProperty(WireNames.SORT_ORDER) int sortOrder,
                       @JsonProperty("challenge_id") UUID challengeId, boolean mandatory,
                       @JsonProperty("lives_policy") LivesPolicy livesPolicy,
                       @JsonProperty("icon_key") IconKey iconKey,
                       @Size(max = GraphValidation.DESCRIPTION_MAX_LENGTH,
                               message = GraphValidation.DESCRIPTION_SIZE_MESSAGE) String description,
                       @Size(max = GraphValidation.DIFFICULTY_MAX_LENGTH,
                               message = GraphValidation.DIFFICULTY_INVALID_MESSAGE)
                       @Pattern(regexp = GraphValidation.DIFFICULTY_PATTERN,
                               message = GraphValidation.DIFFICULTY_INVALID_MESSAGE)
                       String difficulty,
                       @Size(max = GraphValidation.RESOURCE_URL_MAX_LENGTH,
                               message = GraphValidation.RESOURCE_URL_SIZE_MESSAGE)
                       @Pattern(regexp = GraphValidation.RESOURCE_URL_SCHEME_PATTERN,
                               message = GraphValidation.RESOURCE_URL_SCHEME_MESSAGE)
                       @JsonProperty("resource_url") String resourceUrl,
                       @JsonProperty("resource_type") ResourceType resourceType,
                       @JsonProperty("position_x") @Min(0) Integer positionX,
                       @JsonProperty("position_y") @Min(0) Integer positionY,
                       @Size(max = GraphValidation.BIOME_MAX_LENGTH) String biome,
                       @JsonProperty(WireNames.AVAILABLE_FROM) Instant availableFrom,
                       @JsonProperty(WireNames.AVAILABLE_UNTIL) Instant availableUntil,
                       @JsonProperty("allowed_retries") @Min(0) Integer allowedRetries,
                       @JsonProperty("time_limit_minutes") @Min(0) Integer timeLimitMinutes,
                       @JsonProperty(value = "prerequisite_mode", access = JsonProperty.Access.WRITE_ONLY)
                       PrerequisiteMode prerequisiteMode,
                       @JsonProperty(value = WireNames.PREREQUISITE_NODE_IDS, access = JsonProperty.Access.WRITE_ONLY)
                       List<@NotNull UUID> prerequisiteNodeIds,
                       @JsonProperty(value = "rule", access = JsonProperty.Access.WRITE_ONLY)
                       RuleDto rule,
                       @JsonProperty(value = "ai_roles", access = JsonProperty.Access.WRITE_ONLY)
                       @Schema(implementation = String[].class, nullable = true,
                               description = "Asistentes que pide el nodo; ausente conserva los guardados, "
                                       + "null explícito hereda los del desafío y la lista vacía no habilita "
                                       + "ninguno")
                       JsonNode aiRoles,
                       @JsonProperty(value = "available", access = JsonProperty.Access.WRITE_ONLY)
                       Boolean available,
                       @JsonProperty(value = "content_id", access = JsonProperty.Access.WRITE_ONLY)
                       UUID contentId) {

        /**
         * Indica si el alta trae una regla inicial.
         * @return true si hay modo/ids/árbol para guardar
         */
        public boolean hasInitialRules() {
            return rule != null || (prerequisiteNodeIds != null && !prerequisiteNodeIds.isEmpty())
                    || prerequisiteMode != null;
        }

        /**
         * Política pedida; sin ella, el nodo exige vidas (T-15.4).
         * @return la política, o STANDARD si no vino
         */
        public LivesPolicy livesPolicyOrDefault() {
            return livesPolicy != null ? livesPolicy : LivesPolicy.STANDARD;
        }

        /**
         * Disponibilidad con la que nace el nodo; la edición no la usa.
         * Un {@code available} explícito se respeta tal cual. Sin él, un
         * {@code CONTENT} sin material nace apagado (placeholder): encenderlo
         * exige {@code content_id} o {@code resource_url}. El resto nace encendido.
         * @return la disponibilidad inicial
         */
        public boolean availableOnCreate() {
            if (available != null) {
                return available;
            }
            return type != NodeType.CONTENT || contentId != null
                    || (resourceUrl != null && !resourceUrl.isBlank());
        }

        /**
         * Política al editar: sin ella, el nodo conserva la que tenía (HU-41 CA2, T-32.3).
         * @param current política vigente del nodo
         * @return la pedida, o la vigente si no vino
         */
        public LivesPolicy livesPolicyOr(LivesPolicy current) {
            return livesPolicy != null ? livesPolicy : current;
        }
    }

    @ClosedSchema
    record NodePatch(NodeType type,
                     @Size(min = GraphValidation.NODE_NAME_MIN_LENGTH, max = GraphValidation.NAME_MAX_LENGTH,
                             message = GraphValidation.NAME_SIZE_MESSAGE) String name,
                     @Min(value = 1, message = GraphValidation.POSITION_MIN_MESSAGE)
                     @JsonProperty(WireNames.SORT_ORDER) Integer sortOrder,
                     @JsonProperty("challenge_id") UUID challengeId, Boolean mandatory,
                     @JsonProperty("lives_policy") LivesPolicy livesPolicy,
                     @JsonProperty("icon_key") IconKey iconKey,
                     @Size(max = GraphValidation.DESCRIPTION_MAX_LENGTH,
                             message = GraphValidation.DESCRIPTION_SIZE_MESSAGE) String description,
                     @Size(max = GraphValidation.DIFFICULTY_MAX_LENGTH,
                             message = GraphValidation.DIFFICULTY_INVALID_MESSAGE)
                     @Pattern(regexp = GraphValidation.DIFFICULTY_PATTERN,
                             message = GraphValidation.DIFFICULTY_INVALID_MESSAGE)
                     String difficulty,
                     @Size(max = GraphValidation.RESOURCE_URL_MAX_LENGTH,
                             message = GraphValidation.RESOURCE_URL_SIZE_MESSAGE)
                     @Pattern(regexp = GraphValidation.RESOURCE_URL_SCHEME_PATTERN,
                             message = GraphValidation.RESOURCE_URL_SCHEME_MESSAGE)
                     @JsonProperty("resource_url") String resourceUrl,
                     @JsonProperty("resource_type") ResourceType resourceType,
                     @JsonProperty("position_x") @Min(0) Integer positionX,
                     @JsonProperty("position_y") @Min(0) Integer positionY,
                     @Size(max = GraphValidation.BIOME_MAX_LENGTH) String biome,
                     @JsonProperty("allowed_retries") @Min(0) Integer allowedRetries,
                     @JsonProperty("time_limit_minutes") @Min(0) Integer timeLimitMinutes,
                     @JsonProperty("ai_roles")
                     @Schema(implementation = String[].class, nullable = true,
                             description = "Asistentes que pide el nodo; ausente conserva los guardados, "
                                     + "null explícito hereda los del desafío y la lista vacía no habilita "
                                     + "ninguno")
                     JsonNode aiRoles) {

        /**
         * Política resultante de aplicar el patch (T-15.4).
         * @param current política vigente del nodo
         * @return la pedida, o la vigente si no vino
         */
        public LivesPolicy livesPolicyOr(LivesPolicy current) {
            return livesPolicy != null ? livesPolicy : current;
        }
    }

    /**
     * @param available visible pero no iniciable cuando es false (T-01.4)
     */
    record AvailabilityRequest(@NotNull Boolean available) {
    }

    /**
     * Alta de una arista de prerrequisito (T-01.3).
     * @param prerequisiteNodeId nodo que hay que haber superado antes
     */
    record PrerequisiteRequest(@NotNull @JsonProperty("prerequisite_node_id") UUID prerequisiteNodeId) {
    }

    /**
     * Mueve un nodo al final de otra unidad del mismo roadmap.
     * @param sectionId unidad destino; tiene que ser del roadmap del nodo
     */
    @ClosedSchema
    record MoveNodeRequest(@NotNull @JsonProperty(WireNames.SECTION_ID) UUID sectionId) {
    }

    /**
     * Arista de prerrequisito creada.
     * @param id arista
     * @param nodeId nodo que exige el prerrequisito
     * @param prerequisiteNodeId prerrequisito
     */
    record PrerequisiteResponse(UUID id, @JsonProperty("node_id") UUID nodeId,
                                @JsonProperty("prerequisite_node_id") UUID prerequisiteNodeId) {
    }

    /**
     * Marca o desmarca un nodo de contenido como lectura obligatoria (HU-11, T-11.1).
     * @param mandatory obligatorio, sí o no
     */
    record MandatoryRequest(@NotNull Boolean mandatory) {
    }

    /**
     * Ajustes de IA del nodo. {@code uses_ai} tiene que venir: {@code null} explícito es «hereda» y la
     * ausencia responde 400, para que un PATCH mal armado no borre la decisión guardada. {@code ai_mode} y
     * {@code agent_level} se validan en conjunto con la marca (contrato 02).
     * @param usesAi {@code true} la usa, {@code false} la apaga, {@code null} la hereda
     * @param aiMode {@code TUTOR} o {@code AGENT}; obligatorio con {@code uses_ai=true}, prohibido sin él
     * @param agentLevel {@code ASSISTED} o {@code AGENTIC}; obligatorio con {@code AGENT}, prohibido sin él
     */
    record UsesAiRequest(
            @JsonProperty("uses_ai")
            @Schema(description = "true la usa, false la apaga, null explícito la hereda; ausente responde 400",
                    nullable = true, example = "true") JsonNode usesAi,
            @JsonProperty("ai_mode")
            @Schema(description = "TUTOR o AGENT; obligatorio con uses_ai=true, null en cualquier otro caso",
                    nullable = true, allowableValues = {"TUTOR", "AGENT"}, example = "TUTOR") JsonNode aiMode,
            @JsonProperty("agent_level")
            @Schema(description = "ASSISTED o AGENTIC; obligatorio con ai_mode=AGENT, null en cualquier otro caso",
                    nullable = true, allowableValues = {"ASSISTED", "AGENTIC"}, example = "ASSISTED")
            JsonNode agentLevel) {

        /**
         * Valor pedido, ya validado.
         * @return {@code true}/{@code false}, o {@code null} para heredar
         * @throws ApiException 400 si el campo falta o no es booleano
         */
        public Boolean value() {
            if (usesAi == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "node.ai-flag-required", null);
            }
            if (usesAi.isNull()) {
                return null;
            }
            if (!usesAi.isBoolean()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "node.ai-flag-invalid", null);
            }
            return usesAi.booleanValue();
        }

        /**
         * Ajustes completos, validados en conjunto. Compatibilidad (contrato 02, enmienda 2026-11-09): si la
         * clave {@code ai_mode} está AUSENTE el nodo conserva su modo y nivel actuales, y con
         * {@code uses_ai=true} sin modo guardado queda en {@code TUTOR}. Solo un {@code ai_mode: null}
         * explícito con {@code uses_ai=true} responde 400.
         * @param currentMode modo guardado en el nodo, o {@code null}
         * @param currentLevel nivel guardado en el nodo, o {@code null}
         * @return la marca, el modo y el nivel coherentes entre sí
         * @throws ApiException 400 con el código del contrato 02 si algo no cierra
         */
        public AiSettings settings(AiMode currentMode, AgentLevel currentLevel) {
            Boolean flag = value();
            if (!Boolean.TRUE.equals(flag)) {
                requireNoAiChoice();
                return new AiSettings(flag, null, null);
            }
            boolean modeAbsent = aiMode == null;
            if (!modeAbsent && aiMode.isNull()) {
                throw bad("node.ai-mode-required");
            }
            AiMode mode = modeAbsent
                    ? (currentMode == null ? AiMode.TUTOR : currentMode)
                    : parse(aiMode, AiMode.class, "node.ai-mode-invalid");
            return new AiSettings(flag, mode, levelFor(mode, modeAbsent, currentLevel));
        }

        /** The AI is off or inherited: neither a mode nor a level may come with it. */
        private void requireNoAiChoice() {
            if (aiMode != null && !aiMode.isNull()) {
                throw bad("node.ai-mode-not-allowed");
            }
            if (hasLevel()) {
                throw bad("node.agent-level-not-allowed");
            }
        }

        private boolean hasLevel() {
            return agentLevel != null && !agentLevel.isNull();
        }

        private AgentLevel levelFor(AiMode mode, boolean modeAbsent, AgentLevel currentLevel) {
            if (mode == AiMode.TUTOR) {
                if (hasLevel()) {
                    throw bad("node.agent-level-not-allowed");
                }
                return null;
            }
            if (hasLevel()) {
                return parse(agentLevel, AgentLevel.class, "node.agent-level-invalid");
            }
            if (modeAbsent && agentLevel == null && currentLevel != null) {
                return currentLevel;
            }
            throw bad("node.agent-level-required");
        }

        private static ApiException bad(String code) {
            return new ApiException(HttpStatus.BAD_REQUEST, code, null);
        }

        private static <E extends Enum<E>> E parse(JsonNode node, Class<E> type, String invalidCode) {
            if (node.isTextual()) {
                for (E candidate : type.getEnumConstants()) {
                    if (candidate.name().equals(node.textValue())) {
                        return candidate;
                    }
                }
            }
            throw bad(invalidCode);
        }
    }

    /**
     * Ajustes de IA ya validados.
     * @param usesAi marca tri-estado del nodo
     * @param aiMode modo, o {@code null}
     * @param agentLevel nivel, o {@code null}
     */
    record AiSettings(@JsonProperty("uses_ai") Boolean usesAi, @JsonProperty("ai_mode") AiMode aiMode,
                      @JsonProperty("agent_level") AgentLevel agentLevel) {
    }

    /**
     * Efectos de ítem permitidos en el intento (HU-65, T-41.2).
     * @param allowedItemEffects códigos del catálogo de Motor; vacío = ninguno, null = heredar
     */
    record ItemEffectsRequest(@JsonProperty(value = "allowed_item_effects", required = true)
                              List<@NotBlank String> allowedItemEffects) {
    }

    /**
     * Vincula un nodo de contenido a un material de Courses (HU-04, T-04.1).
     * @param contentId material publicado de la cohorte; null desvincula
     */
    record ContentLinkRequest(@JsonProperty("content_id") UUID contentId) {
    }

    /**
     * Estado efectivo después de guardar: el mismo valor que va a leer
     * el gate en la próxima evaluación (HU-15), sin recálculo aparte.
     * @param nodeId nodo
     * @param sectionId sección (unidad) que lo contiene
     * @param mandatory obligatorio vigente
     */
    record MandatoryResponse(@JsonProperty("node_id") UUID nodeId, @JsonProperty("section_id") UUID sectionId,
                             boolean mandatory) {
    }

    // Se pide de dos maneras: el modo y la lista plana de siempre, o un árbol
    // rule con grupos AND/OR anidados. Si vienen las dos, manda el árbol. Sin
    // árbol, el modo y la lista son obligatorios.
    /**
     * Reglas de un nodo: reemplaza sus aristas (HU-13); plano o árbol.
     * @param mode AND/OR; obligatorio si no hay {@code rule}
     * @param prerequisiteNodeIds nodos previos; obligatoria si no hay {@code rule}
     * @param rule árbol AND/OR anidado (HU-59); si viene, manda sobre la lista
     */
    record RulesRequest(PrerequisiteMode mode,
                        @JsonProperty(WireNames.PREREQUISITE_NODE_IDS) List<@NotNull UUID> prerequisiteNodeIds,
                        RuleDto rule) {

        /**
         * Pedido en formato plano, sin árbol.
         * @param flatMode AND (todos) u OR (alguno)
         * @param flatIds nodos que hay que superar antes
         */
        public RulesRequest(PrerequisiteMode flatMode, List<UUID> flatIds) {
            this(flatMode, flatIds, null);
        }
    }

    /**
     * Regla efectiva de un nodo después de guardar.
     * @param nodeId nodo
     * @param mode AND (todos) u OR (alguno) del grupo raíz
     * @param prerequisiteNodeIds prerrequisitos vigentes, en el orden pedido
     * @param rule árbol de la regla; nulo si el nodo quedó sin reglas
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record RulesResponse(@JsonProperty("node_id") UUID nodeId, PrerequisiteMode mode,
                         @JsonProperty(WireNames.PREREQUISITE_NODE_IDS) List<UUID> prerequisiteNodeIds,
                         RuleDto rule) {

        /**
         * Respuesta de una regla plana, sin árbol.
         * @param node nodo
         * @param flatMode AND (todos) u OR (alguno)
         * @param flatIds prerrequisitos vigentes
         */
        public RulesResponse(UUID node, PrerequisiteMode flatMode, List<UUID> flatIds) {
            this(node, flatMode, flatIds, null);
        }
    }

    // Completar una unidad es superar todos sus nodos obligatorios. Se pide en
    // formato plano o con un árbol rule; si vienen las dos, manda el árbol.
    /**
     * Reglas de una unidad: reemplaza sus requisitos (HU-58); plano o árbol.
     * @param mode AND/OR; obligatorio si no hay {@code rule}
     * @param prerequisiteSectionIds unidades previas; obligatoria sin {@code rule}
     * @param rule árbol AND/OR anidado; si viene, manda sobre la lista
     */
    record SectionRulesRequest(PrerequisiteMode mode,
                               @JsonProperty("prerequisite_section_ids")
                               List<@NotNull UUID> prerequisiteSectionIds,
                               RuleDto rule) {

        /**
         * Pedido en formato plano, sin árbol.
         * @param flatMode AND (todas) u OR (alguna)
         * @param flatIds unidades a completar antes
         */
        public SectionRulesRequest(PrerequisiteMode flatMode, List<UUID> flatIds) {
            this(flatMode, flatIds, null);
        }
    }

    /**
     * Regla efectiva de una unidad después de guardar.
     * @param sectionId unidad dueña de la regla
     * @param mode AND (todas) u OR (alguna) del grupo raíz
     * @param prerequisiteSectionIds requisitos vigentes, en el orden pedido
     * @param rule árbol de la regla; nulo si la unidad quedó sin reglas
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SectionRulesResponse(@JsonProperty(WireNames.SECTION_ID) UUID sectionId, PrerequisiteMode mode,
                                @JsonProperty("prerequisite_section_ids")
                                List<UUID> prerequisiteSectionIds,
                                RuleDto rule) {

        /**
         * Respuesta de una regla plana, sin árbol.
         * @param ownerId unidad dueña de la regla
         * @param flatMode AND (todas) u OR (alguna)
         * @param flatIds requisitos vigentes
         */
        public SectionRulesResponse(UUID ownerId, PrerequisiteMode flatMode, List<UUID> flatIds) {
            this(ownerId, flatMode, flatIds, null);
        }
    }

    /**
     * Comisión del alumno ofrecida en el selector (HU-44, T-44.2).
     * @param id identificador estable de la comisión en Courses
     * @param name nombre visible
     */
    record GroupOption(UUID id, String name) {
    }

    /**
     * Contexto del selector de comisión del recorrido (HU-44, T-44.2).
     * @param availableGroups comisiones del alumno; vacío si no tiene
     * @param selectedGroupId comisión de la respuesta; null sin comisiones
     */
    record GroupSelectionView(@JsonProperty("available_groups") List<GroupOption> availableGroups,
                              @JsonInclude(JsonInclude.Include.ALWAYS)
                              @JsonProperty("selected_group_id") UUID selectedGroupId) {

        /**
         * Mapea la selección resuelta.
         * @param selection comisión elegida y opciones del alumno
         * @return el DTO
         */
        public static GroupSelectionView from(GroupSelection selection) {
            return new GroupSelectionView(selection.availableGroups().stream()
                    .map(group -> new GroupOption(group.id(), group.name()))
                    .toList(), selection.selectedGroupId());
        }
    }

    /**
     * Roadmap completo.
     * @param id roadmap
     * @param courseCohortId cohorte (Courses; en JSON es {@code course_id})
     * @param archived solo lectura
     * @param groupSelection selector de comisión (T-44.2); ausente si no aplica
     * @param sections secciones en orden
     */
    record RoadmapResponse(UUID id, @JsonProperty("course_id") UUID courseCohortId, boolean archived,
                           @JsonInclude(JsonInclude.Include.NON_NULL)
                           @JsonProperty("group_selection") GroupSelectionView groupSelection,
                           List<SectionResponse> sections) {

        /**
         * Roadmap sin vista por comisión.
         * @param roadmapId roadmap
         * @param cohortId cohorte
         * @param readOnly solo lectura
         * @param allSections secciones en orden
         */
        public RoadmapResponse(UUID roadmapId, UUID cohortId, boolean readOnly, List<SectionResponse> allSections) {
            this(roadmapId, cohortId, readOnly, null, allSections);
        }

        /**
         * Roadmap que se está viendo (HT-17, T-17.2): un curso puede tener
         * varios. Mismo valor que {@code id}, con el nombre de los demás DTOs.
         * @return el id del roadmap
         */
        @JsonProperty("roadmap_id")
        public UUID roadmapId() {
            return id;
        }

        /**
         * El mismo roadmap con la marca de bloqueo de IA en los nodos dados.
         * @param lockedNodeIds nodos con intentos cerrados
         * @return la copia marcada
         */
        public RoadmapResponse markingAiLocked(Set<UUID> lockedNodeIds) {
            return new RoadmapResponse(id, courseCohortId, archived, groupSelection,
                    sections.stream().map(section -> section.markingAiLocked(lockedNodeIds)).toList());
        }

        /**
         * Mismo roadmap visto con una comisión: solo las unidades visibles que
         * entran en su vista (una unidad oculta no llega al alumno, T-36.3).
         * @param selection comisión elegida y unidades que entran en su vista
         * @return el roadmap filtrado, con el contexto del selector
         */
        public RoadmapResponse forGroup(GroupSelection selection) {
            Predicate<SectionResponse> shown = section -> section.visible()
                    && selection.visibleSectionIds().contains(section.id());
            return new RoadmapResponse(id, courseCohortId, archived, GroupSelectionView.from(selection),
                    sections.stream().filter(shown).map(section -> section.keepingSubsections(shown)).toList());
        }

        /**
         * Roadmap que el staff filtra por una comisión: solo las unidades
         * dadas, ocultas incluidas, sin contexto de selector de alumno.
         * @param sectionIds unidades que entran en la vista de la comisión
         * @return el roadmap filtrado
         */
        public RoadmapResponse forStaffGroup(Set<UUID> sectionIds) {
            Predicate<SectionResponse> shown = section -> sectionIds.contains(section.id());
            return new RoadmapResponse(id, courseCohortId, archived, groupSelection,
                    sections.stream().filter(shown).map(section -> section.keepingSubsections(shown)).toList());
        }

        /**
         * Roadmap del alumno sin comisión elegida: quita las unidades ocultas
         * para que ocultar no sea una forma de filtrar contenido a medias.
         * @return el roadmap con las unidades visibles
         */
        public RoadmapResponse visibleOnly() {
            Predicate<SectionResponse> shown = SectionResponse::visible;
            return new RoadmapResponse(id, courseCohortId, archived, groupSelection,
                    sections.stream().filter(shown).map(section -> section.keepingSubsections(shown)).toList());
        }

        /**
         * Mapea la entidad.
         * @param r roadmap
         * @param prerequisites prerrequisitos vigentes por nodo
         * @param sectionPrerequisites requisitos vigentes por unidad
         * @return el DTO
         */
        public static RoadmapResponse from(Roadmap r, Map<UUID, List<UUID>> prerequisites,
                                           Map<UUID, List<UUID>> sectionPrerequisites) {
            return from(r, prerequisites, sectionPrerequisites, Map.of());
        }

        /**
         * Mapea el roadmap con la regla de cada nodo y de cada unidad.
         * @param r roadmap
         * @param prerequisites prerrequisitos vigentes por nodo
         * @param sectionPrerequisites requisitos vigentes por unidad
         * @param rules regla por id de nodo o de unidad; falta si no tiene
         * @return el DTO
         */
        public static RoadmapResponse from(Roadmap r, Map<UUID, List<UUID>> prerequisites,
                                           Map<UUID, List<UUID>> sectionPrerequisites,
                                           Map<UUID, RuleDto> rules) {
            // Solo las raíces van en sections (una isla por raíz en el front);
            // cada subsección viaja dentro de su padre, a cualquier profundidad,
            // en el orden de sus hermanas.
            Function<Section, SectionResponse> single = s -> SectionResponse.from(s, prerequisites,
                    sectionPrerequisites.getOrDefault(s.getId(), List.of()), rules);
            Map<UUID, List<Section>> children = r.getSections().stream()
                    .filter(s -> s.getParentSectionId() != null)
                    .collect(Collectors.groupingBy(Section::getParentSectionId, LinkedHashMap::new,
                            Collectors.toList()));
            return new RoadmapResponse(r.getId(), r.getCourseCohortId(), r.isArchived(),
                    r.getSections().stream()
                            .filter(s -> s.getParentSectionId() == null)
                            .map(s -> nested(s, children, single))
                            .toList());
        }

        private static SectionResponse nested(Section section, Map<UUID, List<Section>> children,
                                              Function<Section, SectionResponse> single) {
            return single.apply(section).withSubsections(children.getOrDefault(section.getId(), List.of()).stream()
                    .map(child -> nested(child, children, single))
                    .toList());
        }

        /**
         * Mapea la entidad (sin requisitos de unidad: los deja vacíos).
         * @param r roadmap
         * @param prerequisites prerrequisitos vigentes por nodo
         * @return el DTO
         */
        public static RoadmapResponse from(Roadmap r, Map<UUID, List<UUID>> prerequisites) {
            return from(r, prerequisites, Map.of());
        }
    }

    /**
     * Requisitos de unidad tal como viajan dentro de la sección del roadmap.
     * @param mode AND (todas) u OR (alguna)
     * @param prerequisiteSectionIds unidades a completar antes; vacía si no
     * @param rule regla de la unidad (HU-58); no viaja si no tiene
     */
    record SectionPrerequisites(@JsonProperty("prerequisite_mode") PrerequisiteMode mode,
                                @JsonProperty("prerequisite_section_ids") List<UUID> prerequisiteSectionIds,
                                @JsonInclude(JsonInclude.Include.NON_NULL) RuleDto rule) {

        /**
         * Requisitos de unidad sin el árbol de la regla.
         * @param flatMode AND (todas) u OR (alguna)
         * @param flatIds unidades a completar antes
         */
        public SectionPrerequisites(PrerequisiteMode flatMode, List<UUID> flatIds) {
            this(flatMode, flatIds, null);
        }
    }

    /**
     * @param id sección
     * @param name nombre visible
     * @param sortOrder posición
     * @param visible visibilidad para el alumno (espejo de Courses, T-36.3); el
     *                docente la ve igual, marcada
     * @param biome bioma visual del mapa (RF-CUR-04); null = pradera
     * @param rules requisitos de unidad, en el mismo nivel del JSON
     * @param nodes nodos en orden
     * @param availableFrom inicio de la ventana de disponibilidad; null = sin límite inferior
     * @param availableUntil fin de la ventana de disponibilidad; null = sin límite superior
     * @param parentSectionId sección que la contiene (T-58.2); null en las raíces
     * @param courseSectionId sección de Courses que espeja (HU-36, HU-58); null si
     *                        es propia del roadmap
     * @param subsections zonas de la sección, en orden entre hermanas, cada una
     *                    con las suyas
     */
    record SectionResponse(UUID id, String name, @JsonProperty(WireNames.SORT_ORDER) int sortOrder,
                           @JsonProperty("is_visible") boolean visible, Biome biome,
                           @JsonUnwrapped SectionPrerequisites rules,
                           List<NodeResponse> nodes,
                           @JsonProperty(WireNames.AVAILABLE_FROM) Instant availableFrom,
                           @JsonProperty(WireNames.AVAILABLE_UNTIL) Instant availableUntil,
                           @JsonProperty(WireNames.PARENT_SECTION_ID) UUID parentSectionId,
                           @JsonProperty(WireNames.COURSE_SECTION_ID) UUID courseSectionId,
                           List<SectionResponse> subsections) {

        /**
         * Sección visible: atajo para el alta y las pruebas, que no distinguen
         * visibilidad (el endpoint de creación siempre devuelve una visible).
         * @param sectionId sección
         * @param sectionName nombre visible
         * @param position posición
         * @param sectionBiome bioma visual; null = pradera
         * @param unitRules requisitos de unidad
         * @param sectionNodes nodos en orden
         */
        public SectionResponse(UUID sectionId, String sectionName, int position, Biome sectionBiome,
                               SectionPrerequisites unitRules, List<NodeResponse> sectionNodes) {
            this(sectionId, sectionName, position, true, sectionBiome, unitRules, sectionNodes, null, null,
                    null, null, List.of());
        }

        /**
         * Sección visible sin ventana de disponibilidad: el constructor de antes.
         * @param sectionId sección
         * @param sectionName nombre visible
         * @param position posición
         * @param isVisible visibilidad para el alumno
         * @param sectionBiome bioma visual; null = pradera
         * @param unitRules requisitos de unidad
         * @param sectionNodes nodos en orden
         */
        public SectionResponse(UUID sectionId, String sectionName, int position, boolean isVisible,
                               Biome sectionBiome, SectionPrerequisites unitRules,
                               List<NodeResponse> sectionNodes) {
            this(sectionId, sectionName, position, isVisible, sectionBiome, unitRules, sectionNodes, null, null,
                    null, null, List.of());
        }

        /**
         * Mapea la entidad.
         * @param s sección
         * @param prerequisites prerrequisitos vigentes por nodo
         * @param prerequisiteSectionIds requisitos vigentes de la unidad
         * @return el DTO
         */
        public static SectionResponse from(Section s, Map<UUID, List<UUID>> prerequisites,
                                           List<UUID> prerequisiteSectionIds) {
            return from(s, prerequisites, prerequisiteSectionIds, Map.of());
        }

        /**
         * Mapea la sección con la regla de la unidad y de sus nodos.
         * @param s sección
         * @param prerequisites prerrequisitos vigentes por nodo
         * @param prerequisiteSectionIds requisitos vigentes de la unidad
         * @param rules regla por id de nodo o de unidad; falta si no tiene
         * @return el DTO
         */
        public static SectionResponse from(Section s, Map<UUID, List<UUID>> prerequisites,
                                           List<UUID> prerequisiteSectionIds,
                                           Map<UUID, RuleDto> rules) {
            PrerequisiteMode mode = s.getPrerequisiteMode() != null ? s.getPrerequisiteMode() : PrerequisiteMode.AND;
            return new SectionResponse(s.getId(), s.getName(), s.getSortOrder(), s.isVisible(), s.getBiome(),
                    new SectionPrerequisites(mode, List.copyOf(prerequisiteSectionIds),
                            rules.get(s.getId())),
                    s.getNodes().stream()
                            .map(n -> NodeResponse.from(n, prerequisites.getOrDefault(n.getId(), List.of()),
                                    rules.get(n.getId())))
                            .toList(),
                    s.getAvailableFrom(), s.getAvailableUntil(), s.getParentSectionId(), s.getCourseSectionId(),
                    List.of());
        }

        /**
         * La misma sección, y sus subsecciones, con la marca de bloqueo de IA en los nodos dados.
         * @param lockedNodeIds nodos con intentos cerrados
         * @return la copia marcada
         */
        public SectionResponse markingAiLocked(Set<UUID> lockedNodeIds) {
            return new SectionResponse(id, name, sortOrder, visible, biome, rules,
                    nodes.stream().map(node -> node.withAiLocked(lockedNodeIds.contains(node.id()))).toList(),
                    availableFrom, availableUntil, parentSectionId, courseSectionId,
                    subsections.stream().map(zone -> zone.markingAiLocked(lockedNodeIds)).toList());
        }

        /**
         * La misma sección con sus subsecciones ya mapeadas.
         * @param children subsecciones en orden entre hermanas
         * @return la copia con las subsecciones
         */
        public SectionResponse withSubsections(List<SectionResponse> children) {
            return new SectionResponse(id, name, sortOrder, visible, biome, rules, nodes, availableFrom,
                    availableUntil, parentSectionId, courseSectionId, List.copyOf(children));
        }

        /**
         * La misma sección con solo las subsecciones que pasan el filtro, a
         * cualquier profundidad: la vista del alumno aplica a las zonas la
         * misma regla que a las unidades, y una zona que no pasa se lleva las suyas.
         * @param shown qué subsección se muestra
         * @return la copia filtrada
         */
        public SectionResponse keepingSubsections(Predicate<SectionResponse> shown) {
            return withSubsections(subsections.stream()
                    .filter(shown)
                    .map(zone -> zone.keepingSubsections(shown))
                    .toList());
        }

        /**
         * Mapea la entidad (sin requisitos de unidad: los deja vacíos).
         * @param s sección
         * @param prerequisites prerrequisitos vigentes por nodo
         * @return el DTO
         */
        public static SectionResponse from(Section s, Map<UUID, List<UUID>> prerequisites) {
            return from(s, prerequisites, List.of());
        }
    }

    /**
     * @param id nodo
     * @param prerequisiteMode cómo combina sus prerrequisitos
     * @param prerequisiteNodeIds prerrequisitos vigentes (HU-13); vacía si no tiene
     * @param available visible pero no iniciable cuando es false (T-01.4)
     * @param contentId material de Courses vinculado (HU-04); null si no tiene
     * @param challengeUnavailable el Motor dio de baja el desafío (T-32.1, HU-01 CA8)
     * @param challengePublished el desafío está publicado en el Motor (true si el nodo no tiene desafío);
     *                          el nodo abre con available y challenge_published
     * @param data campos editables
     * @param rule regla de desbloqueo (HU-59); no viaja si no tiene
     * @param allowedItemEffects efectos de ítem permitidos; null = sin override
     * @param usesAi el nodo se apoya en IA; null = sin override, la hereda del desafío
     * @param aiMode cómo ayuda la IA (TUTOR o AGENT); null si el nodo no la usa o la hereda
     * @param agentLevel nivel del agente (ASSISTED o AGENTIC); null salvo con ai_mode AGENT
     * @param aiRoles asistentes de IA del nodo; null = hereda los del desafío
     * @param sectionId sección dueña del nodo
     * @param aiLocked true si algún alumno ya cerró un intento en el nodo: los ajustes de IA dejan de ser editables
     */
    record NodeResponse(UUID id, @JsonProperty("prerequisite_mode") PrerequisiteMode prerequisiteMode,
                        @JsonProperty(WireNames.PREREQUISITE_NODE_IDS) List<UUID> prerequisiteNodeIds,
                        boolean available, @JsonProperty("content_id") UUID contentId,
                        @JsonProperty("challenge_unavailable") boolean challengeUnavailable,
                        @JsonProperty("challenge_published") boolean challengePublished,
                        @JsonUnwrapped NodeRequest data,
                        @JsonInclude(JsonInclude.Include.NON_NULL) RuleDto rule,
                        @JsonInclude(JsonInclude.Include.NON_NULL)
                        @JsonProperty("allowed_item_effects") List<String> allowedItemEffects,
                        @JsonInclude(JsonInclude.Include.NON_NULL)
                        @JsonProperty("uses_ai") Boolean usesAi,
                        @JsonInclude(JsonInclude.Include.NON_NULL)
                        @JsonProperty("ai_mode") AiMode aiMode,
                        @JsonInclude(JsonInclude.Include.NON_NULL)
                        @JsonProperty("agent_level") AgentLevel agentLevel,
                        @JsonInclude(JsonInclude.Include.NON_NULL)
                        @JsonProperty("ai_roles") List<String> aiRoles,
                        @JsonProperty(WireNames.SECTION_ID) UUID sectionId,
                        @JsonProperty("ai_locked") boolean aiLocked) {

        // Nodo sin el árbol de la regla: es el constructor de antes de HU-59.
        /**
         * @param nodeId nodo
         * @param mode cómo combina sus prerrequisitos
         * @param flatIds prerrequisitos vigentes
         * @param isAvailable visible pero no iniciable
         * @param linkedContentId material de Courses vinculado
         * @param fields campos editables
         */
        public NodeResponse(UUID nodeId, PrerequisiteMode mode, List<UUID> flatIds, boolean isAvailable,
                            UUID linkedContentId, NodeRequest fields) {
            this(nodeId, mode, flatIds, isAvailable, linkedContentId, false, true, fields, null, null, null, null, null, null, null, false);
        }

        /**
         * El mismo nodo con la marca de bloqueo de IA.
         * @param locked si el nodo ya tiene intentos
         * @return la copia marcada
         */
        public NodeResponse withAiLocked(boolean locked) {
            return new NodeResponse(id, prerequisiteMode, prerequisiteNodeIds, available, contentId,
                    challengeUnavailable, challengePublished, data, rule, allowedItemEffects, usesAi, aiMode, agentLevel, aiRoles,
                    sectionId, locked);
        }

        /**
         * Mapea la entidad.
         * @param n nodo
         * @param prerequisiteNodeIds prerrequisitos vigentes
         * @return el DTO
         */
        public static NodeResponse from(Node n, List<UUID> prerequisiteNodeIds) {
            return from(n, prerequisiteNodeIds, null);
        }

        /**
         * Mapea el nodo con su regla (HU-59).
         * @param n nodo
         * @param prerequisiteNodeIds prerrequisitos vigentes
         * @param rule árbol de la regla, o null si el nodo no tiene
         * @return el DTO
         */
        public static NodeResponse from(Node n, List<UUID> prerequisiteNodeIds, RuleDto rule) {
            return new NodeResponse(n.getId(), n.getPrerequisiteMode(), List.copyOf(prerequisiteNodeIds),
                    n.isAvailable(), n.getContentId(), n.isChallengeUnavailable(), n.isChallengePublished(),
                    new NodeRequest(n.getType(), n.getName(), n.getSortOrder(),
                            n.getChallengeId(), n.isMandatory(), n.getLivesPolicy(), n.getIconKey(),
                            n.getDescription(), DifficultyKey.toWire(n.getDifficulty()), n.getResourceUrl(), n.getResourceType(),
                            n.getPositionX(), n.getPositionY(), n.getBiome(), n.getAvailableFrom(),
                            n.getAvailableUntil(), n.getAllowedRetries(), n.getTimeLimitMinutes(), null, null, null, null, null, null),
                    rule, ItemEffects.toWire(n.getAllowedItemEffects()), n.getUsesAi(), n.getAiMode(), n.getAgentLevel(),
                    AiRoles.toWire(n.getAiRoles()), n.getSectionId(), false);
        }
    }
}
