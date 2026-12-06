package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Strict parser of the command section of a {@code git-receive-pack} body. It
 * reads only the bounded command prefix that was staged by the proxy, never the
 * pack, and rejects malformed, truncated or unsupported input instead of
 * tolerating it like the student proxy's observational parser.
 *
 * <p>The first line may carry NUL-separated capabilities; every later line is a
 * plain {@code old new ref} command. The section must end with a flush pkt-line.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.GodClass", "PMD.CognitiveComplexity", "PMD.PreserveStackTrace"})
public final class TeacherGitCommandParser {

    /** Length of the four hexadecimal pkt-line length digits. */
    private static final int LENGTH_DIGITS = 4;

    /** Radix of a pkt-line length. */
    private static final int LENGTH_RADIX = 16;

    /** Maximum pkt-line length representable with four digits. */
    private static final int MAX_PKT_LINE = 0xffff;

    /** Length of a flush pkt-line. */
    private static final int FLUSH_LENGTH = 0;

    /** Length values reserved by the protocol and never valid in a push command. */
    private static final int RESPONSE_END_LENGTH = 1;

    /** Delimiter pkt-line used by protocol v2, never valid in a push command. */
    private static final int DELIMITER_LENGTH = 2;

    /** Length of an empty pkt-line, invalid. */
    private static final int EMPTY_LENGTH = 3;

    /** Minimum pkt-line payload length after its four length digits. */
    private static final int MINIMUM_PAYLOAD = 1;

    /** Number of tokens of a ref command. */
    private static final int COMMAND_TOKENS = 3;

    /** Separator of a ref command's tokens. */
    private static final String TOKEN_SEPARATOR = " ";

    /** NUL marker that separates the first command from its capabilities. */
    private static final String CAPABILITY_MARKER = "\u0000";

    /** Signature that begins an uploaded Git pack. */
    private static final byte[] PACK_SIGNATURE = {'P', 'A', 'C', 'K'};

    /** Number of bytes of the pack signature. */
    private static final int PACK_SIGNATURE_LENGTH = 4;

    /** Line terminator of a command. */
    private static final char LINE_TERMINATOR = '\n';

    /** Carriage return that is trimmed from a line. */
    private static final char CARRIAGE_RETURN = '\r';

    /**
     * Parses one staged command section.
     * @param commandPrefix first bytes of the staged push body
     * @param maxRefs maximum number of ref commands
     * @return the strict parse result
     * @throws TeacherGitProtocolException when the command section is invalid, incomplete or unsupported
     */
    public TeacherGitCommandSection parse(byte[] commandPrefix, int maxRefs) {
        if (commandPrefix == null || commandPrefix.length < LENGTH_DIGITS) {
            throw new TeacherGitProtocolException("The push command section is incomplete");
        }
        int offset = 0;
        List<TeacherGitRefCommand> commands = new ArrayList<>();
        Set<String> capabilities = new LinkedHashSet<>();
        boolean first = true;
        boolean flushed = false;
        while (offset + LENGTH_DIGITS <= commandPrefix.length) {
            int length = readLength(commandPrefix, offset);
            if (length == FLUSH_LENGTH) {
                flushed = true;
                offset += LENGTH_DIGITS;
                break;
            }
            if (length == RESPONSE_END_LENGTH || length == DELIMITER_LENGTH || length == EMPTY_LENGTH
                    || length < LENGTH_DIGITS + MINIMUM_PAYLOAD || length > MAX_PKT_LINE
                    || offset + length > commandPrefix.length) {
                throw new TeacherGitProtocolException("The push command section is malformed or incomplete");
            }
            String line = decodeLine(commandPrefix, offset + LENGTH_DIGITS, length - LENGTH_DIGITS);
            if (first) {
                first = false;
                commands.add(firstCommand(line, capabilities));
            } else {
                if (line.indexOf(CAPABILITY_MARKER.charAt(0)) >= 0) {
                    throw new TeacherGitProtocolException("Only the first push command may carry capabilities");
                }
                commands.add(commandOf(line));
            }
            if (commands.size() > maxRefs) {
                throw new TeacherGitProtocolException("The push declares too many ref updates");
            }
            offset += length;
        }
        if (!flushed) {
            throw new TeacherGitProtocolException("The push command section is incomplete");
        }
        if (commands.isEmpty()) {
            throw new TeacherGitProtocolException("The push declares no ref updates");
        }
        TeacherGitRefPolicy.unique(commands);
        TeacherGitRefPolicy.validateCapabilities(capabilities);
        return new TeacherGitCommandSection(commands, capabilities, offset,
                hasPackSignature(commandPrefix, offset));
    }

    private static TeacherGitRefCommand firstCommand(String line, Set<String> capabilities) {
        String command = line;
        int marker = line.indexOf(CAPABILITY_MARKER.charAt(0));
        if (marker >= 0) {
            command = line.substring(0, marker);
            readCapabilities(line.substring(marker + 1), capabilities);
        }
        return commandOf(command);
    }

    private static void readCapabilities(String value, Set<String> capabilities) {
        String stripped = value.strip();
        if (stripped.isEmpty()) {
            return;
        }
        for (String capability : stripped.split(TOKEN_SEPARATOR, -1)) {
            if (capability.isEmpty() || !capabilities.add(capability)) {
                throw new TeacherGitProtocolException("The push capabilities are malformed");
            }
        }
    }

    private static TeacherGitRefCommand commandOf(String line) {
        String trimmed = line;
        if (!trimmed.isEmpty() && trimmed.charAt(trimmed.length() - 1) == CARRIAGE_RETURN) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        String[] tokens = trimmed.split(TOKEN_SEPARATOR, -1);
        if (tokens.length != COMMAND_TOKENS) {
            throw new TeacherGitProtocolException("The push command line is malformed");
        }
        return TeacherGitRefPolicy.command(tokens[0], tokens[1], tokens[2]);
    }

    private static String decodeLine(byte[] bytes, int offset, int length) {
        String line;
        try {
            line = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes, offset, length))
                    .toString();
        } catch (CharacterCodingException invalidUtf8) {
            throw new TeacherGitProtocolException("The push command line is not valid UTF-8");
        }
        return stripLineEnding(line);
    }

    private static String stripLineEnding(String line) {
        String value = line;
        if (!value.isEmpty() && value.charAt(value.length() - 1) == LINE_TERMINATOR) {
            value = value.substring(0, value.length() - 1);
        }
        if (!value.isEmpty() && value.charAt(value.length() - 1) == CARRIAGE_RETURN) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static int readLength(byte[] bytes, int offset) {
        int length = 0;
        for (int index = 0; index < LENGTH_DIGITS; index++) {
            int digit = Character.digit(bytes[offset + index], LENGTH_RADIX);
            if (digit < 0) {
                throw new TeacherGitProtocolException("The push pkt-line length is malformed");
            }
            length = (length << LENGTH_DIGITS) | digit;
        }
        return length;
    }

    private static boolean hasPackSignature(byte[] bytes, int offset) {
        if (offset + PACK_SIGNATURE_LENGTH > bytes.length) {
            return false;
        }
        for (int index = 0; index < PACK_SIGNATURE_LENGTH; index++) {
            if (bytes[offset + index] != PACK_SIGNATURE[index]) {
                return false;
            }
        }
        return true;
    }
}
