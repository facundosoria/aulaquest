package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

/**
 * Bounded, temporary storage of a staged {@code git-receive-pack} request.
 * Staging lets the proxy parse and validate the complete command section before
 * it replays the exact bytes upstream, without assuming the assessment proxy's
 * pack limit.
 */
@SuppressWarnings("PMD.CommentSize")
public interface TeacherGitStagingStore {

    /**
     * Stages a request body.
     * @param body client body
     * @param declaredLength declared Content-Length, negative when unknown
     * @return the staged request, which must be closed to delete it
     * @throws IOException when the spool cannot be written
     * @throws TeacherGitRequestTooLargeException when the body exceeds the configured bound
     */
    StagedRequest stage(InputStream body, long declaredLength) throws IOException;

    /**
     * A staged request body.
     */
    interface StagedRequest extends AutoCloseable {

        /**
         * Gives the staged file.
         * @return the path of the temporary file
         */
        Path path();

        /**
         * Gives the exact staged length.
         * @return bytes staged
         */
        long length();

        /**
         * Opens a fresh stream over the staged body for replay.
         * @return a new input stream
         * @throws IOException when the file cannot be read
         */
        InputStream open() throws IOException;

        /**
         * Reads at most a bounded prefix of the staged body.
         * @param maxBytes maximum bytes to read
         * @return the prefix, shorter than the request when the request is larger
         * @throws IOException when the file cannot be read
         */
        byte[] readPrefix(int maxBytes) throws IOException;

        /**
         * Deletes the staged file. Safe to call more than once.
         */
        @Override
        void close();
    }
}
