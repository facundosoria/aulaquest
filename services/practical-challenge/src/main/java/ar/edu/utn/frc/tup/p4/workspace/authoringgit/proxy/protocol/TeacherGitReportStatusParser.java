package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Strict parser of a {@code git-receive-pack} report-status, including the
 * side-band and {@code report-status-v2} variants. HTTP 200 alone is never
 * acceptance: only a complete report with one status line per requested ref is
 * proof.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.GodClass",
        "PMD.CognitiveComplexity", "PMD.AvoidLiteralsInIfCondition", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class TeacherGitReportStatusParser {

    /** Length of the four hexadecimal pkt-line length digits. */
    private static final int LENGTH_DIGITS = 4;

    /** Radix of a pkt-line length. */
    private static final int LENGTH_RADIX = 16;

    /** Maximum pkt-line length representable with four digits. */
    private static final int MAX_PKT_LINE = 0xffff;

    /** Length of a flush pkt-line. */
    private static final int FLUSH_LENGTH = 0;

    /** Side-band channel carrying protocol data. */
    private static final int DATA_CHANNEL = 1;

    /** Side-band channel carrying progress text. */
    private static final int PROGRESS_CHANNEL = 2;

    /** Side-band channel carrying fatal text. */
    private static final int FATAL_CHANNEL = 3;

    /** Prefix of an accepted-ref line. */
    private static final String OK_PREFIX = "ok ";

    /** Prefix of a rejected-ref line. */
    private static final String NG_PREFIX = "ng ";

    /** Prefix of the unpack line. */
    private static final String UNPACK_PREFIX = "unpack ";

    /** Successful unpack line. */
    private static final String UNPACK_OK = "unpack ok";

    /** Prefix of a report-status-v2 option line. */
    private static final String OPTION_PREFIX = "option ";

    /** Prefix of a malformed unpack line with an error reason. */
    private static final String UNPACK_ERROR = "unpack error";

    /** Prefix of an error packet. */
    private static final String ERROR_PREFIX = "ERR ";

    /** Option names allowed by report-status-v2. */
    private static final Set<String> OPTION_NAMES = Set.of("refname", "old-oid", "new-oid", "forced-update");

    /** Converts a signed byte to its unsigned value. */
    private static final int UNSIGNED_BYTE_MASK = 0xff;

    /** Carriage return trimmed from a line. */
    private static final char CARRIAGE_RETURN = '\r';

    /**
     * Parses a bounded report-status response.
     * @param response complete response body, already bounded by the caller
     * @return parsed facts; malformed input is reported as an unknown outcome
     */
    public TeacherGitReportStatus parse(byte[] response) {
        if (response == null || response.length == 0) {
            return unknown();
        }
        try {
            return parseFramed(response);
        } catch (TeacherGitProtocolException malformed) {
            return unknown();
        }
    }

    private static TeacherGitReportStatus parseFramed(byte[] response) {
        PktLines outer = readPackets(response);
        if (outer.malformed) {
            return unknown();
        }
        if (outer.errorPacket) {
            return new TeacherGitReportStatus(true, false, false, Set.of(), Set.of(), Set.of(),
                    null, true);
        }
        if (!outer.complete) {
            return unknown();
        }
        if (outer.mixed) {
            return unknown();
        }
        if (outer.sideband) {
            return parseSideband(outer);
        }
        MutableStatus status = new MutableStatus();
        parsePackets(outer.directPackets, status);
        return status.toReport(outer.complete);
    }

    private static TeacherGitReportStatus parseSideband(PktLines outer) {
        MutableStatus status = new MutableStatus();
        if (outer.data.size() > 0) {
            PktLines nested = readPackets(outer.data.toByteArray());
            if (!nested.complete || nested.sideband || nested.errorPacket || nested.mixed) {
                return unknown();
            }
            parsePackets(nested.directPackets, status);
        }
        if (outer.fatal != null) {
            return new TeacherGitReportStatus(outer.complete, status.unpackReported, status.unpackOk,
                    status.acceptedRefs, status.rejectedRefs, status.reportedRefs, outer.fatal, false);
        }
        return status.toReport(outer.complete);
    }

    private static PktLines readPackets(byte[] bytes) {
        PktLines lines = new PktLines();
        int offset = 0;
        while (offset + LENGTH_DIGITS <= bytes.length) {
            int length = readLength(bytes, offset);
            if (length == FLUSH_LENGTH) {
                lines.complete = offset + LENGTH_DIGITS == bytes.length;
                return lines;
            }
            if (length <= LENGTH_DIGITS || length > MAX_PKT_LINE || offset + length > bytes.length) {
                return lines;
            }
            int payloadOffset = offset + LENGTH_DIGITS;
            int payloadLength = length - LENGTH_DIGITS;
            int channel = bytes[payloadOffset] & UNSIGNED_BYTE_MASK;
            if (channel == DATA_CHANNEL || channel == PROGRESS_CHANNEL || channel == FATAL_CHANNEL) {
                if (!lines.directPackets.isEmpty()) {
                    lines.mixed = true;
                }
                if (payloadLength <= 1) {
                    lines.malformed = true;
                }
                lines.sideband = true;
                appendChannel(bytes, payloadOffset, payloadLength, channel, lines);
            } else {
                if (lines.sideband) {
                    lines.mixed = true;
                    return lines;
                }
                if (startsWithError(bytes, payloadOffset, payloadLength)) {
                    lines.errorPacket = true;
                }
                byte[] payload = java.util.Arrays.copyOfRange(bytes, payloadOffset, payloadOffset + payloadLength);
                lines.directPackets.add(payload);
            }
            offset += length;
        }
        return lines;
    }

    private static void appendChannel(byte[] bytes, int payloadOffset, int payloadLength,
            int channel, PktLines lines) {
        if (payloadLength <= 1) {
            return;
        }
        if (channel == DATA_CHANNEL) {
            lines.data.write(bytes, payloadOffset + 1, payloadLength - 1);
        } else if (channel == FATAL_CHANNEL) {
            lines.fatal = new String(bytes, payloadOffset + 1, payloadLength - 1, StandardCharsets.UTF_8);
        }
    }

    private static void parsePackets(List<byte[]> packets, MutableStatus status) {
        for (byte[] packet : packets) {
            String text = new String(packet, StandardCharsets.UTF_8);
            for (String raw : text.split("\n", -1)) {
                String line = raw;
                if (!line.isEmpty() && line.charAt(line.length() - 1) == CARRIAGE_RETURN) {
                    line = line.substring(0, line.length() - 1);
                }
                if (line.isEmpty()) {
                    continue;
                }
                parseLine(line, status);
            }
        }
    }

    private static void parseLine(String line, MutableStatus status) {
        if (line.startsWith(UNPACK_PREFIX)) {
            status.requireUnpackOnce();
            status.unpackReported = true;
            if (UNPACK_OK.equals(line)) {
                status.unpackOk = true;
            } else if (line.startsWith(UNPACK_ERROR)) {
                status.unpackOk = false;
            } else {
                throw new TeacherGitProtocolException("The push report has a malformed unpack line");
            }
            status.optionAllowed = false;
            return;
        }
        if (line.startsWith(OK_PREFIX)) {
            String ref = refOnly(line, OK_PREFIX.length());
            status.accept(ref);
            status.optionAllowed = true;
            return;
        }
        if (line.startsWith(NG_PREFIX)) {
            String rest = line.substring(NG_PREFIX.length()).strip();
            int reason = rest.indexOf(' ');
            if (reason < 0 || rest.substring(reason + 1).isBlank()) {
                throw new TeacherGitProtocolException("The push report has a malformed rejection line");
            }
            status.reject(rest.substring(0, reason));
            status.optionAllowed = true;
            return;
        }
        if (line.startsWith(OPTION_PREFIX)) {
            String option = line.substring(OPTION_PREFIX.length()).strip();
            int separator = option.indexOf(' ');
            String name = separator < 0 ? option : option.substring(0, separator);
            if (!status.optionAllowed || name.isBlank() || !OPTION_NAMES.contains(name)) {
                throw new TeacherGitProtocolException("The push report has a malformed option line");
            }
            return;
        }
        throw new TeacherGitProtocolException("The push report contains an unknown line");
    }

    private static String refOnly(String line, int prefixLength) {
        String ref = line.substring(prefixLength);
        return TeacherGitRefPolicy.validateRefName(ref);
    }

    private static boolean startsWithError(byte[] bytes, int offset, int length) {
        byte[] prefix = ERROR_PREFIX.getBytes(StandardCharsets.UTF_8);
        if (length < prefix.length) {
            return false;
        }
        for (int index = 0; index < prefix.length; index++) {
            if (bytes[offset + index] != prefix[index]) {
                return false;
            }
        }
        return true;
    }

    private static int readLength(byte[] bytes, int offset) {
        int length = 0;
        for (int index = 0; index < LENGTH_DIGITS; index++) {
            int digit = Character.digit(bytes[offset + index], LENGTH_RADIX);
            if (digit < 0) {
                throw new TeacherGitProtocolException("The push report pkt-line length is malformed");
            }
            length = (length << LENGTH_DIGITS) | digit;
        }
        return length;
    }

    private static TeacherGitReportStatus unknown() {
        return new TeacherGitReportStatus(false, false, false, Set.of(), Set.of(), Set.of(), null, false);
    }

    /** Accumulated pkt-line framing facts. */
    private static final class PktLines {
        /** Direct report packet payloads, kept in packet boundaries. */
        private final List<byte[]> directPackets = new ArrayList<>();
        /** Side-band channel one bytes. */
        private final ByteArrayOutputStream data = new ByteArrayOutputStream();
        /** Whether any side-band packet was observed. */
        private boolean sideband;
        /** Whether the framing ended with a flush. */
        private boolean complete;
        /** Whether an ERR packet was observed. */
        private boolean errorPacket;
        /** Fatal side-band text, may be null. */
        private String fatal;
        /** Whether direct and side-band framing were mixed. */
        private boolean mixed;
        /** Whether a side-band packet was malformed. */
        private boolean malformed;
    }

    /** Mutable status accumulator. */
    private static final class MutableStatus {
        /** Whether unpack was seen. */
        private boolean unpackReported;
        /** Whether unpack succeeded. */
        private boolean unpackOk;
        /** Accepted refs. */
        private final Set<String> acceptedRefs = new LinkedHashSet<>();
        /** Rejected refs. */
        private final Set<String> rejectedRefs = new LinkedHashSet<>();
        /** All reported refs. */
        private final Set<String> reportedRefs = new LinkedHashSet<>();

        /** Whether a report-status-v2 option line may follow. */
        private boolean optionAllowed;

        private void requireUnpackOnce() {
            if (unpackReported) {
                throw new TeacherGitProtocolException("The push report repeats unpack");
            }
        }

        private void accept(String ref) {
            addReported(ref);
            acceptedRefs.add(ref);
        }

        private void reject(String ref) {
            addReported(ref);
            rejectedRefs.add(ref);
        }

        private void addReported(String ref) {
            if (!reportedRefs.add(ref)) {
                throw new TeacherGitProtocolException("The push report repeats a ref");
            }
        }

        private TeacherGitReportStatus toReport(boolean complete) {
            return new TeacherGitReportStatus(complete, unpackReported, unpackOk,
                    acceptedRefs, rejectedRefs, reportedRefs, null, false);
        }
    }
}
