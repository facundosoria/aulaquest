package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Enforces the maximum pack size while the body is relayed (GIT-016). The limit is
 * checked on the bytes that actually flow, so a chunked body with no declared
 * length cannot bypass it, and the proxy fails as too large instead of buffering.
 */
final class BoundedInputStream extends FilterInputStream {

    /** Bytes still allowed. */
    private final long limit;

    /** Bytes relayed so far. */
    private long relayed;

    /**
     * Wraps a stream.
     * @param source the stream to relay
     * @param maxBytes maximum bytes allowed
     */
    BoundedInputStream(InputStream source, long maxBytes) {
        super(source);
        this.limit = maxBytes;
    }

    @Override
    public int read() throws IOException {
        int value = super.read();
        if (value >= 0) {
            count(1);
        }
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        int read = super.read(buffer, offset, length);
        if (read > 0) {
            count(read);
        }
        return read;
    }

    private void count(int bytes) throws PackTooLargeException {
        relayed += bytes;
        if (relayed > limit) {
            throw new PackTooLargeException();
        }
    }

    /**
     * Signals that the relayed body exceeded the configured maximum.
     */
    static final class PackTooLargeException extends IOException {

        /** Serial form of the error. */
        private static final long serialVersionUID = 1L;

        /** Creates the error. */
        PackTooLargeException() {
            super("The pack exceeds the configured maximum");
        }
    }
}
