package com.utn.socialnotifications.common.text;

import org.owasp.html.Encoding;
import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.PolicyFactory;
import org.springframework.stereotype.Component;

/**
 * Strips markup from free-text input before it is persisted or shown to other users.
 *
 * <p>The policy has an empty tag allow-list, so every tag is removed. The OWASP sanitizer
 * HTML-entity-encodes its output (e.g. {@code &} becomes {@code &amp;}), which would otherwise
 * surface as literal entities once re-escaped by the frontend. {@link #stripToPlainText(String)}
 * therefore decodes each sanitize pass and re-sanitizes until the result stops changing, so that
 * markup revealed by decoding (including nested/double-encoded markup) is also stripped, and the
 * final result is plain, decoded text with no parseable tag left in it.</p>
 */
@Component
public final class HtmlSanitizer {

    /** Upper bound on sanitize/decode passes, guarding against pathological encoded input. */
    private static final int MAX_PASSES = 5;

    /** Empty allow-list policy: strips every tag, keeps decoded text content. */
    private final PolicyFactory policy = new HtmlPolicyBuilder().toFactory();

    /**
     * Strips markup from the input, keeping only the decoded plain text.
     *
     * <p>Sanitizing can reveal further markup once its HTML-entity-encoded output is decoded
     * (for example {@code &lt;img&gt;} decodes to {@code <img>}), so this repeats
     * sanitize-then-decode until the text stabilizes or {@link #MAX_PASSES} is reached, then
     * applies one final sanitize pass to guarantee no parseable tag survives.</p>
     *
     * @param input raw text, possibly containing HTML or script markup; may be {@code null}.
     * @return sanitized, decoded plain text, or {@code null} when {@code input} is {@code null}.
     */
    public String stripToPlainText(final String input) {
        if (input == null) {
            return null;
        }
        String current = input;
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            String next = Encoding.decodeHtml(policy.sanitize(current), false);
            if (next.equals(current)) {
                return next;
            }
            current = next;
        }
        // Pathological input that kept changing after MAX_PASSES: the sanitizer's own output
        // never contains a literal '<' (it always encodes or strips markup characters), so
        // falling back to it whenever decoding would reveal a tag guarantees the returned text
        // stays free of any parseable tag, even if full decoding is left incomplete.
        String safeEncoded = policy.sanitize(current);
        String decoded = Encoding.decodeHtml(safeEncoded, false);
        return decoded.indexOf('<') < 0 ? decoded : safeEncoded;
    }
}
