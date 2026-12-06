package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Verifies that decoded SVG logo bytes represent a root {@code <svg>} element
 * without script tags, event-handler attributes, or active external schemes.
 */
final class SvgLogoSanitizer {

    /** Detects a root SVG element in an SVG payload. */
    private static final Pattern SVG_ROOT_TAG =
            Pattern.compile("(?is).*<\\s*svg\\b.*");

    /**
     * Rejects active script tags, tag-scoped event-handler attributes,
     * {@code javascript:} URIs, and {@code <foreignObject>} elements.
     */
    private static final Pattern UNSAFE_SVG_PATTERN = Pattern.compile(
            "(?is)(<\\s*script\\b|<\\s*foreignObject\\b|javascript:"
                    + "|<\\s*[a-z_][^<>]*(?:\\s|/)on[a-z]+\\s*=)");

    /** First byte of a UTF-16BE BOM or second byte of a UTF-16LE BOM. */
    private static final byte BOM_FE = (byte) 0xFE;

    /** Second byte of a UTF-16BE BOM or first byte of a UTF-16LE BOM. */
    private static final byte BOM_FF = (byte) 0xFF;

    /** First byte of a UTF-8 BOM. */
    private static final byte UTF8_BOM_0 = (byte) 0xEF;

    /** Second byte of a UTF-8 BOM. */
    private static final byte UTF8_BOM_1 = (byte) 0xBB;

    /** Third byte of a UTF-8 BOM. */
    private static final byte UTF8_BOM_2 = (byte) 0xBF;

    /** Byte length of a UTF-8 BOM. */
    private static final int UTF8_BOM_LENGTH = 3;

    /** Minimum sample bytes inspected to detect BOM-less UTF-16 NUL bytes. */
    private static final int UTF16_SAMPLE_BYTES = 16;

    private SvgLogoSanitizer() {
        // Static helpers only.
    }

    /**
     * Checks that an SVG byte array has a root {@code <svg>} tag and contains no
     * dangerous script or event-handler constructs across UTF-8 and UTF-16 encodings.
     *
     * @param bytes raw SVG bytes
     * @return true when the SVG is safe for sandboxed transcoding
     */
    static boolean isSafeSvg(final byte[] bytes) {
        final String svg = decodeSvgText(bytes);
        return SVG_ROOT_TAG.matcher(svg).matches()
                && !UNSAFE_SVG_PATTERN.matcher(svg).find();
    }

    private static String decodeSvgText(final byte[] bytes) {
        if (hasBom(bytes, BOM_FE, BOM_FF)) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }
        if (hasBom(bytes, BOM_FF, BOM_FE)) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        if (hasUtf8Bom(bytes)) {
            return new String(bytes, UTF8_BOM_LENGTH,
                    bytes.length - UTF8_BOM_LENGTH, StandardCharsets.UTF_8);
        }
        final Charset guessedUtf16 = detectBomLessUtf16(bytes);
        return new String(bytes,
                guessedUtf16 != null ? guessedUtf16 : StandardCharsets.UTF_8);
    }

    private static boolean hasBom(
            final byte[] bytes, final byte first, final byte second) {
        return bytes.length >= 2 && bytes[0] == first && bytes[1] == second;
    }

    private static boolean hasUtf8Bom(final byte[] bytes) {
        return bytes.length >= UTF8_BOM_LENGTH
                && bytes[0] == UTF8_BOM_0
                && bytes[1] == UTF8_BOM_1
                && bytes[2] == UTF8_BOM_2;
    }

    private static Charset detectBomLessUtf16(final byte[] bytes) {
        final int limit = Math.min(bytes.length, UTF16_SAMPLE_BYTES);
        for (int i = 0; i + 1 < limit; i += 2) {
            if (bytes[i] == 0 && bytes[i + 1] != 0) {
                return StandardCharsets.UTF_16BE;
            }
            if (bytes[i + 1] == 0 && bytes[i] != 0) {
                return StandardCharsets.UTF_16LE;
            }
        }
        return null;
    }
}
