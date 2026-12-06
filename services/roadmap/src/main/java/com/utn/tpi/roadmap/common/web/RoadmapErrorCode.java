package com.utn.tpi.roadmap.common.web;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Códigos de error del servicio (#214): cada valor de negocio guarda la clave
 * de {@code messages.properties} del {@code detail}; los genéricos compartidos
 * (VALIDATION_ERROR, SERVICE_UNAVAILABLE, ...) no llevan clave propia. El
 * estado HTTP lo fija quien lanza el error (o el mapeo genérico por estado).
 * Es el {@code enum} del campo {@code code} documentado en el OpenAPI.
 */
public enum RoadmapErrorCode {

    /** 404: el curso no tiene roadmap. */
    ROADMAP_NOT_FOUND("roadmap.not-found"),

    /** 404: el roadmap pedido no existe. */
    ROADMAP_NOT_FOUND_BY_ID("roadmap.not-found-by-id"),

    /** 428: falta la precondición de edición del layout. */
    ROADMAP_LAYOUT_PRECONDITION_REQUIRED("layout.precondition-required"),

    /** 412: el layout cambió desde la última lectura del editor. */
    ROADMAP_LAYOUT_PRECONDITION_FAILED("layout.precondition-failed"),

    /** 422: el documento visual es inválido. */
    ROADMAP_LAYOUT_INVALID("layout.invalid"),

    /** 409: segundo roadmap con el ajuste de varios roadmaps apagado (T-57.1). */
    ROADMAP_MULTIPLE_NOT_ALLOWED("roadmap.multiple-not-allowed"),

    /** 409: ya hay un roadmap con ese nombre en el curso (T-57.1). */
    ROADMAP_NAME_TAKEN("roadmap.name-taken"),

    /** 400: el nombre del roadmap es obligatorio (T-57.1). */
    ROADMAP_NAME_REQUIRED("roadmap.name-required"),

    /** 409: el principal no se archiva (T-57.2). */
    ROADMAP_PRIMARY_ARCHIVE("roadmap.primary-archive"),

    /** 409: el principal no se oculta a los alumnos, se elige otro primero. */
    ROADMAP_PRIMARY_HIDDEN("roadmap.primary-hidden"),

    /** 400: el principal no se desmarca, se elige otro (T-57.2). */
    ROADMAP_PRIMARY_UNSET("roadmap.primary-unset"),
    /** The primary roadmap cannot stop mirroring Courses sections. */
    ROADMAP_PRIMARY_OWN("roadmap.primary-own"),

    /** 409: otra gestión simultánea de los roadmaps del curso ganó (T-57). */
    ROADMAP_CONFLICT("roadmap.conflict"),

    /** 404: la sección no existe. */
    ROADMAP_SECTION_NOT_FOUND("section.not-found"),

    /** 409: ya hay una sección activa con ese nombre. */
    ROADMAP_SECTION_DUPLICATE_NAME("section.duplicate-name"),

    /** 409: la visibilidad de las unidades sincronizadas la controla Courses. */
    ROADMAP_SECTION_VISIBILITY_FROM_COURSES("section.visibility-from-courses"),

    /** 400: el padre de la subsección no está vivo en el roadmap (T-58.2). */
    ROADMAP_SECTION_PARENT_INVALID("section.parent-invalid"),

    /** 400: el padre ya está en el nivel más profundo de subsecciones (HU-58). */
    ROADMAP_SECTION_TOO_DEEP("section.too-deep"),

    /** 400: una sección no cambia de padre después del alta (T-58.2). */
    ROADMAP_SECTION_PARENT_IMMUTABLE("section.parent-immutable"),

    /** 409: la unidad todavía tiene subsecciones vigentes (T-58.2). */
    ROADMAP_SECTION_HAS_SUBSECTIONS("section.has-subsections"),

    /** 409: no se puede vincular automáticamente una unidad. */
    ROADMAP_SECTIONS_LEGACY_AMBIGUOUS("course.sections-legacy-roadmap-ambiguous"),

    /** 404: el nodo no existe en el curso. */
    ROADMAP_NODE_NOT_FOUND("node.not-found"),

    /** 400: Idempotency-Key is not 8-128 visible ASCII characters. */
    ROADMAP_IDEMPOTENCY_KEY_INVALID("node.idempotency-key-invalid"),

    /** 409: Idempotency-Key already used with another node request. */
    ROADMAP_IDEMPOTENCY_KEY_CONFLICT("node.idempotency-key-conflict"),

    /** 409: ya hay un nodo activo con ese nombre. */
    ROADMAP_NODE_DUPLICATE_NAME("node.duplicate-name"),

    /** 409: el nodo no es un desafío iniciable. */
    ROADMAP_NODE_NOT_A_CHALLENGE("node.not-a-challenge"),

    /** 409: el nodo no es un contenido. */
    ROADMAP_NODE_NOT_CONTENT("node.not-content"),

    /** 404: el material no está en la sección de Courses de la unidad. */
    ROADMAP_NODE_CONTENT_UNKNOWN("node.content-unknown"),

    /** 409: el material no está publicado en Courses. */
    ROADMAP_NODE_CONTENT_NOT_PUBLISHED("node.content-not-published"),

    /** 409: la unidad todavía no está sincronizada con Courses. */
    ROADMAP_NODE_CONTENT_SECTION_NOT_SYNCED("node.content-section-not-synced"),

    /** 409: un nodo CONTENT disponible necesita content_id o resource_url. */
    ROADMAP_CONTENT_REQUIRED("node.content-required"),

    /** 400: nodo desafío sin desafío del motor. */
    ROADMAP_NODE_CHALLENGE_REQUIRED("node.challenge-required"),

    /** 400: nodo que no es desafío con desafío del motor. */
    ROADMAP_NODE_CHALLENGE_UNEXPECTED("node.challenge-unexpected"),

    /** 404: el desafío no existe en el motor. */
    ROADMAP_NODE_CHALLENGE_UNKNOWN("node.challenge-unknown"),

    /** 404: el desafío no está asignado a ningún nodo del roadmap (HU-74 Modo Arcade). */
    ROADMAP_CHALLENGE_NOT_FOUND_IN_ROADMAP("challenge.not-found-in-roadmap"),

    /** 409 al asignarlo; 403 en el gate si el desafío aún no se publicó. */
    ROADMAP_NODE_CHALLENGE_NOT_PUBLISHED("node.challenge-not-published"),

    /** 403: el desafío es de otro profesor. */
    ROADMAP_NODE_CHALLENGE_NOT_OWNER("node.challenge-not-owner"),

    /** 400: el tipo del desafío no coincide con el del nodo. */
    ROADMAP_NODE_CHALLENGE_TYPE_MISMATCH("node.challenge-type-mismatch"),

    /** 400: política de vidas/LLM en un nodo que no es desafío. */
    ROADMAP_NODE_LIVES_POLICY_REQUIRES_CHALLENGE("node.lives-policy-requires-challenge"),

    /** Asistente de IA fuera del catálogo. */
    ROADMAP_NODE_AI_ROLE_UNKNOWN("node.ai-role-unknown"),

    /** El PATCH de IA no trajo la marca. */
    ROADMAP_NODE_AI_FLAG_REQUIRED("node.ai-flag-required"),

    /** La marca de IA no es un booleano ni null. */
    ROADMAP_NODE_AI_FLAG_INVALID("node.ai-flag-invalid"),

    /** 400: the AI settings enable the AI but carry no ai_mode. */
    ROADMAP_NODE_AI_MODE_REQUIRED("node.ai-mode-required"),

    /** 400: ai_mode is not TUTOR or AGENT. */
    ROADMAP_NODE_AI_MODE_INVALID("node.ai-mode-invalid"),

    /** 400: ai_mode sent while the AI is off or inherited. */
    ROADMAP_NODE_AI_MODE_NOT_ALLOWED("node.ai-mode-not-allowed"),

    /** 400: ai_mode AGENT without an agent_level. */
    ROADMAP_NODE_AGENT_LEVEL_REQUIRED("node.agent-level-required"),

    /** 400: agent_level is not ASSISTED or AGENTIC. */
    ROADMAP_NODE_AGENT_LEVEL_INVALID("node.agent-level-invalid"),

    /** 400: agent_level sent without ai_mode AGENT. */
    ROADMAP_NODE_AGENT_LEVEL_NOT_ALLOWED("node.agent-level-not-allowed"),

    /** 400: los reintentos superan el tope configurado (HU-41 CA2). */
    ROADMAP_NODE_RETRIES_OUT_OF_RANGE("node.retries-out-of-range"),

    /** 400: la dificultad no es una clave del PAR-01 efectivo. */
    ROADMAP_NODE_DIFFICULTY_UNKNOWN("node.difficulty-unknown"),

    /**
     * 400: un examen necesita un tiempo límite para reservar el resultado
     * hasta el cierre.
     */
    ROADMAP_NODE_EXAM_TIME_LIMIT_REQUIRED("node.exam-time-limit-required"),

    /** 400: granularidad de timeline no soportada. */
    TIMELINE_GRANULARITY_UNSUPPORTED("timeline.granularity-unsupported"),

    /** 400: rango de timeline inválido o demasiado extenso. */
    TIMELINE_RANGE_INVALID("timeline.range-invalid"),

    /** 400: material externo en un nodo que no es contenido. */
    ROADMAP_NODE_RESOURCE_UNEXPECTED("node.resource-unexpected"),

    /** 400: el tipo de material requiere su URL. */
    ROADMAP_NODE_RESOURCE_URL_REQUIRED("node.resource-type-without-url"),

    /** 403: el nodo todavía tiene prerrequisitos pendientes. */
    ROADMAP_NODE_PREREQUISITE_PENDING("node.prerequisite-pending"),

    /** 409: el prerrequisito cerraría un ciclo. */
    ROADMAP_NODE_PREREQUISITE_CYCLE("node.prerequisite-cycle"),

    /** 400: el prerrequisito es de otro curso. */
    ROADMAP_NODE_PREREQUISITE_INVALID("node.prerequisite-invalid"),

    /** 400: un nodo de recuperación de vida no puede bloquear a otro elemento. */
    ROADMAP_NODE_RECOVERY_PREREQUISITE("node.recovery-prerequisite"),

    /** 409: el prerrequisito queda fuera del alcance de visibilidad. */
    ROADMAP_NODE_PREREQUISITE_OUT_OF_SCOPE("node.prerequisite-out-of-scope"),

    /** 409: el prerrequisito está repetido. */
    ROADMAP_NODE_PREREQUISITE_DUPLICATE("node.prerequisite-duplicate"),

    /** 400: la unidad destino de un nodo es de otro roadmap. */
    ROADMAP_NODE_SECTION_INVALID("node.section-invalid"),

    /** 409: el movimiento rompe el orden estricto: prerrequisito o dependiente. */
    ROADMAP_NODE_ORDER_CONFLICT("node.order-conflict"),

    /** 403: el nodo no pertenece al curso. */
    ROADMAP_NODE_OUT_OF_COURSE("node.out-of-course"),

    /** 403: el nodo no está disponible en este momento. */
    ROADMAP_NODE_UNAVAILABLE("node.unavailable"),

    /** 403: Courses no reconoce la sección de la unidad. */
    ROADMAP_NODE_UNIT_UNRESOLVED("node.unit-unresolved"),

    /** 400: el ícono de desafío solo va en nodos de desafío o examen. */
    ROADMAP_NODE_ICON_REQUIRES_CHALLENGE("node.icon-requires-challenge"),

    /** 403: la unidad todavía tiene unidades requisito pendientes. */
    ROADMAP_SECTION_PREREQUISITE_PENDING("section.prerequisite-pending"),

    /** 409: el requisito de unidad cerraría un ciclo. */
    ROADMAP_SECTION_PREREQUISITE_CYCLE("section.prerequisite-cycle"),

    /** 400: el requisito de unidad es de otro roadmap o es ella misma. */
    ROADMAP_SECTION_PREREQUISITE_INVALID("section.prerequisite-invalid"),

    /** 409: una zona exigiría a su unidad o la unidad a su zona (T-58.2). */
    ROADMAP_SECTION_PREREQUISITE_CONTAINMENT("section.prerequisite-containment"),

    /** 400: START y END los crea el sistema (HU-64, T-64.1). */
    ROADMAP_NODE_BOUNDARY_RESERVED("node.boundary-reserved"),

    /** 400: el inicio y el fin no se mueven ni se marcan obligatorios. */
    ROADMAP_NODE_BOUNDARY_FIXED("node.boundary-fixed"),

    /** 409: un nodo de examen no admite efectos de ítem. */
    ROADMAP_NODE_EXAM_NO_ITEMS("node.exam-no-items"),

    /** 400: un código de efecto de ítem no está en el catálogo. */
    ROADMAP_NODE_ITEM_EFFECT_INVALID("node.item-effect-invalid"),

    /** 409: Courses no habilitó la IA de la cohorte (falta la calibración aprobada). */
    ROADMAP_NODE_AI_NOT_AVAILABLE("node.ai-not-available"),

    /** 409: un alumno ya cerró un intento en el nodo; sus ajustes de IA no se editan. */
    ROADMAP_NODE_AI_LOCKED("node.ai-locked"),

    /**
     * 400: una subsección usa el inicio y el fin de su unidad; no se le
     * restauran propios.
     */
    ROADMAP_SECTION_BOUNDARIES_SUBSECTION("section.boundaries-subsection"),

    /** 400: el inicio y el fin no participan de los prerrequisitos. */
    ROADMAP_NODE_BOUNDARY_NO_PREREQUISITES("node.boundary-no-prerequisites"),

    /** 409: la baja dejaría nodos sin camino desde el inicio (HU-64, T-64.2). */
    ROADMAP_NODE_LEAVES_WITHOUT_PATH("node.leaves-without-path"),

    /** 400: el tipo de relación no está en el catálogo (HU-65, T-65.5). */
    ROADMAP_RELATION_TYPE_UNKNOWN("relation.type-unknown"),

    /** 400: un requires se arma con las reglas, no como relación suelta. */
    ROADMAP_RELATION_REQUIRES_USES_RULES("relation.requires-uses-rules"),

    /** 400: las piezas no son dos nodos o dos unidades del roadmap. */
    ROADMAP_RELATION_ENDPOINTS_INVALID("relation.endpoints-invalid"),

    /** 400: una pieza no se relaciona consigo misma. */
    ROADMAP_RELATION_SELF("relation.self"),

    /** 409: ya existe una relación de ese tipo entre las dos piezas. */
    ROADMAP_RELATION_DUPLICATE("relation.duplicate"),

    /** 404: la relación informativa no existe en el roadmap. */
    ROADMAP_RELATION_NOT_FOUND("relation.not-found"),

    /** 400: el cuerpo trae un campo que no es del modelo (T-18.7, DEC-018). */
    ROADMAP_PROPERTY_UNKNOWN("schema.property-unknown"),

    /** 503: Neo4j no está disponible; no se reconstruye ni se reconcilia (T-18.2). */
    ROADMAP_GRAPH_UNAVAILABLE("graph.unavailable"),

    /** 409: ya hay una reconstrucción o reconciliación de Neo4j en curso (T-18.2). */
    ROADMAP_GRAPH_PASS_RUNNING("graph.pass-running"),

    /** 400: la ventana de disponibilidad abre después de cerrar. */
    ROADMAP_AVAILABILITY_WINDOW_INVALID("graph.availability-window-invalid"),

    /** 400: el tipo de nodo no está en el catálogo (T-18.7, DEC-018). */
    ROADMAP_NODE_TYPE_UNKNOWN("node.type-unknown"),

    /** 409: el curso está archivado, el roadmap es de solo lectura. */
    ROADMAP_COURSE_ARCHIVED("course.archived"),

    /** 403: no es el profesor dueño del curso. */
    ROADMAP_COURSE_NOT_OWNER("course.not-owner"),

    /** 404: la cohorte no existe en Courses. */
    ROADMAP_COHORT_NOT_FOUND("course.cohort-not-found"),

    /** 503: Courses rechazó el token de contents. */
    COURSES_CONTENTS_SCOPE_REJECTED("courses.contents-scope-rejected"),

    /** 503: Courses no respondió las cohortes asignadas al docente (F-05). */
    COURSES_COHORTS_UNAVAILABLE("courses.cohorts-unavailable"),

    /** 409: la sección de Courses está vinculada más de una vez. */
    ROADMAP_COURSES_SECTION_LINK_DUPLICATE("course.section-link-duplicate"),

    /** 400: Courses devolvió un catálogo inválido de secciones. */
    ROADMAP_COURSES_SECTIONS_INVALID_CATALOG("course.sections-required"),

    /** 400: Courses devolvió una sección sin identificador o título válido. */
    ROADMAP_COURSES_SECTION_INVALID("course.section-invalid"),

    /** 400: Courses devolvió una sección duplicada. */
    ROADMAP_COURSES_SECTION_DUPLICATE("course.section-duplicate"),

    /** 400: Courses devolvió una unidad en una posición inválida o repetida. */
    ROADMAP_COURSES_SECTION_ORDER_INVALID("course.section-order-invalid"),

    /** 404: el job de sincronización pedido no existe o no es de esa cohorte. */
    ROADMAP_SYNC_JOB_NOT_FOUND("sync.job-not-found"),

    /** 404: el job de recuperación no existe. */
    RECOVERY_JOB_NOT_FOUND("recovery.job-not-found"),

    /** 409: la acción no corresponde al estado del job de recuperación. */
    RECOVERY_JOB_CONFLICT("recovery.job-conflict"),

    /** 400: falta el desafío de la propuesta de recuperación. */
    RECOVERY_CHALLENGE_REQUIRED("recovery.challenge-required"),

    /** 409: el candidato fue archivado por el Motor. */
    RECOVERY_CANDIDATE_ARCHIVED("recovery.candidate-archived"),

    /** 400: el nodo de recuperación lo crea el backend, no el editor. */
    ROADMAP_NODE_RECOVERY_SYSTEM_MANAGED("node.recovery-system-managed"),

    /** 403: el alumno no está inscripto. */
    ROADMAP_STUDENT_NOT_ENROLLED("student.not-enrolled"),

    /** 403: sin vidas, solo puede iniciar el desafío de recuperación. */
    ROADMAP_STUDENT_NO_LIVES("student.no-lives"),

    /** 400: falta elegir comisión. */
    ROADMAP_GROUP_SELECTION_REQUIRED("group.selection-required"),

    /** 403: no pertenece a esa comisión. */
    ROADMAP_GROUP_NOT_MEMBER("group.not-member"),

    /** 404: la comisión no existe en el curso. */
    ROADMAP_GROUP_NOT_FOUND("group.not-found"),

    /** 403: el nodo pertenece a una unidad de otra comisión. */
    ROADMAP_GROUP_RESTRICTED("group.restricted"),

    /** 400: page/size del avance por comisión no son válidos. */
    ROADMAP_GROUP_PROGRESS_INVALID("group.progress-invalid"),

    /** 400: limit o within_days de los próximos desafíos están fuera de rango. */
    ROADMAP_UPCOMING_PARAM_INVALID("upcoming.param-invalid"),

    /** 400: el rango from/to del calendario de desafíos no es válido. */
    ROADMAP_CALENDAR_RANGE_INVALID("calendar.range-invalid"),

    /** 403: la ventana de fechas de la unidad está cerrada. */
    ROADMAP_DATE_RESTRICTED("date.restricted"),

    /** 404: la insignia no existe en el curso. */
    ROADMAP_BADGE_NOT_FOUND("badge.not-found"),

    /** 409: ya hay una insignia con ese nombre en el curso. */
    ROADMAP_BADGE_DUPLICATE_NAME("badge.duplicate-name"),

    /** 403: la insignia es del sistema, no se puede editar. */
    ROADMAP_BADGE_SYSTEM_READONLY("badge.system-readonly"),

    /** 400: el ícono no está en el catálogo. */
    ROADMAP_BADGE_ICON_INVALID("badge.icon-invalid"),

    /** 400: el criterio necesita un valor mayor a cero. */
    ROADMAP_BADGE_VALUE_REQUIRED("badge.value-required"),

    /** 400: la insignia necesita un nodo del curso. */
    ROADMAP_BADGE_NODE_REQUIRED("badge.node-required"),

    /** 400: el avatar supera el largo permitido. */
    ROADMAP_AVATAR_TOO_LARGE("avatar.too-large"),

    /** 409: dos primeros guardados simultáneos del avatar global. */
    ROADMAP_AVATAR_CONCURRENT_SAVE("avatar.concurrent-save"),

    /** 403: el alumno no posee la skin de robot que quiere equipar. */
    ROBOT_SKIN_NOT_OWNED("robot-skin-not-owned"),

    /** 400: la skin de robot pedida no existe. */
    ROBOT_SKIN_UNKNOWN("robot-skin-unknown"),

    /** 400: el nombre del personaje guía supera el largo permitido (T-69.2). */
    ROADMAP_MENTOR_NAME_TOO_LONG("mentor.name-too-long"),

    /** 400: el aspecto del personaje guía supera el largo permitido (T-69.2). */
    ROADMAP_MENTOR_LOOK_TOO_LARGE("mentor.look-too-large"),

    /** 400: la regla no tiene forma de árbol. */
    ROADMAP_RULE_MALFORMED("rule.malformed"),

    /** 400: la regla tiene demasiados grupos anidados. */
    ROADMAP_RULE_TOO_DEEP("rule.too-deep"),

    /** 400: un grupo de la regla no exige nada. */
    ROADMAP_RULE_EMPTY_GROUP("rule.empty-group"),

    /** 400: el XP mínimo no puede ser negativo. */
    ROADMAP_RULE_MIN_XP_NEGATIVE("rule.min-xp-negative"),

    /** 400: el XP mínimo no es un entero JSON válido. */
    ROADMAP_RULE_MIN_XP_INVALID("rule.min-xp-invalid"),

    /** 400: un elemento está repetido en el mismo grupo. */
    ROADMAP_RULE_DUPLICATE_OPERAND("rule.duplicate-operand"),

    /** 400: falta la regla en el pedido. */
    ROADMAP_RULE_REQUEST_INCOMPLETE("rule.request-incomplete"),

    /** 400: un nodo opcional no puede ser prerrequisito de otro elemento. */
    ROADMAP_RULE_OPTIONAL_PREREQUISITE("rule.optional-prerequisite"),

    /** 400: un elemento se exige a sí mismo, o a un contenedor que lo incluye. */
    ROADMAP_RULE_SELF_REFERENCE("rule.self-reference"),

    /** 503: el ranking no se pudo armar y no hay respaldo en caché (T-45.7). */
    ROADMAP_RANKING_UNAVAILABLE("ranking.unavailable"),

    /** El orden por notas necesita un roadmap principal. */
    ROADMAP_RANKING_ORDER_REQUIRES_PRIMARY("ranking.order-requires-primary"),

    /** 400: page, size, sort o zone del ranking no son válidos. */
    ROADMAP_RANKING_QUERY_INVALID("ranking.query-invalid"),

    /** 400: unknown sort property for XP history. */
    XP_HISTORY_SORT_UNKNOWN("xp-history.sort-unknown"),

    /**
     * 400: invalid XP history period. From is not before to, or an end
     * falls outside the years 0001..9999 in UTC.
     */
    XP_HISTORY_RANGE_INVALID("xp-history.range-invalid"),

    /** 400: todavía no se clona a una comisión (HU-71, HU-61). */
    ROADMAP_CLONE_GROUP_UNSUPPORTED("roadmap.clone-group-unsupported"),

    /** 400: sin la marca de todos hace falta al menos una comisión (T-61.1). */
    ROADMAP_GROUPS_REQUIRED("roadmap.groups-required"),

    /** 400: la comisión no existe en el curso según Courses (T-61.1). */
    ROADMAP_GROUP_UNKNOWN("roadmap.group-unknown"),

    /** 409: un cambio de asignación o archivado dejaría comisiones sin roadmap vigente. */
    ROADMAP_GROUP_UNCOVERED("roadmap.group-uncovered"),

    /** 403: el roadmap es de otra comisión del curso (T-61.2). */
    ROADMAP_NOT_VISIBLE("roadmap.not-visible"),

    /**
     * 409: el roadmap quedaría sin ningún nodo de recuperación de vida al
     * borrar el último o sacarlo de {@code RECOVERY}.
     */
    ROADMAP_RECOVERY_NODE_REQUIRED("roadmap.recovery-node-required"),

    /**
     * 409: el nodo todavía es prerrequisito vigente y se quiere marcar como
     * recuperación.
     */
    ROADMAP_NODE_RECOVERY_NODE_REFERENCED("node.recovery-node-referenced"),

    /** 400: un nodo de recuperación de vida no puede tener prerrequisitos propios. */
    ROADMAP_NODE_RECOVERY_HAS_PREREQUISITES("node.recovery-has-prerequisites"),

    /**
     * 409: el nodo todavía tiene prerrequisitos propios y se quiere marcar como
     * recuperación.
     */
    ROADMAP_NODE_RECOVERY_NODE_HAS_PREREQUISITES("node.recovery-node-has-prerequisites"),

    /** 404: Accounting no tiene la cuenta del alumno. */
    ACCOUNTING_ACCOUNT_NOT_FOUND("inventory.account-not-found"),

    /** 404: el intento del cofre no existe o es de otro alumno. */
    CHEST_ATTEMPT_NOT_FOUND("chest.attempt-not-found"),

    /** 409: se eligió una carta antes de repartir. */
    CHEST_ATTEMPT_NOT_STARTED("chest.not-started"),

    /** 400: la posición elegida no existe en el tablero. */
    CHEST_CARD_OUT_OF_RANGE("chest.card-out-of-range"),

    /** 409: el cofre de este curso está deshabilitado. */
    CHEST_DISABLED("chest.disabled"),

    /** 409: el alumno debe esperar para volver a jugar el cofre. */
    CHEST_COOLDOWN_ACTIVE("chest.cooldown-active"),

    /** 503: una dependencia no responde. */
    SERVICE_UNAVAILABLE(null),

    /** 502: una dependencia respondió algo inesperado. */
    BAD_GATEWAY(null),

    /** 400: el body no pasó la validación. */
    VALIDATION_ERROR(null),

    /** 400: pedido inválido (JSON ilegible, parámetro con tipo inválido). */
    BAD_REQUEST(null),

    /** 401: falta identidad autenticada. */
    UNAUTHENTICATED(null),

    /** 403: rol insuficiente. */
    FORBIDDEN(null),

    /** 503: no se pudieron resolver los permisos porque Users no responde. */
    AUTHZ_UNAVAILABLE("authz.unavailable"),

    /** 404: la ruta no existe. */
    ROUTE_NOT_FOUND(null),

    /** 405: método HTTP no soportado. */
    METHOD_NOT_ALLOWED(null),

    /** 406: media type no aceptable. */
    NOT_ACCEPTABLE(null),

    /** 415: media type no soportado. */
    UNSUPPORTED_MEDIA_TYPE(null),

    /** 413: body demasiado grande. */
    PAYLOAD_TOO_LARGE(null),

    /** 409: el evento outbox no está FAILED y no se puede reintentar. */
    ROADMAP_OUTBOX_NOT_REDRIVABLE("outbox.not-redrivable"),

    /** 409: conflicto genérico. */
    CONFLICT(null),

    /** 429: demasiados pedidos. */
    RATE_LIMITED(null),

    /** 504: una dependencia no respondió a tiempo. */
    TIMEOUT(null),

    /** Error funcional propio: badge.not-system. */
    ROADMAP_BADGE_NOT_SYSTEM("badge.not-system"),

    /** Error funcional propio: badge.duplicate-rule. */
    ROADMAP_BADGE_DUPLICATE_RULE("badge.duplicate-rule"),

    /** Error funcional propio: badge.value-out-of-range. */
    ROADMAP_BADGE_VALUE_OUT_OF_RANGE("badge.value-out-of-range"),

    /** Error funcional propio: badge.criterion-not-allowed. */
    ROADMAP_BADGE_CRITERION_NOT_ALLOWED("badge.criterion-not-allowed"),

    /** Error funcional propio: dialogues.too-large. */
    ROADMAP_DIALOGUES_TOO_LARGE("dialogues.too-large"),

    /** Error funcional propio: character.invalid-json. */
    ROADMAP_CHARACTER_INVALID_JSON("character.invalid-json"),

    /** Error funcional propio: student-exception.empty. */
    ROADMAP_STUDENT_EXCEPTION_EMPTY("student-exception.empty"),

    /** Error funcional propio: student-exception.until-not-future. */
    ROADMAP_STUDENT_EXCEPTION_UNTIL_NOT_FUTURE("student-exception.until-not-future"),

    /** Error funcional propio: student-exception.student-not-enrolled. */
    ROADMAP_STUDENT_EXCEPTION_STUDENT_NOT_ENROLLED("student-exception.student-not-enrolled"),

    /** Error funcional propio: student-exception.concurrent-save. */
    ROADMAP_STUDENT_EXCEPTION_CONCURRENT_SAVE("student-exception.concurrent-save"),

    /** 500: cualquier excepción no prevista. */
    INTERNAL_ERROR(null);

    /** Clave de messages.properties del detail, o null en los genéricos. */
    private final String messageKey;

    /** Índice por clave de {@code messages.properties}, sin los genéricos. */
    private static final Map<String, RoadmapErrorCode> BY_MESSAGE_KEY = buildByMessageKey();

    RoadmapErrorCode(String key) {
        this.messageKey = key;
    }

    /**
     * Clave de {@code messages.properties} del detail.
     * @return la clave, o null en los genéricos
     */
    public String messagesKey() {
        return messageKey;
    }

    /**
     * Código de negocio de una clave de {@code messages.properties}.
     * @param messageKey clave de error sin prefijo
     * @return el código, o null si la clave no es de negocio
     */
    public static RoadmapErrorCode byMessageKey(String messageKey) {
        return BY_MESSAGE_KEY.get(messageKey);
    }

    private static Map<String, RoadmapErrorCode> buildByMessageKey() {
        Map<String, RoadmapErrorCode> map = new LinkedHashMap<>();
        for (RoadmapErrorCode code : values()) {
            if (code.messagesKey() != null) {
                map.put(code.messagesKey(), code);
            }
        }
        return Collections.unmodifiableMap(map);
    }
}
