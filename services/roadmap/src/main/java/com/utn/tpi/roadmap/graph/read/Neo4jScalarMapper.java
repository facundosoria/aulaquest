package com.utn.tpi.roadmap.graph.read;

import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.model.GraphSection;
import com.utn.tpi.roadmap.models.AgentLevel;
import com.utn.tpi.roadmap.models.AiMode;
import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.models.IconKey;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.ResourceType;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Convierte las propiedades escalares que devuelve Neo4j en las entidades del
 * grafo, sin hidratar relaciones (T-18.6). Las relaciones se arman aparte con
 * Cypher propio en {@link Neo4jStructureLoader}.
 */
final class Neo4jScalarMapper {

    private Neo4jScalarMapper() {
    }

    /**
     * Unidad a partir de sus propiedades.
     *
     * @param props propiedades tal como las devuelve Neo4j
     * @return la unidad, con las relaciones vacías
     */
    static GraphSection section(Map<String, Object> props) {
        GraphSection section = new GraphSection();
        section.setId(uuid(props.get("id")));
        section.setName(text(props.get("name")));
        section.setSortOrder(integer(props.get("sortOrder"), 0));
        section.setCourseSectionId(uuid(props.get("courseSectionId")));
        section.setBiome(enumValue(Biome.class, props.get("biome")));
        section.setVisible(bool(props.get("visible"), true));
        section.setAvailableFrom(instant(props.get("availableFrom")));
        section.setAvailableUntil(instant(props.get("availableUntil")));
        section.setX(integer(props.get("x")));
        section.setY(integer(props.get("y")));
        section.setCreatedAt(instant(props.get("createdAt")));
        section.setDeletedAt(instant(props.get("deletedAt")));
        section.setPrerequisiteMode(enumValue(PrerequisiteMode.class, props.get("prerequisiteMode"),
                PrerequisiteMode.AND));
        section.setStoredRule(bool(props.get("storedRule"), false));
        section.setStoredRuleJson(text(props.get("storedRuleJson")));
        section.setGateRulesVersion(integer(props.get("gateRulesVersion"), 0));
        section.setRequirementIds(uuids(props.get("requirementIds")));
        return section;
    }

    /**
     * Nodo a partir de sus propiedades.
     *
     * @param props propiedades tal como las devuelve Neo4j
     * @return el nodo, con las relaciones vacías
     */
    static GraphNode node(Map<String, Object> props) {
        GraphNode node = new GraphNode();
        node.setId(uuid(props.get("id")));
        node.setType(enumValue(NodeType.class, props.get("type")));
        node.setName(text(props.get("name")));
        node.setDescription(text(props.get("description")));
        node.setIconKey(enumValue(IconKey.class, props.get("iconKey")));
        node.setSortOrder(integer(props.get("sortOrder"), 0));
        node.setMandatory(bool(props.get("mandatory"), false));
        node.setLivesPolicy(enumValue(LivesPolicy.class, props.get("livesPolicy"), LivesPolicy.STANDARD));
        node.setAvailable(bool(props.get("available"), true));
        node.setAvailableFrom(instant(props.get("availableFrom")));
        node.setAvailableUntil(instant(props.get("availableUntil")));
        node.setAllowedRetries(integer(props.get("allowedRetries")));
        node.setTimeLimitMinutes(integer(props.get("timeLimitMinutes")));
        node.setAllowedItemEffects(text(props.get("allowedItemEffects")));
        node.setUsesAi(boolObject(props.get("usesAi")));
        node.setAiMode(enumValue(AiMode.class, props.get("aiMode")));
        node.setAgentLevel(enumValue(AgentLevel.class, props.get("agentLevel")));
        node.setAiRoles(text(props.get("aiRoles")));
        node.setChallengeUnavailable(bool(props.get("challengeUnavailable"), false));
        node.setChallengePublished(bool(props.get("challengePublished"), true));
        node.setChallengeId(uuid(props.get("challengeId")));
        node.setContentId(uuid(props.get("contentId")));
        node.setDifficulty(text(props.get("difficulty")));
        node.setResourceUrl(text(props.get("resourceUrl")));
        node.setResourceType(enumValue(ResourceType.class, props.get("resourceType")));
        node.setBiome(text(props.get("biome")));
        node.setX(integer(props.get("x")));
        node.setY(integer(props.get("y")));
        node.setCreatedAt(instant(props.get("createdAt")));
        node.setDeletedAt(instant(props.get("deletedAt")));
        node.setPrerequisiteMode(enumValue(PrerequisiteMode.class, props.get("prerequisiteMode"),
                PrerequisiteMode.AND));
        node.setStoredRule(bool(props.get("storedRule"), false));
        node.setStoredRuleJson(text(props.get("storedRuleJson")));
        node.setGateRulesVersion(integer(props.get("gateRulesVersion"), 0));
        node.setRequirementIds(uuids(props.get("requirementIds")));
        return node;
    }

    private static String text(Object stored) {
        return stored == null ? null : stored.toString();
    }

    private static UUID uuid(Object stored) {
        if (stored == null) {
            return null;
        }
        return stored instanceof UUID value ? value : UUID.fromString(stored.toString());
    }

    private static List<UUID> uuids(Object stored) {
        if (!(stored instanceof Collection<?> values)) {
            return List.of();
        }
        return values.stream().map(Neo4jScalarMapper::uuid).filter(Objects::nonNull).toList();
    }

    private static boolean bool(Object stored, boolean fallback) {
        return stored instanceof Boolean value ? value : fallback;
    }

    private static Boolean boolObject(Object stored) {
        return stored instanceof Boolean value ? value : null;
    }

    private static Integer integer(Object stored) {
        return stored instanceof Number value ? value.intValue() : null;
    }

    private static int integer(Object stored, int fallback) {
        Integer value = integer(stored);
        return value == null ? fallback : value;
    }

    private static Instant instant(Object stored) {
        if (stored == null) {
            return null;
        }
        if (stored instanceof Instant value) {
            return value;
        }
        if (stored instanceof ZonedDateTime value) {
            return value.toInstant();
        }
        if (stored instanceof OffsetDateTime value) {
            return value.toInstant();
        }
        if (stored instanceof LocalDateTime value) {
            return value.toInstant(ZoneOffset.UTC);
        }
        return Instant.parse(stored.toString());
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, Object stored) {
        return stored == null ? null : Enum.valueOf(type, stored.toString());
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, Object stored, E fallback) {
        E value = enumValue(type, stored);
        return value == null ? fallback : value;
    }
}
