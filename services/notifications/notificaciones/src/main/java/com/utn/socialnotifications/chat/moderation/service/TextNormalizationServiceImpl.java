package com.utn.socialnotifications.chat.moderation.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Implementation of {@link TextNormalizationService} that applies
 * multi-step text normalization to neutralize evasion techniques such as
 * leet-speak, intrusive punctuation, and character repetition.
 */
@Service
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public final class TextNormalizationServiceImpl implements TextNormalizationService {

    /** Pattern matching diacritical marks. */
    private static final Pattern DIACRITICS_PATTERN = Pattern.compile("\\p{M}+");

    /** Pattern matching zero-width and invisible control characters. */
    private static final Pattern INVISIBLE_CHARS_PATTERN = Pattern.compile("[\\u200B-\\u200D\\uFEFF\\u00A0]");

    /** Pattern matching single alphanumeric characters separated by delimiter(s). */
    private static final Pattern SPACED_CHARS_PATTERN = Pattern.compile(
            "(?<![a-z0-9])([a-z0-9](?:[.\\-_*~#/\\s]+[a-z0-9]){2,})(?![a-z0-9])"
    );

    /** Pattern matching non-alphanumeric and non-space characters. */
    private static final Pattern NON_ALPHANUMERIC_OR_SPACE_PATTERN = Pattern.compile("[^a-z0-9\\s]+");

    /** Pattern matching consecutive repeated characters (3 or more). */
    private static final Pattern REPEATED_CHARS_PATTERN = Pattern.compile("(.)\\1{2,}");

    /** Pattern matching multiple consecutive whitespace characters. */
    private static final Pattern MULTI_WHITESPACE_PATTERN = Pattern.compile("\\s+");

    @Override
    public String normalize(final String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return "";
        }

        // 1. Lowercase conversion
        String text = rawText.toLowerCase(Locale.ROOT);

        // 2. Remove invisible/zero-width characters
        text = INVISIBLE_CHARS_PATTERN.matcher(text).replaceAll("");

        // 3. Remove diacritics / accents
        text = Normalizer.normalize(text, Normalizer.Form.NFD);
        text = DIACRITICS_PATTERN.matcher(text).replaceAll("");

        // 4. Collapse spaced characters in evasions (e.g. p.u.t.o -> puto)
        text = collapseSpacedCharacters(text);

        // 5. Leet-speak substitution
        text = applyLeetSpeakSubstitution(text);

        // 6. Strip non-alphanumerics while preserving word spaces
        text = NON_ALPHANUMERIC_OR_SPACE_PATTERN.matcher(text).replaceAll(" ");

        // 7. Deduplicate repeated consecutive characters (3+ -> 1)
        text = REPEATED_CHARS_PATTERN.matcher(text).replaceAll("$1");

        // 8. Collapse whitespace and trim
        return MULTI_WHITESPACE_PATTERN.matcher(text).replaceAll(" ").trim();
    }

    /**
     * Collapses sequences of single characters separated by delimiters.
     *
     * @param input text with potential spaced evasions.
     * @return text with spaced characters merged.
     */
    private String collapseSpacedCharacters(final String input) {
        final Matcher matcher = SPACED_CHARS_PATTERN.matcher(input);
        final StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            final String matched = matcher.group(1);
            final String collapsed = matched.replaceAll("[.\\-_*~#/\\s]+", "");
            matcher.appendReplacement(sb, Matcher.quoteReplacement(collapsed));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    /**
     * Replaces common leet-speak characters with alphabetic equivalents.
     *
     * @param input text with potential leet-speak characters.
     * @return text with leet-speak characters replaced.
     */
    private String applyLeetSpeakSubstitution(final String input) {
        final StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            final char c = input.charAt(i);
            switch (c) {
                case '4':
                    appendLeetDigit(sb, input, i, 'a');
                    break;
                case '@':
                case '^':
                    sb.append('a');
                    break;
                case '3':
                    appendLeetDigit(sb, input, i, 'e');
                    break;
                case '€':
                    sb.append('e');
                    break;
                case '1':
                    appendLeetDigit(sb, input, i, 'i');
                    break;
                case '|':
                    sb.append('i');
                    break;
                case '!':
                    if (isEmbeddedInWord(input, i)) {
                        sb.append('i');
                    } else {
                        sb.append(c);
                    }
                    break;
                case '0':
                    appendLeetDigit(sb, input, i, 'o');
                    break;
                case '5':
                    appendLeetDigit(sb, input, i, 's');
                    break;
                case '$':
                    sb.append('s');
                    break;
                case '7':
                    appendLeetDigit(sb, input, i, 't');
                    break;
                case '+':
                    sb.append('t');
                    break;
                default:
                    sb.append(c);
                    break;
            }
        }
        return sb.toString();
    }

    /**
     * Appends leet replacement if enclosing token contains letters.
     *
     * @param sb target string builder.
     * @param input source string.
     * @param index character position.
     * @param replacement replacement letter if part of a word.
     */
    private void appendLeetDigit(
            final StringBuilder sb,
            final String input,
            final int index,
            final char replacement
    ) {
        if (isPartOfWordWithLetters(input, index)) {
            sb.append(replacement);
        } else {
            sb.append(input.charAt(index));
        }
    }

    /**
     * Checks if a digit at index is part of a token containing letters.
     *
     * @param text input text.
     * @param index position of the digit to inspect.
     * @return true if enclosing token contains at least one letter.
     */
    private boolean isPartOfWordWithLetters(final String text, final int index) {
        int start = index;
        while (start > 0 && !Character.isWhitespace(text.charAt(start - 1))) {
            start--;
        }
        int end = index;
        while (end < text.length() - 1 && !Character.isWhitespace(text.charAt(end + 1))) {
            end++;
        }
        for (int i = start; i <= end; i++) {
            if (Character.isLetter(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks if a character at index is surrounded by alphanumerics.
     *
     * @param text input text.
     * @param index position of the character to check.
     * @return true if embedded inside a word, false otherwise.
     */
    private boolean isEmbeddedInWord(final String text, final int index) {
        return index > 0 && index < text.length() - 1
                && Character.isLetterOrDigit(text.charAt(index - 1))
                && Character.isLetterOrDigit(text.charAt(index + 1));
    }

    /**
     * Applies phonetic and visual letter unification (v -> u, k/qu/q -> c, z -> s).
     *
     * @param text input text to normalize phonetically.
     * @return phonetically normalized text.
     */
    @Override
    public String normalizePhonetic(final String text) {
        if (text == null || text.isBlank()) {
            return "";
        }

        final String base = normalize(text);

        // 1. Unify v -> u (visual/glyph substitution, e.g. pvto -> puto)
        String result = base.replace('v', 'u');

        // 2. Unify qu -> c, then k -> c, q -> c (phonetic c, e.g. kaka -> caca)
        result = result.replace("qu", "c")
                .replace('k', 'c')
                .replace('q', 'c');

        // 3. Unify z -> s (phonetic seseo, e.g. azezino -> asesino)
        result = result.replace('z', 's');

        // 4. Unify y -> i (e.g. nashi -> nasi, gay -> gai)
        result = result.replace('y', 'i');

        // 5. Unify w -> u
        result = result.replace('w', 'u');

        // 6. Unify x -> j (phonetic j, e.g. xudio -> judio)
        result = result.replace('x', 'j');

        return result;
    }
}
