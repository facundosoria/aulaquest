package ar.edu.utn.frc.tup.p4.assessment.contract;

/** RFC 8785 string serialization and Unicode validation. */
final class JcsStringEscaper {

    /** Largest code point encoded using a four-digit JSON unicode escape. */
    private static final int LAST_CONTROL_CHARACTER = 0x1f;
    /** Number of hexadecimal digits in a JSON unicode escape. */
    private static final int UNICODE_ESCAPE_WIDTH = 4;

    private JcsStringEscaper() {
    }

    /** Appends a JSON string using the minimal escaping required by JCS.
     *
     * @param value unescaped string value
     * @param output canonical JSON output buffer
     */
    static void append(String value, StringBuilder output) {
        output.append('"');
        int index = 0;
        while (index < value.length()) {
            char character = value.charAt(index);
            if (appendEscape(character, output)) {
                index++;
                continue;
            }
            if (Character.isHighSurrogate(character)) {
                appendSurrogatePair(value, output, index);
                index++;
            } else if (Character.isLowSurrogate(character)) {
                throw new IllegalArgumentException("Unpaired low surrogate in JSON string");
            } else {
                output.append(character);
            }
            index++;
        }
        output.append('"');
    }

    private static boolean appendEscape(char character, StringBuilder output) {
        switch (character) {
            case '"' -> output.append("\\\"");
            case '\\' -> output.append("\\\\");
            case '\b' -> output.append("\\b");
            case '\t' -> output.append("\\t");
            case '\n' -> output.append("\\n");
            case '\f' -> output.append("\\f");
            case '\r' -> output.append("\\r");
            default -> {
                if (character <= LAST_CONTROL_CHARACTER) {
                    appendUnicodeEscape(character, output);
                } else {
                    return false;
                }
            }
        }
        return true;
    }

    private static void appendUnicodeEscape(char character, StringBuilder output) {
        String hex = Integer.toHexString(character);
        output.append("\\u").append("0".repeat(UNICODE_ESCAPE_WIDTH - hex.length())).append(hex);
    }

    private static void appendSurrogatePair(String value, StringBuilder output, int index) {
        if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))) {
            throw new IllegalArgumentException("Unpaired high surrogate in JSON string");
        }
        output.append(value.charAt(index)).append(value.charAt(index + 1));
    }
}
