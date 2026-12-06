package com.utn.socialnotifications.bienestar.message;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.bienestar.model.WellbeingMessageSent;
import com.utn.socialnotifications.bienestar.model.WellbeingMessageTemplate;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.repository.WellbeingMessageSentRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingMessageTemplateRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/**
 * Chooses the profile message variant that best matches the running state.
 *
 * <p>Order of preference: the key of the weakest component, then the general key of the state. A
 * variant is discarded when it declares an availability condition that does not hold or when a
 * marker of its text has no value. Among the survivors the rotation avoids the last shown variants
 * and falls back to the least recently shown one.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingMessageSelector {

    /** Marker shape used by the message copy. */
    private static final Pattern MARKER = Pattern.compile("\\{([a-zA-Z0-9_]+)\\}");

    /** Separator between state and component in a template key. */
    private static final String KEY_SEPARATOR = ".";

    /** General key suffix used when there is no weakest component. */
    private static final String GENERAL_SUFFIX = "GENERAL";

    /** Key that never resolves to a condition, so a corrupted list fails closed. */
    private static final String UNKNOWN_CONDITION = "unknown-condition";

    /** Template storage. */
    private final WellbeingMessageTemplateRepository templateRepository;

    /** Rotation memory. */
    private final WellbeingMessageSentRepository sentRepository;

    /** JSON parser for the requires list. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the selector.
     *
     * @param templates template storage.
     * @param sent rotation memory.
     * @param mapper JSON parser.
     */
    public WellbeingMessageSelector(final WellbeingMessageTemplateRepository templates,
                                    final WellbeingMessageSentRepository sent,
                                    final ObjectMapper mapper) {
        this.templateRepository = Objects.requireNonNull(templates, "templates must not be null");
        this.sentRepository = Objects.requireNonNull(sent, "sent must not be null");
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    /**
     * Chooses the message of a context.
     *
     * @param context message context.
     * @param params editable parameters.
     * @return chosen variant, or empty when no variant qualifies.
     */
    public Optional<SelectedMessage> select(final MessageContext context, final WellbeingParams params) {
        for (final String key : candidateKeys(context)) {
            final Optional<SelectedMessage> chosen = selectFromKey(context, params, key);
            if (chosen.isPresent()) {
                return chosen;
            }
        }
        return Optional.empty();
    }

    /**
     * Records a shown variant in the rotation memory.
     *
     * @param context message context.
     * @param message chosen variant.
     * @param shownAt moment it was chosen.
     */
    public void recordShown(final MessageContext context, final SelectedMessage message,
                            final Instant shownAt) {
        sentRepository.save(new WellbeingMessageSent(context.studentId(), context.courseId(),
                message.templateKey(), message.variant(), shownAt));
    }

    private List<String> candidateKeys(final MessageContext context) {
        final List<String> keys = new ArrayList<>();
        if (context.weakest() != null) {
            keys.add(context.state().name() + KEY_SEPARATOR + context.weakest().name());
        }
        keys.add(context.state().name() + KEY_SEPARATOR + GENERAL_SUFFIX);
        return keys;
    }

    private Optional<SelectedMessage> selectFromKey(final MessageContext context,
                                                    final WellbeingParams params, final String key) {
        final List<ResolvedCandidate> candidates = templateRepository
                .findByTemplateKeyAndActiveTrueOrderByVariantAsc(key).stream()
                .filter(template -> conditionsHold(template, context))
                .map(template -> resolve(template, context))
                .flatMap(Optional::stream)
                .toList();
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        final List<WellbeingMessageSent> shown = sentRepository
                .findByStudentIdAndCourseIdAndTemplateKeyOrderByShownAtDesc(context.studentId(),
                        context.courseId(), key, PageRequest.of(0, params.messageRules().variantsRemembered()));
        final Optional<ResolvedCandidate> fresh = candidates.stream()
                .filter(candidate -> shown.stream()
                        .noneMatch(sent -> sent.getVariant().equals(candidate.variant())))
                .findFirst();
        if (fresh.isPresent()) {
            return Optional.of(fresh.get().message());
        }
        return candidates.stream()
                .min((left, right) -> shownAt(shown, left).compareTo(shownAt(shown, right)))
                .map(ResolvedCandidate::message);
    }

    private static Instant shownAt(final List<WellbeingMessageSent> shown,
                                   final ResolvedCandidate candidate) {
        return shown.stream()
                .filter(sent -> sent.getVariant().equals(candidate.variant()))
                .map(WellbeingMessageSent::getShownAt)
                .findFirst()
                .orElse(Instant.EPOCH);
    }

    private boolean conditionsHold(final WellbeingMessageTemplate template, final MessageContext context) {
        for (final String key : parseRequires(template)) {
            final MessageCondition condition = MessageCondition.fromKey(key);
            if (condition == null || !context.holds(condition)) {
                return false;
            }
        }
        return true;
    }

    private List<String> parseRequires(final WellbeingMessageTemplate template) {
        try {
            final List<String> parsed = objectMapper.readValue(template.getRequires(),
                    new TypeReference<>() {
                    });
            return parsed == null ? List.of() : parsed;
        } catch (JsonProcessingException corrupted) {
            return List.of(UNKNOWN_CONDITION);
        }
    }

    private Optional<ResolvedCandidate> resolve(final WellbeingMessageTemplate template,
                                                final MessageContext context) {
        final Matcher matcher = MARKER.matcher(template.getBody());
        final StringBuilder resolved = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            final String marker = matcher.group(1);
            final String value = context.placeholders().get(marker);
            if (value == null) {
                return Optional.empty();
            }
            resolved.append(template.getBody(), last, matcher.start()).append(value);
            last = matcher.end();
        }
        resolved.append(template.getBody(), last, template.getBody().length());
        return Optional.of(new ResolvedCandidate(template.getVariant(),
                new SelectedMessage(template.getTemplateKey(), template.getVariant(), resolved.toString())));
    }

    /**
     * Candidate that survived the conditions and the markers.
     *
     * @param variant variant number.
     * @param message resolved message.
     */
    private record ResolvedCandidate(Integer variant, SelectedMessage message) {
    }
}
