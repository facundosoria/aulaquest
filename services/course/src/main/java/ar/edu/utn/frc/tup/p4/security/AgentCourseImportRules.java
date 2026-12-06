package ar.edu.utn.frc.tup.p4.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Draft-safety rules for a course import created by an agent. The import is processed by an
 * asynchronous worker that has no {@link AgentContext}, so the raw request body is checked here,
 * before it is queued. Only the part of the canonical document that Courses owns is allowed: existing
 * subject, a private DRAFT cohort, units, sections and quizzes, LINK / VIDEO_EXTERNAL materials, and
 * challenges: theoretical ones (the question types the import validates) and practical ones with a
 * Java template whose files stay inside the allowed paths.
 *
 * <p>The visibility flags of units and sections are the agent's intent: they are stored as sent, and
 * the worker creates everything hidden. Quizzes are always created hidden for an agent. The cohort
 * visibility is PRIVATE, and an omitted one is written as PRIVATE.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.TooManyMethods"})
final class AgentCourseImportRules {

    /** Code of a forbidden field. */
    private static final String NOT_ALLOWED = "agent.field_not_allowed";

    /** Code of a quiz flag that must be false. */
    private static final String MUST_BE_HIDDEN = "agent.import_must_be_hidden";

    /** Code of a visibility flag that is not a boolean. */
    private static final String VISIBILITY_NOT_BOOLEAN = "agent.visibility_must_be_boolean";

    /** Code of a credential-like key anywhere in the document. */
    private static final String CREDENTIAL_FIELD = "agent.credential_field_not_allowed";

    /** Code of a challenge whose type is not in the allow-list. */
    private static final String CHALLENGE_TYPE_NOT_ALLOWED = "agent.challenge_type_not_allowed";

    /** Code of a practical challenge without its template. */
    private static final String TEMPLATE_REQUIRED = "agent.practical_template_required";

    /** Code of a theoretical challenge that carries a template. */
    private static final String TEMPLATE_NOT_ALLOWED = "agent.template_not_allowed";

    /** Code of a practical type the agent may not use. */
    private static final String PRACTICAL_TYPE_NOT_ALLOWED = "agent.practical_type_not_allowed";

    /** Code of a template path that is malformed or outside the allow-list of its category. */
    private static final String TEMPLATE_PATH_NOT_ALLOWED = "agent.template_path_not_allowed";

    /** Code of a malformed body part. */
    private static final String BODY_INVALID = "agent.body_invalid";

    /** Root member of the request that wraps the canonical document. */
    private static final String PAYLOAD = "payload";

    /** Visibility flag of units, sections and quizzes. */
    private static final String IS_VISIBLE = "is_visible";

    /** Challenge type of a theoretical challenge. */
    private static final String THEORETICAL = "THEORETICAL";

    /** Challenge type of a practical challenge. */
    private static final String PRACTICAL_CHALLENGE = "PRACTICAL";

    /** The only practical type a template can carry: the same one the import validator accepts. */
    private static final String TEMPLATE_PRACTICAL_TYPE = "ALGORITHMS_WITH_AUTOMATIC_TESTS";

    /** Template groups that hold files. */
    private static final List<String> TEMPLATE_GROUPS = List.of("starter_files", "visible_tests", "hidden_tests");

    /** Materials an agent may import: external references only. */
    private static final Set<String> MATERIAL_TYPES = Set.of("LINK", "VIDEO_EXTERNAL");

    /** Words of a key, split on separators and camelCase boundaries, that name a credential. */
    private static final Set<String> CREDENTIAL_WORDS = Set.of("token", "password", "passwd", "secret",
            "credential", "credentials", "apikey");

    /** Whole keys, without separators, that name a credential. */
    private static final Set<String> CREDENTIAL_KEYS = Set.of("apikey", "accesskey", "privatekey", "clientsecret",
            "authtoken", "accesstoken", "refreshtoken");

    /** One path segment of a template: a plain name, never empty and never starting with a dot. */
    private static final Pattern TEMPLATE_SEGMENT = Pattern.compile("[A-Za-z0-9_$-][A-Za-z0-9_.$-]*");

    /** Zero-width positions of a camelCase boundary, such as {@code githubToken} or {@code APIKey}. */
    private static final Pattern CAMEL_BOUNDARY = Pattern.compile("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])");

    private AgentCourseImportRules() {
    }

    /**
     * Validates the request and, when it is acceptable, writes the cohort visibility default. The
     * visibility flags of units and sections are left as the agent sent them.
     *
     * @param root parsed request body, modified in place when there are no errors
     * @return the rejections; empty when the body may be queued
     */
    static List<Map<String, Object>> check(JsonNode root) {
        List<Map<String, Object>> errors = new ArrayList<>();
        JsonNode payload = root.get(PAYLOAD);
        if (!(payload instanceof ObjectNode document)) {
            errors.add(AgentRequestGuardFilter.error(PAYLOAD, BODY_INVALID));
            return errors;
        }
        credentialKeys(document, PAYLOAD, errors);
        subjectErrors(document, errors);
        cohort(document, errors);
        units(document, errors);
        return errors;
    }

    private static void subjectErrors(ObjectNode document, List<Map<String, Object>> errors) {
        if (present(document.path("subject").get("create"))) {
            errors.add(AgentRequestGuardFilter.error("payload.subject.create", "agent.import_subject_must_exist"));
        }
    }

    private static void cohort(ObjectNode document, List<Map<String, Object>> errors) {
        if (!(document.get("cohort") instanceof ObjectNode cohort)) {
            return;
        }
        for (String field : List.of("professors", "professor_ids")) {
            JsonNode value = cohort.get(field);
            if (present(value) && !(value.isContainerNode() && value.isEmpty())) {
                errors.add(AgentRequestGuardFilter.error("payload.cohort." + field, NOT_ALLOWED));
            }
        }
        if (present(cohort.get("git_organization"))) {
            errors.add(AgentRequestGuardFilter.error("payload.cohort.git_organization", NOT_ALLOWED));
        }
        JsonNode ai = cohort.get("ai_enabled");
        if (present(ai) && !(ai.isBoolean() && !ai.asBoolean())) {
            errors.add(AgentRequestGuardFilter.error("payload.cohort.ai_enabled", NOT_ALLOWED));
        }
        JsonNode visibility = cohort.get("visibility");
        if (!present(visibility)) {
            cohort.put("visibility", "PRIVATE");
        } else if (!(visibility.isTextual() && "PRIVATE".equals(visibility.asText()))) {
            errors.add(AgentRequestGuardFilter.error("payload.cohort.visibility", NOT_ALLOWED));
        }
    }

    private static void units(ObjectNode document, List<Map<String, Object>> errors) {
        if (!(document.get("units") instanceof ArrayNode units)) {
            return;
        }
        for (int i = 0; i < units.size(); i++) {
            if (units.get(i) instanceof ObjectNode unit) {
                String path = "payload.units[" + i + "]";
                visibilityIntent(unit, path, errors);
                challenges(unit, path, errors);
                sections(unit, path, errors);
            }
        }
    }

    private static void sections(ObjectNode unit, String unitPath, List<Map<String, Object>> errors) {
        if (!(unit.get("sections") instanceof ArrayNode sections)) {
            return;
        }
        for (int i = 0; i < sections.size(); i++) {
            if (sections.get(i) instanceof ObjectNode section) {
                String path = unitPath + ".sections[" + i + "]";
                visibilityIntent(section, path, errors);
                JsonNode pending = section.get("pending_files");
                if (present(pending) && !(pending.isContainerNode() && pending.isEmpty())) {
                    errors.add(AgentRequestGuardFilter.error(path + ".pending_files", NOT_ALLOWED));
                }
                materials(section, path, errors);
                quizzes(section, path, errors);
            }
        }
    }

    private static void materials(ObjectNode section, String sectionPath, List<Map<String, Object>> errors) {
        if (!(section.get("materials") instanceof ArrayNode materials)) {
            return;
        }
        for (int i = 0; i < materials.size(); i++) {
            JsonNode material = materials.get(i);
            String path = sectionPath + ".materials[" + i + "]";
            JsonNode type = material.get("type");
            if (type == null || !type.isTextual() || !MATERIAL_TYPES.contains(type.asText())) {
                errors.add(AgentRequestGuardFilter.error(path + ".type", "agent.content_type_not_allowed"));
            }
            if (!httpsUrl(material.get("url"))) {
                errors.add(AgentRequestGuardFilter.error(path + ".url", "agent.url_must_be_https"));
            }
        }
    }

    private static void quizzes(ObjectNode section, String sectionPath, List<Map<String, Object>> errors) {
        if (!(section.get("quizzes") instanceof ArrayNode quizzes)) {
            return;
        }
        for (int i = 0; i < quizzes.size(); i++) {
            if (quizzes.get(i) instanceof ObjectNode quiz) {
                hide(quiz, sectionPath + ".quizzes[" + i + "]", errors);
            }
        }
    }

    private static void challenges(ObjectNode unit, String unitPath, List<Map<String, Object>> errors) {
        JsonNode challenges = unit.get("challenges");
        if (!present(challenges)) {
            return;
        }
        if (!(challenges instanceof ArrayNode list)) {
            errors.add(AgentRequestGuardFilter.error(unitPath + ".challenges", NOT_ALLOWED));
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            String path = unitPath + ".challenges[" + i + "]";
            if (list.get(i) instanceof ObjectNode challenge) {
                challenge(challenge, path, errors);
            } else {
                errors.add(AgentRequestGuardFilter.error(path, BODY_INVALID));
            }
        }
    }

    /**
     * Allow-list of a challenge. Theoretical challenges are validated by the import itself (question
     * types, answers); practical ones must carry a template, of the one practical type the template
     * supports. Anything else is rejected here, with a code the agent can act on.
     *
     * @param challenge the challenge node
     * @param path its JSON path, for the violations
     * @param errors the violations found so far
     */
    private static void challenge(ObjectNode challenge, String path, List<Map<String, Object>> errors) {
        JsonNode type = challenge.get("type");
        String kind = type != null && type.isTextual() ? type.asText() : "";
        if (THEORETICAL.equals(kind)) {
            if (present(challenge.get("template"))) {
                errors.add(AgentRequestGuardFilter.error(path + ".template", TEMPLATE_NOT_ALLOWED));
            }
        } else if (PRACTICAL_CHALLENGE.equals(kind)) {
            practical(challenge, path, errors);
        } else {
            errors.add(AgentRequestGuardFilter.error(path + ".type", CHALLENGE_TYPE_NOT_ALLOWED));
        }
    }

    private static void practical(ObjectNode challenge, String path, List<Map<String, Object>> errors) {
        validatePracticalType(challenge, path, errors);
        JsonNode templateNode = challenge.get("template");
        if (!(templateNode instanceof ObjectNode template)) {
            errors.add(AgentRequestGuardFilter.error(path + ".template", TEMPLATE_REQUIRED));
            return;
        }
        validateTemplateFiles(template, path, errors);
    }

    private static void validatePracticalType(ObjectNode challenge, String path, List<Map<String, Object>> errors) {
        JsonNode practicalType = challenge.get("practical_type");
        if (present(practicalType)
                && !(practicalType.isTextual() && TEMPLATE_PRACTICAL_TYPE.equals(practicalType.asText()))) {
            errors.add(AgentRequestGuardFilter.error(path + ".practical_type", PRACTICAL_TYPE_NOT_ALLOWED));
        }
    }

    private static void validateTemplateFiles(ObjectNode template, String path, List<Map<String, Object>> errors) {
        for (String group : TEMPLATE_GROUPS) {
            if (template.get(group) instanceof ArrayNode files) {
                for (int i = 0; i < files.size(); i++) {
                    JsonNode file = files.get(i).get("path");
                    if (file != null && file.isTextual()) {
                        templatePath(group, file.asText(), path + ".template." + group + "[" + i + "].path", errors);
                    }
                }
            }
        }
    }

    /**
     * A template path is accepted only when it falls inside the allow-list of its category: starter files
     * under {@code src/main/java/}, visible tests under {@code src/test/java/} and hidden tests under
     * {@code tests/src/test/java/}. Every segment after that root is a plain name of letters, digits,
     * {@code _}, {@code .}, {@code $} and {@code -}, without a leading dot, and the last one is a
     * {@code .java} file. Anything else is rejected, never normalised: a leading slash, a backslash, a
     * drive letter, an empty, {@code .} or {@code ..} segment, a trailing slash, or a path outside the root.
     *
     * @param group template category the file belongs to
     * @param value the template file path, as sent
     * @param path its JSON path, for the violations
     * @param errors the violations found so far
     */
    private static void templatePath(String group, String value, String path, List<Map<String, Object>> errors) {
        if (!allowedTemplatePath(group, value)) {
            errors.add(AgentRequestGuardFilter.error(path, TEMPLATE_PATH_NOT_ALLOWED));
        }
    }

    private static boolean allowedTemplatePath(String group, String value) {
        String root = switch (group) {
            case "starter_files" -> "src/main/java/";
            case "visible_tests" -> "src/test/java/";
            case "hidden_tests" -> "tests/src/test/java/";
            default -> throw new IllegalArgumentException("Unknown template group: " + group);
        };
        if (!value.startsWith(root)) {
            return false;
        }
        String[] segments = value.substring(root.length()).split("/", -1);
        for (String segment : segments) {
            if (!TEMPLATE_SEGMENT.matcher(segment).matches()) {
                return false;
            }
        }
        String file = segments[segments.length - 1];
        return file.endsWith(".java") && file.length() > ".java".length();
    }

    /**
     * Every key of the document, at any depth, that names a credential. The raw body is the only place
     * where it can be seen: the worker and the stored document never receive it.
     *
     * @param node the node to walk
     * @param path its JSON path, for the violations
     * @param errors the violations found so far
     */
    private static void credentialKeys(JsonNode node, String path, List<Map<String, Object>> errors) {
        if (node.isObject()) {
            var fields = node.fields();
            while (fields.hasNext()) {
                var field = fields.next();
                String childPath = path + "." + field.getKey();
                if (credentialKey(field.getKey())) {
                    errors.add(AgentRequestGuardFilter.error(childPath, CREDENTIAL_FIELD));
                }
                credentialKeys(field.getValue(), childPath, errors);
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                credentialKeys(node.get(i), path + "[" + i + "]", errors);
            }
        }
    }

    /**
     * Whether a key names a credential. The key is split on {@code _}, {@code -} and camelCase boundaries,
     * so {@code access_token} and {@code githubToken} match while {@code max_tokens} does not. A key without
     * separators is also compared as a whole, so {@code api_key} matches {@code apikey}.
     *
     * @param key the JSON key, as sent
     * @return true when the key names a credential
     */
    private static boolean credentialKey(String key) {
        if (CREDENTIAL_KEYS.contains(key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""))) {
            return true;
        }
        for (String word : CAMEL_BOUNDARY.matcher(key).replaceAll("_").split("[_-]+")) {
            if (CREDENTIAL_WORDS.contains(word.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Visibility of a unit or a section is the agent's intent: any boolean is accepted and stored as
     * sent. Only a value that is not a boolean is rejected.
     *
     * @param node the unit or section
     * @param path its JSON path, for the violations
     * @param errors the violations found so far
     */
    private static void visibilityIntent(ObjectNode node, String path, List<Map<String, Object>> errors) {
        JsonNode visible = node.get(IS_VISIBLE);
        if (present(visible) && !visible.isBoolean()) {
            errors.add(AgentRequestGuardFilter.error(path + "." + IS_VISIBLE, VISIBILITY_NOT_BOOLEAN));
        }
    }

    /**
     * Quizzes are always created hidden for an agent: an omitted flag is written as hidden.
     *
     * @param node the quiz
     * @param path its JSON path, for the violations
     * @param errors the violations found so far
     */
    private static void hide(ObjectNode node, String path, List<Map<String, Object>> errors) {
        JsonNode visible = node.get(IS_VISIBLE);
        if (!present(visible)) {
            node.put(IS_VISIBLE, false);
        } else if (!(visible.isBoolean() && !visible.asBoolean())) {
            errors.add(AgentRequestGuardFilter.error(path + "." + IS_VISIBLE, MUST_BE_HIDDEN));
        }
    }

    private static boolean httpsUrl(JsonNode value) {
        if (value == null || !value.isTextual()) {
            return false;
        }
        try {
            URI uri = new URI(value.asText().trim());
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
        } catch (URISyntaxException malformed) {
            return false;
        }
    }

    private static boolean present(JsonNode value) {
        return value != null && !value.isNull() && !value.isMissingNode();
    }
}
