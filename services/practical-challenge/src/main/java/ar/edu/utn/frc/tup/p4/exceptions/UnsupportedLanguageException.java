package ar.edu.utn.frc.tup.p4.exceptions;

import java.util.List;

/**
 * Thrown when a request names a programming language this deployment does not
 * serve: one that no toolchain registers, or one whose toolchain is switched
 * off. It is raised before any repository or row is created.
 */
public class UnsupportedLanguageException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * The language as the request named it.
     */
    private final String language;

    /**
     * The languages this deployment does serve, in catalog order.
     */
    private final List<String> enabledLanguages;

    /**
     * Creates the exception for a language that is registered but disabled, or
     * that nobody registers.
     * @param requested the language as named by the request
     * @param served the languages that are enabled
     */
    public UnsupportedLanguageException(String requested, List<String> served) {
        this(requested, served, "The language " + requested + " is not enabled in this deployment");
    }

    /**
     * Creates the exception with its own explanation, for a language that is
     * enabled but not allowed for what the request asks.
     * @param requested the language as named by the request
     * @param served the languages that are enabled
     * @param message the explanation of the rejection
     */
    public UnsupportedLanguageException(String requested, List<String> served, String message) {
        super(message);
        this.language = requested;
        this.enabledLanguages = List.copyOf(served);
    }

    /**
     * The language the request named.
     * @return the language
     */
    public String getLanguage() {
        return language;
    }

    /**
     * The languages this deployment serves.
     * @return the enabled language codes
     */
    public List<String> getEnabledLanguages() {
        return enabledLanguages;
    }
}
