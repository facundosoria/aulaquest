package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

/**
 * File-backed staging store. A push body is written to a mode-0600 temporary
 * file in a configured directory, bounded while it is copied, and deleted in
 * every path. The pack is never held in memory.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public final class FileTeacherGitStagingStore implements TeacherGitStagingStore {

    /** Size of the copy buffer. */
    private static final int BUFFER_BYTES = 8192;

    /** Permissions of the temporary request file. */
    private static final Set<PosixFilePermission> OWNER_ONLY = PosixFilePermissions.fromString("rw-------");

    /** Directory that holds staged requests. */
    private final Path directory;

    /** Maximum bytes of one request. */
    private final long maxBytes;

    /**
     * Creates the store.
     * @param storageDirectory spool directory
     * @param maximumBytes maximum request size
     */
    public FileTeacherGitStagingStore(Path storageDirectory, long maximumBytes) {
        if (storageDirectory == null) {
            throw new IllegalArgumentException("The teacher Git spool directory is required");
        }
        if (maximumBytes <= 0) {
            throw new IllegalArgumentException("The teacher Git request bound must be positive");
        }
        this.directory = storageDirectory;
        this.maxBytes = maximumBytes;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public StagedRequest stage(InputStream body, long declaredLength) throws IOException {
        if (declaredLength > maxBytes) {
            throw new TeacherGitRequestTooLargeException("The push request exceeds the configured maximum");
        }
        Files.createDirectories(directory);
        Path file = Files.createTempFile(directory, "teacher-git-", ".request");
        applyOwnerOnly(file);
        boolean success = false;
        try {
            long copied = copy(body, file);
            if (copied > maxBytes) {
                throw new TeacherGitRequestTooLargeException("The push request exceeds the configured maximum");
            }
            success = true;
            return new StagedFile(file, copied);
        } finally {
            if (!success) {
                Files.deleteIfExists(file);
            }
        }
    }

    private long copy(InputStream body, Path file) throws IOException {
        long copied = 0;
        try (OutputStream sink = Files.newOutputStream(file)) {
            byte[] buffer = new byte[BUFFER_BYTES];
            int read = body.read(buffer);
            while (read >= 0) {
                copied += read;
                if (copied > maxBytes) {
                    throw new TeacherGitRequestTooLargeException("The push request exceeds the configured maximum");
                }
                sink.write(buffer, 0, read);
                read = body.read(buffer);
            }
        }
        return copied;
    }

    private static void applyOwnerOnly(Path file) {
        try {
            Files.setPosixFilePermissions(file, OWNER_ONLY);
        } catch (UnsupportedOperationException | IOException ignored) {
            // A non-POSIX filesystem has no mode bits; the temp file stays as private as the platform allows.
        }
    }

    /** A staged file that deletes itself on close. */
    private static final class StagedFile implements StagedRequest {

        /** Temporary file. */
        private final Path file;

        /** Exact staged length. */
        private final long stagedLength;

        /** Whether the file was deleted. */
        private boolean deleted;

        private StagedFile(Path stagedFile, long fileLength) {
            this.file = stagedFile;
            this.stagedLength = fileLength;
        }

        @Override
        public Path path() {
            return file;
        }

        @Override
        public long length() {
            return stagedLength;
        }

        @Override
        public InputStream open() throws IOException {
            return Files.newInputStream(file);
        }

        @Override
        public byte[] readPrefix(int maxBytes) throws IOException {
            try (InputStream stream = Files.newInputStream(file)) {
                return stream.readNBytes(maxBytes);
            }
        }

        @Override
        public void close() {
            if (deleted) {
                return;
            }
            deleted = true;
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
                // Best effort: the file is private and confined to the spool directory.
            }
        }
    }
}
