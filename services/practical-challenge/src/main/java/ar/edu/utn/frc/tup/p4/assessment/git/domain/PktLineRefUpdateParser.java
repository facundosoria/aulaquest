package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Reads the ref-update commands of a {@code git-receive-pack} request for
 * information only (GIT-008, GIT-022). It consumes the bounded prefix of the pack
 * upload, not the whole stream, so the proxy never buffers a pack and never keeps
 * a repository on disk. The command section ends with a flush pkt-line; anything
 * after it is a packfile and is ignored.
 *
 * <p>A malformed command ends the read without an error, because the proxy must
 * never reject a push over an observation it does not need.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class PktLineRefUpdateParser {

    /** Length of the four ASCII hexadecimal digits that prefix a pkt-line. */
    private static final int LENGTH_DIGITS = 4;

    /** Length of the flush pkt-line, which has no payload. */
    private static final int FLUSH_LENGTH = 0;

    /** Radix of the pkt-line length. */
    private static final int LENGTH_RADIX = 16;

    /** Number of tokens of a ref-update command. */
    private static final int COMMAND_TOKENS = 3;

    /** Separator of the tokens of a ref-update command. */
    private static final String TOKEN_SEPARATOR = " ";

    /** Marker that separates the first command from its capabilities. */
    private static final String CAPABILITY_MARKER = "\u0000";

    /** Signature that begins an uploaded Git pack. */
    private static final byte[] PACK_SIGNATURE = {'P', 'A', 'C', 'K'};

    /** The all-zeroes sha, meaning the ref did not exist or stops existing. */
    public static final String ZERO_SHA = "0000000000000000000000000000000000000000";

    /** A Git object id, sha-1 or sha-256, in lowercase hexadecimal. */
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");

    /**
     * Parses the ref updates of a bounded push prefix.
     * @param prefix the first bytes of the push body
     * @return the updates, in command order; empty when there is no readable command
     */
    public List<RefUpdate> parse(byte[] prefix) {
        return parseRequest(prefix).updates();
    }

    /**
     * Parses the command section and records whether its terminating flush was observed.
     * @param prefix the first bytes of the push body
     * @return parsed updates, command-section completeness and pack offset
     */
    public ParsedRequest parseRequest(byte[] prefix) {
        List<RefUpdate> updates = new ArrayList<>();
        if (prefix == null || prefix.length < LENGTH_DIGITS) {
            return new ParsedRequest(updates, false, -1);
        }
        int offset = 0;
        while (offset + LENGTH_DIGITS <= prefix.length) {
            int length = readLength(prefix, offset);
            if (length == FLUSH_LENGTH) {
                int packStart = offset + LENGTH_DIGITS;
                int packOffset = hasPackSignature(prefix, packStart) ? packStart : -1;
                return new ParsedRequest(updates, true, packOffset);
            }
            if (length <= LENGTH_DIGITS || offset + length > prefix.length) {
                return new ParsedRequest(updates, false, -1);
            }
            String line = new String(prefix, offset + LENGTH_DIGITS, length - LENGTH_DIGITS,
                    StandardCharsets.UTF_8);
            RefUpdate update = commandOf(dropCapabilities(line));
            if (update == null) {
                return new ParsedRequest(updates, false, -1);
            }
            updates.add(update);
            offset += length;
        }
        return new ParsedRequest(updates, false, -1);
    }

    /**
     * Finds the PACK signature that starts the uploaded object pack.
     * @param prefix bounded request prefix
     * @return byte offset, or -1 when this push carries no observable pack
     */
    public int packOffset(byte[] prefix) {
        return parseRequest(prefix).packOffset();
    }

    private static boolean hasPackSignature(byte[] prefix, int offset) {
        if (offset + PACK_SIGNATURE.length > prefix.length) {
            return false;
        }
        for (int index = 0; index < PACK_SIGNATURE.length; index++) {
            if (prefix[offset + index] != PACK_SIGNATURE[index]) {
                return false;
            }
        }
        return true;
    }

    private static int readLength(byte[] prefix, int offset) {
        int length = 0;
        for (int index = 0; index < LENGTH_DIGITS; index++) {
            int digit = Character.digit(prefix[offset + index], LENGTH_RADIX);
            if (digit < 0) {
                return -1;
            }
            length = (length << LENGTH_DIGITS) | digit;
        }
        return length;
    }

    private static String dropCapabilities(String line) {
        int marker = line.indexOf(CAPABILITY_MARKER);
        return marker < 0 ? line : line.substring(0, marker);
    }

    private static RefUpdate commandOf(String line) {
        String trimmed = line.strip();
        String[] tokens = trimmed.split(TOKEN_SEPARATOR);
        if (tokens.length != COMMAND_TOKENS || !isSha(tokens[0]) || !isSha(tokens[1])
                || tokens[2].isBlank()) {
            return null;
        }
        return new RefUpdate(tokens[2], tokens[0], tokens[1], kindOf(tokens[0], tokens[1]));
    }

    private static boolean isSha(String value) {
        return SHA.matcher(value).matches();
    }

    private static RefUpdateKind kindOf(String oldSha, String newSha) {
        if (ZERO_SHA.equals(oldSha)) {
            return RefUpdateKind.CREATE;
        }
        if (ZERO_SHA.equals(newSha)) {
            return RefUpdateKind.DELETE;
        }
        return RefUpdateKind.UPDATE;
    }

    /**
     * Bounded parse result for one receive-pack request.
     * @param updates ref updates observed before the command-section flush
     * @param complete whether the command-section flush was observed
     * @param packOffset pack signature offset, or -1 when no pack was observed
     */
    public record ParsedRequest(List<RefUpdate> updates, boolean complete, int packOffset) {

        /** Keeps the update list immutable. */
        public ParsedRequest {
            updates = List.copyOf(updates);
        }
    }
}
