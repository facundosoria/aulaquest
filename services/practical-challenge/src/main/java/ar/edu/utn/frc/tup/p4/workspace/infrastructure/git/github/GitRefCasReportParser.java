package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Validates the complete report-status v1 of a single exact ref update. */
final class GitRefCasReportParser {
    /** Bytes in a pkt-line header. */
    private static final int HEADER_BYTES = 4;
    /** Largest pkt-line supported by Git. */
    private static final int MAX_PKT_BYTES = 65_520;
    /** Radix of the ASCII length prefix. */
    private static final int HEX_RADIX = 16;
    /** Unsigned byte mask. */
    private static final int BYTE_MASK = 0xff;
    /** A single-ref report contains unpack and one ref status. */
    private static final int REPORT_LINES = 2;

    private GitRefCasReportParser() {
    }

    static void parse(byte[] response, String refName) {
        List<String> lines = linesOf(response);
        if (lines.size() != REPORT_LINES || !lines.getFirst().startsWith("unpack ")) {
            throw unknown();
        }
        String status = lines.getLast();
        boolean unpacked = "unpack ok".equals(lines.getFirst());
        if (status.equals("ok " + refName) && unpacked) {
            return;
        }
        if (status.startsWith("ng " + refName + " ")) {
            throw new RepositoryConflictException("The provider rejected the exact ref update");
        }
        throw unknown();
    }

    private static List<String> linesOf(byte[] response) {
        List<String> lines = new ArrayList<>();
        int position = 0;
        while (position + HEADER_BYTES <= response.length) {
            int length = packetLength(response, position);
            if (length == 0) {
                if (!onlyFlushPackets(response, position + HEADER_BYTES)) {
                    throw unknown();
                }
                return lines;
            }
            if (length <= HEADER_BYTES || length > MAX_PKT_BYTES || position + length > response.length
                    || response[position + length - 1] != '\n') {
                throw unknown();
            }
            lines.add(decode(response, position + HEADER_BYTES, length - HEADER_BYTES - 1));
            position += length;
        }
        throw unknown();
    }

    /**
     * GitHub terminates the report with a second flush packet after the first one, so
     * any number of whole flush packets may follow the report.
     * Anything else is not trusted.
     * @param response complete provider report
     * @param offset first byte after the report's initial flush packet
     * @return whether the remaining bytes are whole flush packets only
     */
    private static boolean onlyFlushPackets(byte[] response, int offset) {
        int position = offset;
        while (position < response.length) {
            if (position + HEADER_BYTES > response.length || packetLength(response, position) != 0) {
                return false;
            }
            position += HEADER_BYTES;
        }
        return true;
    }

    private static int packetLength(byte[] response, int offset) {
        int length = 0;
        for (int index = offset; index < offset + HEADER_BYTES; index++) {
            int value = response[index] & BYTE_MASK;
            if (!isAsciiHex(value)) {
                throw unknown();
            }
            length = length * HEX_RADIX + Character.digit(value, HEX_RADIX);
        }
        return length;
    }

    private static boolean isAsciiHex(int value) {
        return value >= '0' && value <= '9' || value >= 'a' && value <= 'f' || value >= 'A' && value <= 'F';
    }

    private static String decode(byte[] response, int offset, int length) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(response, offset, length)).toString();
        } catch (CharacterCodingException malformed) {
            throw new ProviderTransientException("The exact ref update report is not valid UTF-8", malformed);
        }
    }

    private static ProviderTransientException unknown() {
        return new ProviderTransientException("The exact ref update outcome is unknown");
    }
}
