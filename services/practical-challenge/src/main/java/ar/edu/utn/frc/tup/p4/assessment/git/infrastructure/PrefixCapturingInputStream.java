package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Captures the bounded prefix of a stream while it is relayed (GIT-022). The proxy
 * reads the ref commands of a push from those first bytes, and only those: the
 * pack that follows is never buffered, so the memory the proxy holds is fixed
 * regardless of the pack size.
 */
@SuppressWarnings("PMD.AvoidFieldNameMatchingMethodName")
final class PrefixCapturingInputStream extends FilterInputStream {

    /** Buffer size of a single relayed chunk. */
    private static final int CHUNK = 8192;

    /** Capture kept at most. */
    private final int limit;

    /** Captured prefix. */
    private final ByteArrayOutputStream captured;

    /** Total bytes read, including bytes beyond the retained prefix. */
    private long observed;

    /**
     * Wraps a stream.
     * @param source the stream to relay
     * @param maxBytes bytes captured at most
     */
    PrefixCapturingInputStream(InputStream source, int maxBytes) {
        super(source);
        this.limit = maxBytes;
        this.captured = new ByteArrayOutputStream(Math.min(maxBytes, CHUNK));
    }

    /**
     * Gives the prefix captured so far.
     * @return the captured bytes
     */
    byte[] captured() {
        return captured.toByteArray();
    }

    /**
     * Returns the total bytes consumed from the source.
     * @return consumed bytes, including bytes outside the retained prefix
     */
    long observedBytes() {
        return observed;
    }

    @Override
    public int read() throws IOException {
        int value = super.read();
        if (value >= 0 && captured.size() < limit) {
            captured.write(value);
        }
        if (value >= 0) {
            observed++;
        }
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        int read = super.read(buffer, offset, length);
        if (read > 0) {
            observed += read;
            int room = limit - captured.size();
            if (room > 0) {
                captured.write(buffer, offset, Math.min(room, read));
            }
        }
        return read;
    }
}
