package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;

/** Parses the bounded {@code git-receive-pack} report-status response. */
@SuppressWarnings({"PMD.AvoidInstantiatingObjectsInLoops", "PMD.AtLeastOneConstructor"})
public final class GitReceivePackStatusParser {

    /** Bytes in the hexadecimal pkt-line length. */
    private static final int LENGTH_DIGITS = 4;

    /** Radix of a pkt-line length. */
    private static final int HEX_RADIX = 16;

    /** Bits represented by one hexadecimal digit. */
    private static final int BITS_PER_HEX_DIGIT = 4;

    /** Converts a signed byte to its unsigned value. */
    private static final int UNSIGNED_BYTE_MASK = 0xff;

    /** Side-band channel carrying protocol data. */
    private static final int DATA_CHANNEL = 1;

    /** Side-band channel carrying progress text. */
    private static final int PROGRESS_CHANNEL = 2;

    /** Side-band channel carrying fatal progress text. */
    private static final int FATAL_CHANNEL = 3;

    /** Characters before an accepted ref in an {@code ok } line. */
    private static final int OK_PREFIX_LENGTH = 3;

    /**
     * Parses direct or side-band-wrapped report-status pkt-lines.
     * @param response bounded receive-pack response
     * @return acceptance facts reported by the upstream provider
     */
    public ReportStatus parse(byte[] response) {
        MutableStatus status = new MutableStatus();
        ByteArrayOutputStream sideband = new ByteArrayOutputStream();
        boolean complete = parsePackets(response, status, sideband);
        if (sideband.size() > 0) {
            complete = complete && parsePackets(sideband.toByteArray(), status, new ByteArrayOutputStream());
        }
        return new ReportStatus(status.unpackReported, complete, status.unpackOk,
                Set.copyOf(status.acceptedRefs), Set.copyOf(status.reportedRefs));
    }

    private static boolean parsePackets(byte[] bytes, MutableStatus status, ByteArrayOutputStream sideband) {
        int offset = 0;
        while (offset + LENGTH_DIGITS <= bytes.length) {
            int length = lengthOf(bytes, offset);
            if (length == 0) {
                return true;
            }
            if (length <= LENGTH_DIGITS || offset + length > bytes.length) {
                return false;
            }
            int payloadOffset = offset + LENGTH_DIGITS;
            int payloadLength = length - LENGTH_DIGITS;
            int channel = bytes[payloadOffset] & UNSIGNED_BYTE_MASK;
            if (channel == DATA_CHANNEL) {
                sideband.write(bytes, payloadOffset + 1, payloadLength - 1);
            } else if (channel != PROGRESS_CHANNEL && channel != FATAL_CHANNEL) {
                parseText(new String(bytes, payloadOffset, payloadLength, StandardCharsets.UTF_8), status);
            }
            offset += length;
        }
        return false;
    }

    private static void parseText(String text, MutableStatus status) {
        for (String raw : text.split("\\R")) {
            String line = raw.strip();
            if (line.startsWith("unpack ")) {
                status.unpackReported = true;
                status.unpackOk = "unpack ok".equals(line);
            } else if (line.startsWith("ok ")) {
                String ref = line.substring(OK_PREFIX_LENGTH).strip();
                status.reportedRefs.add(ref);
                status.acceptedRefs.add(ref);
            } else if (line.startsWith("ng ")) {
                int reason = line.indexOf(' ', OK_PREFIX_LENGTH);
                String ref = reason < 0 ? line.substring(OK_PREFIX_LENGTH).strip()
                        : line.substring(OK_PREFIX_LENGTH, reason).strip();
                status.reportedRefs.add(ref);
            }
        }
    }

    private static int lengthOf(byte[] bytes, int offset) {
        int length = 0;
        for (int index = 0; index < LENGTH_DIGITS; index++) {
            int digit = Character.digit(bytes[offset + index], HEX_RADIX);
            if (digit < 0) {
                return -1;
            }
            length = (length << BITS_PER_HEX_DIGIT) | digit;
        }
        return length;
    }

    /**
     * Parsed report-status facts.
     * @param reported whether the mandatory unpack report was observed
     * @param complete whether the response ended with a complete pkt-line flush
     * @param unpackOk whether unpack completed successfully
     * @param acceptedRefs refs explicitly reported as accepted
     * @param reportedRefs refs with an explicit ok or ng status
     */
    public record ReportStatus(boolean reported, boolean complete, boolean unpackOk,
            Set<String> acceptedRefs, Set<String> reportedRefs) {
    }

    /** Mutable accumulator while direct and side-band packets are parsed. */
    private static final class MutableStatus {
        /** Whether the mandatory unpack status was observed. */
        private boolean unpackReported;
        /** Whether the unpack line reported success. */
        private boolean unpackOk;
        /** Refs whose status line reported success. */
        private final Set<String> acceptedRefs = new LinkedHashSet<>();
        /** Refs whose status line was observed, whether accepted or rejected. */
        private final Set<String> reportedRefs = new LinkedHashSet<>();
    }
}
