package com.utn.tpi.roadmap.common.web;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Catálogo unificado de códigos y parámetros de error (#214).
 * Cumple el contrato común de errores (RFC 7807/9457): cada clave de
 * {@code messages.properties} resuelve a un código canónico de
 * {@link RoadmapErrorCode} (fuente única) y a un mapa de parámetros con nombre.
 */
@SuppressWarnings({"PMD.CyclomaticComplexity", "PMD.CognitiveComplexity"})
public final class ErrorCatalog {

    /** Parámetro roadmapId. */
    private static final String PARAM_ROADMAP_ID = "roadmapId";
    /** Parámetro nodeId. */
    private static final String PARAM_NODE_ID = "nodeId";
    /** Parámetro sectionId. */
    private static final String PARAM_SECTION_ID = "sectionId";
    /** Parámetro parentSectionId. */
    private static final String PARAM_PARENT_SECTION_ID = "parentSectionId";
    /** Parámetro challengeId. */
    private static final String PARAM_CHALLENGE_ID = "challengeId";
    /** Parámetro prerequisiteId. */
    private static final String PARAM_PREREQUISITE_ID = "prerequisiteId";
    /** Parámetro courseCohortId. */
    private static final String PARAM_COURSE_COHORT_ID = "courseCohortId";
    /** Límite superior informado en errores de validación. */
    private static final String PARAM_MAX = "max";
    /** Parámetro name. */
    private static final String PARAM_NAME = "name";
    /** Parámetro materialId. */
    private static final String PARAM_MATERIAL_ID = "materialId";
    /** Parámetro position. */
    private static final String PARAM_POSITION = "position";
    /** Parámetro elementId. */
    private static final String PARAM_ELEMENT_ID = "elementId";
    /** Dependencia courses. */
    private static final String DEP_COURSES = "courses";
    /** Dependencia accounting. */
    private static final String DEP_ACCOUNTING = "accounting";

    /**
     * Error resuelto con su código canónico y sus parámetros.
     * @param code código de error canónico
     * @param params mapa de parámetros de contexto
     */
    public record ResolvedError(String code, Map<String, Object> params) {
    }

    private ErrorCatalog() {
    }

    /**
     * Resuelve el código y los parámetros de una clave de error.
     * Los errores de dependencia y los de negocio salen del catálogo; cualquier
     * clave desconocida cae a {@code INTERNAL_ERROR}.
     * @param messageKey clave de error sin prefijo
     * @param args argumentos pasados a ApiException
     * @return error resuelto
     */
    public static ResolvedError resolve(String messageKey, Object... args) {
        if (messageKey == null) {
            return internalError();
        }
        Object[] safeArgs = args != null ? args : new Object[0];
        ResolvedError service = resolveServiceError(messageKey);
        if (service != null) {
            return service;
        }
        RoadmapErrorCode error = RoadmapErrorCode.byMessageKey(messageKey);
        if (error != null) {
            return new ResolvedError(error.name(), businessParams(messageKey, safeArgs));
        }
        return internalError();
    }

    private static ResolvedError internalError() {
        return known(RoadmapErrorCode.INTERNAL_ERROR, Collections.emptyMap());
    }

    private static ResolvedError resolveServiceError(String messageKey) {
        return switch (messageKey) {
            case "courses.catalog-unavailable" -> serviceUnavailable(DEP_COURSES, "catalog");
            case "courses.ownership-unavailable" -> serviceUnavailable(DEP_COURSES, "ownership");
            case "courses.ownership-token-unavailable" -> serviceUnavailable("users", "technical-token");
            case "courses.material-unavailable" -> serviceUnavailable(DEP_COURSES, "material");
            case "courses.groups-unavailable" -> serviceUnavailable(DEP_COURSES, "groups");
            case "courses.participants-unavailable" -> serviceUnavailable(DEP_COURSES, "participants");
            case "courses.restrictions-unavailable" -> serviceUnavailable(DEP_COURSES, "restrictions");
            case "organization.context-unavailable" -> serviceUnavailable("roadmap", "organization-context");
            case "authz.unavailable" -> serviceUnavailable("users", "authz");
            case "courses.parameters-unavailable" -> serviceUnavailable(DEP_COURSES, "parameters");
            case "courses.ai-policy-unavailable" -> serviceUnavailable(DEP_COURSES, "ai-policy");
            case "motor.catalog-unavailable" -> serviceUnavailable("engine", "catalog");
            case "motor.attempt-stakes-unavailable" -> serviceUnavailable("engine", "attempt-stakes");
            case "backoffice.par-unavailable" -> serviceUnavailable("backoffice", "parameters");
            case "inventory.items-unavailable" -> serviceUnavailable(DEP_ACCOUNTING, "items");
            case "inventory.unavailable" -> serviceUnavailable(DEP_ACCOUNTING, "lives");
            case "market.robot-skins-unavailable" -> serviceUnavailable("market", "robot-skins");
            case "inventory.access-rejected" -> badGateway(DEP_ACCOUNTING);
            case "inventory.request-rejected" -> badGateway(DEP_ACCOUNTING);
            default -> null;
        };
    }

    private static Map<String, Object> businessParams(String messageKey, Object... safeArgs) {
        return switch (messageKey) {
            case "roadmap.not-found" -> singleParam(PARAM_COURSE_COHORT_ID, safeArgs, 0);
            case "roadmap.not-found-by-id" -> singleParam(PARAM_ROADMAP_ID, safeArgs, 0);
            case "sync.job-not-found", "recovery.job-not-found", "recovery.job-conflict" ->
                    singleParam("jobId", safeArgs, 0);
            case "recovery.challenge-required", "recovery.candidate-archived" ->
                    singleParam(PARAM_CHALLENGE_ID, safeArgs, 0);
            case "layout.invalid" -> twoParams("key", 0, "reason", 1, safeArgs);
            case "roadmap.multiple-not-allowed" -> singleParam(PARAM_COURSE_COHORT_ID, safeArgs, 0);
            case "roadmap.name-taken" -> singleParam(PARAM_NAME, safeArgs, 0);
            case "roadmap.primary-archive" -> singleParam(PARAM_ROADMAP_ID, safeArgs, 0);
            case "roadmap.primary-hidden" -> singleParam(PARAM_ROADMAP_ID, safeArgs, 0);
            case "roadmap.conflict" -> singleParam(PARAM_COURSE_COHORT_ID, safeArgs, 0);
            case "roadmap.clone-group-unsupported" -> singleParam("groupId", safeArgs, 0);
            case "roadmap.group-unknown" -> singleParam("groupId", safeArgs, 0);
            case "roadmap.group-uncovered" -> singleParam("groupIds", safeArgs, 0);
            case "roadmap.not-visible" -> singleParam(PARAM_ROADMAP_ID, safeArgs, 0);
            case "section.not-found" -> singleParam(PARAM_SECTION_ID, safeArgs, 0);
            case "section.duplicate-name" -> singleParam(PARAM_NAME, safeArgs, 0);
            case "section.parent-invalid" -> singleParam(PARAM_PARENT_SECTION_ID, safeArgs, 0);
            case "section.too-deep" -> twoParams(PARAM_PARENT_SECTION_ID, 0, "maxDepth", 1, safeArgs);
            case "section.parent-immutable" -> singleParam(PARAM_SECTION_ID, safeArgs, 0);
            case "section.has-subsections" -> twoParams(PARAM_SECTION_ID, 0, "subsections", 1, safeArgs);
            case "course.sections-legacy-roadmap-ambiguous" ->
                    twoParams(PARAM_POSITION, 0, "unit", 1, safeArgs);
            case "node.not-found" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.duplicate-name" -> singleParam(PARAM_NAME, safeArgs, 0);
            case "node.not-a-challenge" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.not-content" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.content-unknown" -> singleParam(PARAM_MATERIAL_ID, safeArgs, 0);
            case "node.content-not-published" -> singleParam(PARAM_MATERIAL_ID, safeArgs, 0);
            case "node.content-section-not-synced" -> singleParam(PARAM_MATERIAL_ID, safeArgs, 0);
            case "node.challenge-required" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.challenge-unexpected" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.challenge-unknown" -> singleParam(PARAM_CHALLENGE_ID, safeArgs, 0);
            case "challenge.not-found-in-roadmap" -> singleParam(PARAM_CHALLENGE_ID, safeArgs, 0);
            case "node.challenge-not-published" -> singleParam(PARAM_CHALLENGE_ID, safeArgs, 0);
            case "node.challenge-not-owner" -> singleParam(PARAM_CHALLENGE_ID, safeArgs, 0);
            case "node.challenge-type-mismatch" -> singleParam(PARAM_CHALLENGE_ID, safeArgs, 0);
            case "node.lives-policy-requires-challenge", "node.recovery-system-managed" ->
                    singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.retries-out-of-range" -> twoParams(PARAM_NODE_ID, 0, "maxRetries", 1, safeArgs);
            case "node.difficulty-unknown" -> twoParams(PARAM_NODE_ID, 0, "difficulty", 1, safeArgs);
            case "node.exam-time-limit-required" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.resource-unexpected" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.resource-type-without-url" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.prerequisite-pending" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.prerequisite-cycle" ->
                    twoParams(PARAM_NODE_ID, 0, PARAM_PREREQUISITE_ID, 1, safeArgs);
            case "node.prerequisite-invalid", "node.recovery-prerequisite" ->
                    twoParams(PARAM_NODE_ID, 0, PARAM_PREREQUISITE_ID, 1, safeArgs);
            case "node.prerequisite-out-of-scope" ->
                    twoParams(PARAM_NODE_ID, 0, PARAM_PREREQUISITE_ID, 1, safeArgs);
            case "node.prerequisite-duplicate" ->
                    twoParams(PARAM_NODE_ID, 0, PARAM_PREREQUISITE_ID, 1, safeArgs);
            case "node.recovery-node-referenced", "node.recovery-has-prerequisites",
                    "node.recovery-node-has-prerequisites" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.out-of-course" ->
                    twoParams(PARAM_NODE_ID, 0, PARAM_COURSE_COHORT_ID, 1, safeArgs);
            case "node.unavailable" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.unit-unresolved" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.icon-requires-challenge" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "section.prerequisite-pending", "section.boundaries-subsection" ->
                    singleParam(PARAM_SECTION_ID, safeArgs, 0);
            case "section.prerequisite-cycle" ->
                    twoParams(PARAM_SECTION_ID, 0, PARAM_PREREQUISITE_ID, 1, safeArgs);
            case "section.prerequisite-invalid", "section.prerequisite-containment" ->
                    twoParams(PARAM_SECTION_ID, 0, PARAM_PREREQUISITE_ID, 1, safeArgs);
            case "node.section-invalid" -> twoParams(PARAM_SECTION_ID, 0, PARAM_NODE_ID, 1, safeArgs);
            case "node.order-conflict" -> twoParams(PARAM_NODE_ID, 0, "otherNodeId", 1, safeArgs);
            case "node.boundary-reserved" -> singleParam("nodeType", safeArgs, 0);
            case "node.boundary-fixed", "node.boundary-no-prerequisites",
                    "node.ai-locked" ->
                    singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.ai-not-available" -> singleParam(PARAM_COURSE_COHORT_ID, safeArgs, 0);
            case "node.exam-no-items" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "node.item-effect-invalid" -> singleParam("effect", safeArgs, 0);
            case "node.leaves-without-path" -> singleParam("nodes", safeArgs, 0);
            case "relation.type-unknown" -> singleParam("relationType", safeArgs, 0);
            case "relation.requires-uses-rules" -> Collections.emptyMap();
            case "relation.endpoints-invalid" -> twoParams("sourceId", 0, "targetId", 1, safeArgs);
            case "relation.self" -> singleParam(PARAM_ELEMENT_ID, safeArgs, 0);
            case "relation.duplicate" -> twoParams("sourceId", 0, "targetId", 1, safeArgs);
            case "relation.not-found" -> singleParam("relationId", safeArgs, 0);
            case "schema.property-unknown" -> singleParam("property", safeArgs, 0);
            case "graph.unavailable", "graph.pass-running" -> Collections.emptyMap();
            case "outbox.not-redrivable" -> singleParam("eventId", safeArgs, 0);
            case "graph.availability-window-invalid" -> singleParam(PARAM_ELEMENT_ID, safeArgs, 0);
            case "node.type-unknown" -> twoParams("nodeType", 0, "allowed", 1, safeArgs);
            case "xp-history.sort-unknown" -> singleParam("order", safeArgs, 0);
            case "xp-history.range-invalid" -> twoParams("from", 0, "to", 1, safeArgs);
            case "ranking.query-invalid" -> twoParams("parameter", 0, "value", 1, safeArgs);
            case "ranking.order-requires-primary" -> singleParam(PARAM_COURSE_COHORT_ID, safeArgs, 0);
            case "course.archived" -> singleParam(PARAM_COURSE_COHORT_ID, safeArgs, 0);
            case "course.not-owner" -> singleParam(PARAM_COURSE_COHORT_ID, safeArgs, 0);
            case "course.cohort-not-found" -> singleParam(PARAM_COURSE_COHORT_ID, safeArgs, 0);
            case "course.section-link-duplicate" -> singleParam(PARAM_SECTION_ID, safeArgs, 0);
            case "course.sections-required" -> Collections.emptyMap();
            case "course.section-invalid" -> Collections.emptyMap();
            case "course.section-duplicate" -> singleParam(PARAM_SECTION_ID, safeArgs, 0);
            case "course.section-order-invalid" -> twoParams(PARAM_NAME, 0, PARAM_POSITION, 1, safeArgs);
            case "student.not-enrolled" -> singleParam(PARAM_COURSE_COHORT_ID, safeArgs, 0);
            case "student.no-lives" -> Collections.emptyMap();
            case "group.selection-required" -> Collections.emptyMap();
            case "group.not-member" -> singleParam(PARAM_COURSE_COHORT_ID, safeArgs, 0);
            case "group.not-found" -> singleParam("groupId", safeArgs, 0);
            case "group.restricted" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "group.progress-invalid" -> twoParams("parameter", 0, "value", 1, safeArgs);
            case "upcoming.param-invalid" -> twoParams("parameter", 0, "value", 1, safeArgs);
            case "calendar.range-invalid" -> twoParams("from", 0, "to", 1, safeArgs);
            case "date.restricted" -> singleParam(PARAM_NODE_ID, safeArgs, 0);
            case "badge.not-system" -> singleParam("badge_id", safeArgs, 0);
            case "badge.duplicate-rule" -> singleParam(PARAM_NAME, safeArgs, 0);
            case "badge.value-out-of-range" -> twoParams("criterion", 0, PARAM_MAX, 1, safeArgs);
            case "badge.criterion-not-allowed" -> singleParam("criterion", safeArgs, 0);
            case "dialogues.too-large" -> singleParam(PARAM_MAX, safeArgs, 0);
            case "character.invalid-json" -> singleParam("field", safeArgs, 0);
            case "student-exception.empty", "student-exception.until-not-future",
                    "student-exception.concurrent-save" -> singleParam("node_id", safeArgs, 0);
            case "student-exception.student-not-enrolled" -> singleParam("student_id", safeArgs, 0);
            case "badge.not-found" -> singleParam("badgeId", safeArgs, 0);
            case "badge.duplicate-name" -> singleParam(PARAM_NAME, safeArgs, 0);
            case "badge.system-readonly" -> singleParam("badgeId", safeArgs, 0);
            case "badge.icon-invalid" -> singleParam("icon", safeArgs, 0);
            case "badge.value-required" -> singleParam("criterion", safeArgs, 0);
            case "badge.node-required" -> Collections.emptyMap();
            case "avatar.too-large" -> singleParam(PARAM_MAX, safeArgs, 0);
            case "mentor.name-too-long", "mentor.look-too-large" -> singleParam(PARAM_MAX, safeArgs, 0);
            case "rule.malformed" -> Collections.emptyMap();
            case "rule.too-deep" -> singleParam(PARAM_MAX, safeArgs, 0);
            case "rule.empty-group" -> Collections.emptyMap();
            case "rule.min-xp-negative" -> singleParam("minXp", safeArgs, 0);
            case "rule.duplicate-operand" -> singleParam(PARAM_ELEMENT_ID, safeArgs, 0);
            case "rule.request-incomplete" -> Collections.emptyMap();
            case "rule.optional-prerequisite", "rule.self-reference" ->
                    singleParam(PARAM_ELEMENT_ID, safeArgs, 0);
            case "inventory.account-not-found" -> twoParams(PARAM_COURSE_COHORT_ID, 0, "studentId", 1, safeArgs);
            case "chest.attempt-not-found" -> singleParam("attemptId", safeArgs, 0);
            case "chest.card-out-of-range" -> singleParam("maxIndex", safeArgs, 0);
            default -> Collections.emptyMap();
        };
    }

    /**
     * Envuelve un código del enum con sus parámetros.
     * @param error código canónico
     * @param params parámetros de contexto
     * @return error resuelto
     */
    private static ResolvedError known(RoadmapErrorCode error, Map<String, Object> params) {
        return new ResolvedError(error.name(), params);
    }

    /**
     * Error de dependencia caída: siempre {@code SERVICE_UNAVAILABLE} con
     * {@code dependency} y, si corresponde, {@code resource}.
     * @param dependency servicio que no responde
     * @param resource qué se estaba consultando, o null
     * @return error resuelto
     */
    private static ResolvedError serviceUnavailable(String dependency, String resource) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("dependency", dependency);
        if (resource != null) {
            map.put("resource", resource);
        }
        return new ResolvedError(RoadmapErrorCode.SERVICE_UNAVAILABLE.name(), Collections.unmodifiableMap(map));
    }

    /**
     * Dependencia que respondió algo inesperado: {@code BAD_GATEWAY} con
     * {@code dependency}.
     * @param dependency servicio que respondió mal
     * @return error resuelto
     */
    private static ResolvedError badGateway(String dependency) {
        return new ResolvedError(RoadmapErrorCode.BAD_GATEWAY.name(), Map.of("dependency", dependency));
    }

    private static Map<String, Object> singleParam(String key, Object[] args, int index) {
        return singleParam(key, args, index, null);
    }

    /**
     * Un único parámetro con nombre y valor por defecto.
     * @param key nombre del parámetro
     * @param args argumentos
     * @param index posición del argumento
     * @param defaultVal valor a usar si el argumento no vino
     * @return mapa con el parámetro, o vacío si no vino ni hay default
     */
    private static Map<String, Object> singleParam(String key, Object[] args, int index, Object defaultVal) {
        Object val = (args.length > index && args[index] != null) ? args[index] : defaultVal;
        return val != null ? Map.of(key, val) : Collections.emptyMap();
    }

    private static Map<String, Object> twoParams(String k1, int i1, String k2, int i2, Object... args) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (args.length > i1 && args[i1] != null) {
            map.put(k1, args[i1]);
        }
        if (args.length > i2 && args[i2] != null) {
            map.put(k2, args[i2]);
        }
        return Collections.unmodifiableMap(map);
    }
}
