package ar.edu.utn.frc.tup.p4.engine.feedback;

import ar.edu.utn.frc.tup.p4.parameters.OrganizationParameterReader;
import org.springframework.http.HttpHeaders;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Resolves and normalizes the student feedback language ({@code es}, {@code en} or {@code pt}).
 */
@SuppressWarnings("PMD.CommentSize")
public final class FeedbackLanguageResolver {

    /** Backoffice key of the platform default language. */
    public static final String PLATFORM_DEFAULT_LANGUAGE_KEY = "SYS-01";

    /** Fallback when neither the request nor Backoffice supplies a supported language. */
    public static final String FALLBACK_LANGUAGE = "es";

    /** Supported human feedback languages. */
    public static final Set<String> SUPPORTED_LANGUAGES = Set.of("es", "en", "pt");

    private FeedbackLanguageResolver() {
    }

    /**
     * Resolves the feedback language at submit/close time:
     * 1) current request {@code Accept-Language}, normalized to {@code es|en|pt};
     * 2) platform default {@code SYS-01} from Backoffice when available;
     * 3) {@code es}.
     * @param organizationId owning organization of the attempt, may be null
     * @param parameters optional parameter reader, may be null
     * @return {@code es}, {@code en} or {@code pt}
     */
    public static String resolveForSubmission(UUID organizationId, OrganizationParameterReader parameters) {
        return resolveForSubmission(organizationId, currentAcceptLanguage(), parameters);
    }

    /**
     * Resolves the feedback language from an explicit {@code Accept-Language} header and optional parameter reader.
     * @param organizationId owning organization of the attempt, may be null
     * @param acceptLanguageHeader raw {@code Accept-Language} header, may be null
     * @param parameters optional parameter reader, may be null
     * @return {@code es}, {@code en} or {@code pt}
     */
    public static String resolveForSubmission(UUID organizationId, String acceptLanguageHeader,
            OrganizationParameterReader parameters) {
        Optional<String> fromHeader = normalize(acceptLanguageHeader);
        if (fromHeader.isPresent()) {
            return fromHeader.get();
        }
        if (parameters != null) {
            Optional<String> fromPlatform = parameters.getOptionalString(organizationId, PLATFORM_DEFAULT_LANGUAGE_KEY)
                    .flatMap(FeedbackLanguageResolver::normalize);
            if (fromPlatform.isPresent()) {
                return fromPlatform.get();
            }
        }
        return FALLBACK_LANGUAGE;
    }

    /**
     * Resolves the feedback language while a lock may be held: the current request {@code Accept-Language}, else
     * the cached platform default, else {@code es}. It never calls Backoffice.
     * @param organizationId owning organization of the attempt, may be null
     * @param platformDefault cached platform default language, may be null
     * @return {@code es}, {@code en} or {@code pt}
     */
    public static String resolveWithoutBlocking(UUID organizationId, PlatformDefaultLanguageProvider platformDefault) {
        return normalize(currentAcceptLanguage())
                .orElseGet(() -> platformDefault == null ? FALLBACK_LANGUAGE : platformDefault.languageFor(organizationId));
    }

    /**
     * Effective human feedback language of a generation: scoring-guidance (v5) generations always carry a language
     * ({@code es} when the attempt recorded none), earlier templates carry none.
     * @param scoringGuidanceGeneration whether the generation uses the v5 scoring-guidance template
     * @param recordedLanguage language recorded for the attempt or request, may be null
     * @return the language the generation is rendered and described with, or null for pre-v5 generations
     */
    public static String effectiveForGeneration(boolean scoringGuidanceGeneration, String recordedLanguage) {
        if (!scoringGuidanceGeneration) {
            return null;
        }
        return recordedLanguage != null ? recordedLanguage : FALLBACK_LANGUAGE;
    }

    /**
     * Resolves a read-path {@code Accept-Language} header to {@code es|en|pt}, falling back to {@code es}.
     * @param acceptLanguageHeader raw {@code Accept-Language} header, may be null
     * @return {@code es}, {@code en} or {@code pt}
     */
    public static String resolveForRead(String acceptLanguageHeader) {
        return normalize(acceptLanguageHeader).orElse(FALLBACK_LANGUAGE);
    }

    /**
     * Normalizes an {@code Accept-Language} header or tag (such as {@code es-AR}, {@code pt-BR}) to a supported
     * primary language ({@code es}, {@code en}, {@code pt}).
     * @param header raw header or language tag, may be null
     * @return normalized supported language, or empty when absent or unsupported
     */
    public static Optional<String> normalize(String header) {
        if (header == null || header.isBlank()) {
            return Optional.empty();
        }
        try {
            for (Locale.LanguageRange range : Locale.LanguageRange.parse(header)) {
                if (range.getWeight() <= 0) {
                    continue;
                }
                String primary = range.getRange().split("-", 2)[0].toLowerCase(Locale.ROOT);
                if (SUPPORTED_LANGUAGES.contains(primary)) {
                    return Optional.of(primary);
                }
            }
        } catch (IllegalArgumentException invalidHeader) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    private static String currentAcceptLanguage() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest().getHeader(HttpHeaders.ACCEPT_LANGUAGE);
        }
        return null;
    }
}
