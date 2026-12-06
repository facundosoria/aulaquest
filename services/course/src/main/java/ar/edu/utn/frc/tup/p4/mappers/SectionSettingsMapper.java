package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionContentSettingsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Maps private JSONB documents to the versioned settings contract. */
@SuppressWarnings("PMD.GodClass")
public final class SectionSettingsMapper {

    /** Maximum editorial content length, also declared in OpenAPI. */
    private static final int MAX_CONTENT_LENGTH = 100000;

    /** Jackson conversion never serializes omitted request members as null. */
    private static final ObjectMapper JSON = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    /** Typed internal document representation; never exposed by the API. */
    private static final TypeReference<Map<String, Object>> DOCUMENT = new TypeReference<>() { };

    /** Document key for section presentation options. */
    private static final String PRESENTATION = "presentation";
    /** Presentation key controlling whether a section starts collapsed. */
    private static final String COLLAPSED_BY_DEFAULT = "collapsedByDefault";

    /**
     * Defaults are immutable and merges create independent maps.
     * Non-collapsible sections start open.
     */
    private static final Map<String, Object> DEFAULTS = Map.of(
            "schemaVersion", 1,
            "content", Map.of("format", "HTML", "html", ""),
            PRESENTATION, Map.of("displayStyle", "CARD", "accentColor", "#00E5FF", "icon", "book",
                    COLLAPSED_BY_DEFAULT, true, "collapsible", true,
                    "showDescription", true, "showActivityCount", true),
            "navigation", Map.of("displayInCourseIndex", true, "openMode", "INLINE", "permalinkEnabled", true),
            "studentExperience", Map.of("showProgress", true, "showCompletion", true));

    private SectionSettingsMapper() {
        // Pure mapping functions shared by section creation, reads and settings writes.
    }

    /**
     * Returns effective settings without modifying the managed entity.
     * @param section section being represented
     * @return typed settings and the concurrency revision
     */
    public static SectionSettingsResponseDto toResponse(CourseSection section) {
        Map<String, Object> merged = merge(DEFAULTS, section.getSettings());
        openWhenNotCollapsible(merged, section.getSettings());
        Map<String, Object> effective = normalize(merged);
        return JSON.convertValue(WireKeys.toWire(effective), SectionSettingsResponseDto.class)
                .revision(section.getRevision());
    }

    /**
     * Builds a validated replacement or recursive partial update.
     * @param current current persisted settings
     * @param request supplied editorial configuration
     * @param partial whether omitted values must be retained
     * @return new JSON document, preserving the legacy visibility flag only
     */
    public static Map<String, Object> toStorage(Map<String, Object> current,
                                               SectionSettingsRequestDto request, boolean partial) {
        if (request == null) {
            throw invalid("settings body is required");
        }
        // Reject unsupported stored schemas rather than downgrading them.
        Map<String, Object> existing = merge(DEFAULTS, current);
        validateSchema(existing);
        Map<String, Object> supplied = WireKeys.toDocument(JSON.convertValue(request, DOCUMENT));
        Map<String, Object> merged = merge(partial ? existing : DEFAULTS, supplied);
        if (partial) {
            openWhenNotCollapsible(merged, current, supplied);
        } else {
            openWhenNotCollapsible(merged, supplied);
        }
        Map<String, Object> result = normalize(merged);
        if (current != null && current.containsKey(CourseSection.VISIBLE_SETTING_KEY)) {
            result.put(CourseSection.VISIBLE_SETTING_KEY, current.get(CourseSection.VISIBLE_SETTING_KEY));
        }
        return result;
    }

    private static Map<String, Object> normalize(Map<String, Object> document) {
        validateSchema(document);
        SectionSettingsResponseDto settings;
        try {
            settings = JSON.convertValue(WireKeys.toWire(document), SectionSettingsResponseDto.class);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid section settings: invalid field type or enum value", exception);
        }
        var presentation = settings.getPresentation();
        if (!presentation.getAccentColor().matches("^#[0-9a-fA-F]{6}$")) {
            throw invalid("presentation.accentColor must be a six-digit hexadecimal color");
        }
        if (!presentation.getIcon().matches("^[a-z][a-z0-9-]{0,63}$")) {
            throw invalid("presentation.icon must be an icon name of at most 64 characters");
        }
        if (Boolean.TRUE.equals(presentation.getCollapsedByDefault())
                && !Boolean.TRUE.equals(presentation.getCollapsible())) {
            throw invalid("presentation.collapsedByDefault requires collapsible=true");
        }
        var content = settings.getContent();
        if (content.getHtml().length() > MAX_CONTENT_LENGTH) {
            throw invalid("content.html must be at most " + MAX_CONTENT_LENGTH + " characters");
        }
        if (content.getFormat() == SectionContentSettingsDto.FormatEnum.HTML) {
            if (content.getHtml().toLowerCase(Locale.ROOT).contains("data:")) {
                throw invalid("content.html cannot contain embedded data or Base64 resources");
            }
            Safelist safelist = Safelist.relaxed()
                    .removeTags("img")
                    .addAttributes(":all", "style")
                    .addEnforcedAttribute("a", "rel", "nofollow noopener noreferrer");
            String cleaned = Jsoup.clean(content.getHtml(), "", safelist,
                    new Document.OutputSettings().prettyPrint(false));
            String sanitized = InlineStyleSanitizer.sanitize(cleaned);
            if (sanitized.length() > MAX_CONTENT_LENGTH) {
                throw invalid("content.html exceeds the limit after HTML sanitization");
            }
            content.setHtml(sanitized);
        }
        return WireKeys.toDocument(JSON.convertValue(settings, DOCUMENT));
    }

    /**
     * Keeps non-collapsible sections open unless the caller explicitly sets the value.
     * Explicit contradictions are rejected during validation.
     * @param document merged settings, changed in place
     * @param sources documents with explicit values, excluding defaults
     */
    @SafeVarargs
    private static void openWhenNotCollapsible(Map<String, Object> document, Map<String, Object>... sources) {
        if (!(document.get(PRESENTATION) instanceof Map<?, ?> nested)
                || !Boolean.FALSE.equals(nested.get("collapsible"))) {
            return;
        }
        for (Map<String, Object> source : sources) {
            if (source != null && source.get(PRESENTATION) instanceof Map<?, ?> set
                    && set.containsKey(COLLAPSED_BY_DEFAULT)) {
                return;
            }
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> presentation = (Map<String, Object>) nested;
        presentation.put(COLLAPSED_BY_DEFAULT, false);
    }

    private static void validateSchema(Map<String, Object> document) {
        if (!Integer.valueOf(1).equals(document.get("schemaVersion"))) {
            throw invalid("schemaVersion must be 1");
        }
    }

    private static Map<String, Object> merge(Map<String, Object> base, Map<String, Object> changes) {
        Map<String, Object> merged = new LinkedHashMap<>();
        // Only editorial keys participate; visibility is handled separately.
        for (Map.Entry<String, Object> field : base.entrySet()) {
            Object value = changes == null ? null : changes.get(field.getKey());
            Object fallback = field.getValue();
            merged.put(field.getKey(), mergeValue(field.getKey(), fallback, value));
        }
        return merged;
    }

    private static Object mergeValue(String field, Object fallback, Object value) {
        if (!(fallback instanceof Map<?, ?> nested)) {
            return value == null ? fallback : value;
        }
        if (value != null && !(value instanceof Map<?, ?>)) {
            throw invalid(field + " must be an object");
        }
        Map<String, Object> changes = value == null ? Map.of() : JSON.convertValue(value, DOCUMENT);
        return merge(JSON.convertValue(nested, DOCUMENT), changes);
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid section settings: " + reason);
    }
}
