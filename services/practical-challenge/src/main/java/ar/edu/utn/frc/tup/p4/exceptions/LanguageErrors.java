package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;

import tools.jackson.databind.exc.InvalidFormatException;

import java.util.Map;
import java.util.Optional;

/**
 * Answers shared by every advice for a programming language the service does
 * not serve, so a language that is switched off and one that does not exist
 * come out with the same stable code.
 */
public final class LanguageErrors {

    private LanguageErrors() {
    }

    /**
     * Answers a language that is registered but off, or that nobody registers.
     * @param exception the rejection, with the languages that are enabled
     * @return the 422 problem with the stable code
     */
    public static ResponseEntity<ErrorApi> unsupported(UnsupportedLanguageException exception) {
        return ProblemResponses.coded(HttpStatus.UNPROCESSABLE_ENTITY,
                PracticalErrorCode.PRACTICAL_LANGUAGE_UNSUPPORTED,
                PracticalErrorCode.PRACTICAL_LANGUAGE_UNSUPPORTED.legacySlug(), exception.getMessage(),
                Map.of("language", exception.getLanguage(), "enabledLanguages", exception.getEnabledLanguages()));
    }

    /**
     * Recognises a body whose {@code language} is a value no language carries,
     * which the JSON reader rejects before the service sees it.
     * @param exception the unreadable body
     * @return the 422 problem when the cause is an unknown language, empty otherwise
     */
    public static Optional<ResponseEntity<ErrorApi>> fromUnreadable(HttpMessageNotReadableException exception) {
        for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof InvalidFormatException invalid
                    && ProgrammingLanguage.class.equals(invalid.getTargetType())) {
                String named = String.valueOf(invalid.getValue());
                return Optional.of(ProblemResponses.coded(HttpStatus.UNPROCESSABLE_ENTITY,
                        PracticalErrorCode.PRACTICAL_LANGUAGE_UNSUPPORTED,
                        PracticalErrorCode.PRACTICAL_LANGUAGE_UNSUPPORTED.legacySlug(),
                        "The language " + named + " does not exist", Map.of("language", named)));
            }
        }
        return Optional.empty();
    }
}
