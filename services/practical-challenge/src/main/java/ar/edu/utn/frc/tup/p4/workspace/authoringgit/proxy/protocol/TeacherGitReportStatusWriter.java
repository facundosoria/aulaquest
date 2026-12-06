package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Builds Git-compatible receive-pack answers for refusals decided before or
 * instead of an upstream response. The route never answers a push with a JSON
 * problem: the client must see report-status or an {@code ERR} pkt-line.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class TeacherGitReportStatusWriter {

    /** Maximum payload of one side-band packet. */
    private static final int SIDEBAND_CHUNK = 65515;

    /** Length of the four hexadecimal pkt-line digits. */
    private static final int LENGTH_DIGITS = 4;

    /** Side-band channel carrying report data. */
    private static final int DATA_CHANNEL = 1;

    /** Side-band channel carrying messages the client prints as "remote: ...". */
    private static final int MESSAGE_CHANNEL = 2;

    /** Side-band channel carrying fatal text. */
    private static final int FATAL_CHANNEL = 3;

    /** Flush pkt-line. */
    private static final byte[] FLUSH = {'0', '0', '0', '0'};

    /** Safe prefix of a rejection reason. */
    private static final String REJECTION_PREFIX = "remote rejected: ";

    /**
     * Utility class: not instantiable.
     */
    private TeacherGitReportStatusWriter() {
        // no instances
    }

    /**
     * Builds the report of a refusal that applied no ref.
     * @param refNames every ref declared by the client
     * @param reason safe reason shown to the client
     * @param sideband whether the client requested side-band wrapping
     * @return the complete receive-pack response body
     */
    public static byte[] rejection(List<String> refNames, String reason, boolean sideband) {
        byte[] direct = directRejection(refNames, reason);
        return sideband ? sideband(direct) : direct;
    }

    /**
     * Builds the report of a refusal that applied no ref and tells the teacher why, line by line. A client that
     * negotiated side-band prints the lines as {@code remote:} messages before the result; one that did not gets the
     * summary as the reason of the refusal.
     * @param refNames every ref declared by the client
     * @param summary one line for a client without side-band
     * @param messages the lines to show
     * @param sideband whether the client requested side-band wrapping
     * @return the complete receive-pack response body
     */
    public static byte[] rejection(List<String> refNames, String summary, List<String> messages, boolean sideband) {
        byte[] result = rejection(refNames, summary, sideband);
        return sideband ? concat(notice(messages, true), result) : result;
    }

    /**
     * Builds the side-band packets that make a client print some lines as {@code remote:} messages. It is empty for a
     * client that did not negotiate side-band, which has no channel to show them on.
     * @param messages the lines to show
     * @param sideband whether the client requested side-band wrapping
     * @return the packets, to be placed before the result
     */
    public static byte[] notice(List<String> messages, boolean sideband) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        if (!sideband) {
            return body.toByteArray();
        }
        for (String message : messages) {
            byte[] text = (safeText(message) + "\n").getBytes(StandardCharsets.UTF_8);
            byte[] payload = new byte[Math.min(text.length, SIDEBAND_CHUNK) + 1];
            payload[0] = MESSAGE_CHANNEL;
            System.arraycopy(text, 0, payload, 1, payload.length - 1);
            body.writeBytes(packet(payload));
        }
        return body.toByteArray();
    }

    /**
     * Places notice packets before a receive-pack result.
     * @param notice the packets of {@link #notice}
     * @param result the result
     * @return both, in order
     */
    public static byte[] concat(byte[] notice, byte[] result) {
        if (notice.length == 0) {
            return result;
        }
        byte[] all = new byte[notice.length + result.length];
        System.arraycopy(notice, 0, all, 0, notice.length);
        System.arraycopy(result, 0, all, notice.length, result.length);
        return all;
    }

    /**
     * Builds a Git {@code ERR} packet for a request that could not be parsed.
     * @param message safe message
     * @return the pkt-line response body
     */
    public static byte[] error(String message) {
        return packet("ERR " + safeText(message) + "\n");
    }

    /**
     * Builds a fatal answer for a request whose outcome is unknown. When the
     * client negotiated side-band, the fatal text travels on channel three, so
     * the client does not mistake the packet for an unwrapped ERR band.
     * @param message safe message
     * @param sideband whether the client requested side-band framing
     * @return the complete receive-pack response body
     */
    public static byte[] fatal(String message, boolean sideband) {
        if (!sideband) {
            return error(message);
        }
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(packet(fatalPayload(message)));
        body.writeBytes(FLUSH);
        return body.toByteArray();
    }

    private static byte[] fatalPayload(String message) {
        byte[] text = ("fatal: " + safeText(message) + "\n").getBytes(StandardCharsets.UTF_8);
        byte[] payload = new byte[text.length + 1];
        payload[0] = FATAL_CHANNEL;
        System.arraycopy(text, 0, payload, 1, text.length);
        return payload;
    }

    private static byte[] directRejection(List<String> refNames, String reason) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(packet("unpack ok\n"));
        for (String refName : refNames) {
            body.writeBytes(packet("ng " + refName + " " + REJECTION_PREFIX + safeText(reason) + "\n"));
        }
        body.writeBytes(FLUSH);
        return body.toByteArray();
    }

    private static byte[] sideband(byte[] direct) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        int offset = 0;
        while (offset < direct.length) {
            int length = Math.min(SIDEBAND_CHUNK, direct.length - offset);
            byte[] payload = new byte[length + 1];
            payload[0] = DATA_CHANNEL;
            System.arraycopy(direct, offset, payload, 1, length);
            body.writeBytes(packet(payload));
            offset += length;
        }
        body.writeBytes(FLUSH);
        return body.toByteArray();
    }

    private static byte[] packet(String payload) {
        return packet(payload.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] packet(byte[] payload) {
        byte[] header = String.format("%04x", payload.length + LENGTH_DIGITS).getBytes(StandardCharsets.US_ASCII);
        byte[] packet = new byte[header.length + payload.length];
        System.arraycopy(header, 0, packet, 0, header.length);
        System.arraycopy(payload, 0, packet, header.length, payload.length);
        return packet;
    }

    private static String safeText(String value) {
        if (value == null || value.isBlank()) {
            return "request rejected";
        }
        return value.replace('\r', ' ').replace('\n', ' ');
    }

}
