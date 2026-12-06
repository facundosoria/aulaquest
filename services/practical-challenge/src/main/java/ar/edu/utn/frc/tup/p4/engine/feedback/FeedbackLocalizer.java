package ar.edu.utn.frc.tup.p4.engine.feedback;

import java.util.List;
import java.util.Locale;
import java.util.MissingResourceException;

/** Localizes response copies without changing persisted evidence or JVM locale. */
public final class FeedbackLocalizer {
    private FeedbackLocalizer() {
    }

    /**
     * Resolves a supported response language without changing JVM locale.
     * @param header the requested Accept-Language value
     * @return the authorized read result
     */
    public static Locale language(String header) {
        if (header != null && !header.isBlank()) {
            try {
                for (Locale.LanguageRange range : Locale.LanguageRange.parse(header)) {
                    String language = range.getRange().split("-")[0];
                    if (range.getWeight() > 0 && ("es".equals(language) || "en".equals(language))) {
                        return Locale.forLanguageTag(language);
                    }
                }
            } catch (IllegalArgumentException invalid) {
                return Locale.forLanguageTag("es");
            }
        }
        return Locale.forLanguageTag("es");
    }

    /**
     * Localizes response copies while preserving the stored findings.
     * @param items the stored safe findings, or null for legacy absence
     * @param header the requested Accept-Language value
     * @return the authorized read result
     */
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    public static List<FeedbackItem> localize(List<FeedbackItem> items, String header) {
        if (items == null) {
            return null;
        }
        FeedbackMessages messages = new FeedbackMessages(language(header));
        return items.stream().map(item -> localize(item, messages)).toList();
    }

    private static FeedbackItem localize(FeedbackItem item, FeedbackMessages messages) {
        if (item.messageKey() == null) {
            return item;
        }
        try {
            var localized = messages.getIfComplete(item.messageKey(), item.messageArgs() == null
                    ? new Object[0] : item.messageArgs().toArray());
            if (localized.isEmpty()) {
                return item;
            }
            String text = localized.get();
            if (item.source() == FeedbackSource.COMPILE && item.file() != null && item.line() != null) {
                text = messages.get("feedback.compile.located", item.file(), item.line(),
                        item.column() == null ? "" : messages.get("feedback.compile.column", item.column()), text);
            }
            return item.localized(withLocation(item, messages, text));
        } catch (MissingResourceException missing) {
            return item;
        }
    }

    private static String withLocation(FeedbackItem item, FeedbackMessages messages, String text) {
        if (item.source() != FeedbackSource.STATIC && item.source() != FeedbackSource.RUNTIME) {
            return text;
        }
        String location = item.method() == null ? "" : messages.get("static.where.method", item.method());
        if (item.line() != null) {
            location += (location.isEmpty() ? "" : ", ") + messages.get("static.where.line", item.line());
        }
        return (item.file() == null ? "" : item.file() + ": ")
                + (location.isEmpty() ? "" : location + ": ") + text;
    }
}
