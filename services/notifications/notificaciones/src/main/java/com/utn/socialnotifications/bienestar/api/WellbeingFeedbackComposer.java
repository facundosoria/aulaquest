package com.utn.socialnotifications.bienestar.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.bienestar.message.MessageCondition;
import com.utn.socialnotifications.bienestar.model.WellbeingComponentView;
import com.utn.socialnotifications.bienestar.model.WellbeingMessageTemplate;
import com.utn.socialnotifications.bienestar.repository.WellbeingMessageTemplateRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Builds the praise and suggestion lists from the stored component notes.
 *
 * <p>Each available note is compared with the configured cut. Lives and constancy stay one row:
 * the combined note decides the list, and a low combined note uses the lower sub-note to choose
 * the copy. A tie keeps the lives copy.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingFeedbackComposer {

    /** Component order of both lists. */
    private static final List<String> COMPONENT_ORDER = List.of("AVANCE", "XP", "VIDAS_CONSTANCIA", "IA");

    /** Prefix of a praise template key. */
    private static final String PRAISE_PREFIX = "BIEN.";

    /** Prefix of a suggestion template key. */
    private static final String IMPROVE_PREFIX = "MAL.";

    /** Suggestion used when the lives sub-note is the weaker half. */
    private static final String LIVES_KEY = "MAL.VIDAS";

    /** Suggestion used when the constancy sub-note is the weaker half. */
    private static final String CONSTANCY_KEY = "MAL.CONSTANCIA";

    /** Detail key of the lives sub-note. */
    private static final String LIVES_NOTE = "nota_vidas";

    /** Detail key of the constancy sub-note. */
    private static final String CONSTANCY_NOTE = "nota_constancia";

    /** Requirement that never holds, so a corrupted list fails closed. */
    private static final String UNKNOWN_CONDITION = "unknown-condition";

    /** Message catalog. */
    private final WellbeingMessageTemplateRepository templateRepository;

    /** JSON parser for the requires list. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the composer.
     *
     * @param templates message catalog.
     * @param mapper JSON parser.
     */
    public WellbeingFeedbackComposer(final WellbeingMessageTemplateRepository templates,
                                     final ObjectMapper mapper) {
        this.templateRepository = Objects.requireNonNull(templates, "templates must not be null");
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    /**
     * Classifies the stored components.
     *
     * @param components stored components, excluded ones included.
     * @param optionalsAvailable true when the student has optional challenges available.
     * @param goodMin raw note at or above which a metric is praised.
     * @return both lists, possibly empty.
     */
    public WellbeingFeedback compose(final List<WellbeingComponentView> components,
                                     final boolean optionalsAvailable, final int goodMin) {
        final Map<String, WellbeingComponentView> byKey = index(components);
        final List<WellbeingFeedbackItem> praise = new ArrayList<>();
        final List<WellbeingFeedbackItem> improve = new ArrayList<>();
        for (final String key : COMPONENT_ORDER) {
            final WellbeingComponentView component = byKey.get(key);
            if (component == null || component.excluido() || component.nota() == null) {
                continue;
            }
            final boolean good = component.nota() >= goodMin;
            final WellbeingMessageTemplate template = pick(templateKey(component, good), optionalsAvailable);
            if (template == null) {
                continue;
            }
            final WellbeingFeedbackItem item = item(key, template);
            if (good) {
                praise.add(item);
            } else {
                improve.add(item);
            }
        }
        return new WellbeingFeedback(List.copyOf(praise), List.copyOf(improve));
    }

    private static Map<String, WellbeingComponentView> index(final List<WellbeingComponentView> components) {
        final Map<String, WellbeingComponentView> byKey = new LinkedHashMap<>();
        for (final WellbeingComponentView component : components) {
            byKey.putIfAbsent(component.clave(), component);
        }
        return byKey;
    }

    private static String templateKey(final WellbeingComponentView component, final boolean good) {
        if (!good && "VIDAS_CONSTANCIA".equals(component.clave())) {
            return weakerHalf(component);
        }
        return (good ? PRAISE_PREFIX : IMPROVE_PREFIX) + component.clave();
    }

    /**
     * Chooses the lives copy unless constancy is strictly lower.
     *
     * @param component lives and constancy component.
     * @return suggestion template key.
     */
    private static String weakerHalf(final WellbeingComponentView component) {
        final Double lives = number(component.detalle(), LIVES_NOTE);
        final Double constancy = number(component.detalle(), CONSTANCY_NOTE);
        if (lives == null && constancy != null) {
            return CONSTANCY_KEY;
        }
        if (constancy != null && constancy < lives) {
            return CONSTANCY_KEY;
        }
        return LIVES_KEY;
    }

    private static Double number(final Map<String, Object> detail, final String key) {
        if (detail == null) {
            return null;
        }
        final Object value = detail.get(key);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        return null;
    }

    private WellbeingMessageTemplate pick(final String key, final boolean optionalsAvailable) {
        WellbeingMessageTemplate chosen = null;
        int specificity = -1;
        for (final WellbeingMessageTemplate template : templateRepository
                .findByTemplateKeyAndActiveTrueOrderByVariantAsc(key)) {
            final List<String> requires = parseRequires(template);
            if (!conditionsHold(requires, optionalsAvailable)) {
                continue;
            }
            if (chosen == null || requires.size() > specificity
                    || (requires.size() == specificity && template.getVariant() < chosen.getVariant())) {
                chosen = template;
                specificity = requires.size();
            }
        }
        return chosen;
    }

    private boolean conditionsHold(final List<String> requires, final boolean optionalsAvailable) {
        for (final String key : requires) {
            if (!holds(key, optionalsAvailable)) {
                return false;
            }
        }
        return true;
    }

    private static boolean holds(final String key, final boolean optionalsAvailable) {
        final MessageCondition condition = MessageCondition.fromKey(key);
        return condition == MessageCondition.HAY_OPCIONALES && optionalsAvailable;
    }

    private List<String> parseRequires(final WellbeingMessageTemplate template) {
        try {
            final List<String> parsed = objectMapper.readValue(template.getRequires(), new TypeReference<>() {
            });
            return parsed == null ? List.of() : parsed;
        } catch (JsonProcessingException corrupted) {
            return List.of(UNKNOWN_CONDITION);
        }
    }

    private static WellbeingFeedbackItem item(final String key, final WellbeingMessageTemplate template) {
        return new WellbeingFeedbackItem(key.toLowerCase(Locale.ROOT), template.getTitle(),
                template.getBody(), actionOf(template), null);
    }

    private static WellbeingActionView actionOf(final WellbeingMessageTemplate template) {
        if (template.getActionType() == null) {
            return null;
        }
        return new WellbeingActionView(template.getActionType(), template.getActionLabel());
    }
}
