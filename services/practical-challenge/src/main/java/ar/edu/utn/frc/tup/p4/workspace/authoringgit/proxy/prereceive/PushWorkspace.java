package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.BlobSource;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;

import lombok.extern.slf4j.Slf4j;

import org.eclipse.jgit.errors.CorruptObjectException;
import org.eclipse.jgit.errors.LargeObjectException;
import org.eclipse.jgit.lib.AnyObjectId;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectChecker;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.ProgressMonitor;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.PackParser;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.util.FileUtils;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A temporary bare repository that holds only the objects of a push and the tips it builds on, so the tree a push
 * would produce can be read without a working tree, a hook, a filter or any call to the provider. Nothing is ever
 * checked out or executed: objects go in through the pack parser and come out through a tree walk. It is deleted
 * when it is closed, whatever happened.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CloseResource",
        "PMD.PreserveStackTrace", "PMD.ReturnEmptyCollectionRatherThanNull"})
@Slf4j
final class PushWorkspace implements AutoCloseable {

    /** Bytes of the pack header: the signature, the version and the object count. */
    private static final int PACK_HEADER = 12;

    /** Signature every pack starts with. */
    private static final byte[] SIGNATURE = {'P', 'A', 'C', 'K'};

    /** Highest pack version this reader accepts. */
    private static final int MAX_VERSION = 3;

    /** Pack versions Git has ever written. */
    private static final int FIRST_VERSION = 2;

    /** Message with which a budget refusal is recognized. */
    private static final String BUDGET_MESSAGE = "push budget exceeded";

    /** The directory that holds the repository. */
    private final Path directory;

    /** The repository. */
    private final Repository repository;

    /** Holders of the workspace: the push, plus a reader that outlives it when the push gives up on it. */
    private final AtomicInteger holders = new AtomicInteger(1);

    private PushWorkspace(Path folder, Repository bare) {
        this.directory = folder;
        this.repository = bare;
    }

    /**
     * Creates the temporary repository.
     * @param spool the directory where temporary files of the proxy live
     * @return the workspace, to be closed
     * @throws IOException when it cannot be created
     */
    static PushWorkspace open(Path spool) throws IOException {
        Files.createDirectories(spool);
        Path folder = Files.createTempDirectory(spool, "pre-receive-");
        try {
            Repository bare = new FileRepositoryBuilder().setGitDir(folder.resolve("scratch.git").toFile()).setBare()
                    .build();
            bare.create(true);
            return new PushWorkspace(folder, bare);
        } catch (IOException | RuntimeException failure) {
            delete(folder);
            throw failure;
        }
    }

    /**
     * The bounds a pack must stay within.
     * @param maxObjects most objects in the pack
     * @param maxMetadataBytes most bytes the commits and trees expand to, summed; the pack parser does not show the
     *        content of a file to be summed, so each file is bounded by {@code maxObjectBytes} instead, and the whole
     *        work by the deadline
     * @param maxObjectBytes largest single object
     * @param deadlineNanos {@link System#nanoTime()} after which the work is cancelled
     */
    record Budget(int maxObjects, long maxMetadataBytes, long maxObjectBytes, long deadlineNanos) {
    }

    /**
     * Reads a pack into the repository.
     * @param pack the pack, from its first byte
     * @param thin whether the pack may refer to objects that are not in it
     * @param budget the bounds
     * @throws IOException when the pack cannot be read, is over the budget or refers to an object the repository lacks
     */
    void ingest(InputStream pack, boolean thin, Budget budget) throws IOException {
        byte[] header = new byte[PACK_HEADER];
        new DataInputStream(pack).readFully(header);
        int count = checkedHeader(header);
        if (count > budget.maxObjects()) {
            throw new PackOverBudgetException("the pack holds more objects than the template limits allow");
        }
        BudgetChecker checker = new BudgetChecker(budget.maxMetadataBytes());
        try (ObjectInserter inserter = repository.newObjectInserter();
                InputStream whole = new SequenceInputStream(new java.io.ByteArrayInputStream(header), pack)) {
            PackParser parser = inserter.newPackParser(whole);
            parser.setAllowThin(thin);
            parser.setMaxObjectSizeLimit(budget.maxObjectBytes());
            parser.setObjectChecker(checker);
            parser.parse(new Deadline(budget.deadlineNanos()));
            inserter.flush();
        } catch (CorruptObjectException corrupt) {
            if (checker.exceeded()) {
                throw new PackOverBudgetException("the commits and trees of the pack are larger than the template limits allow");
            }
            throw corrupt;
        } catch (org.eclipse.jgit.errors.TooLargeObjectInPackException tooLarge) {
            throw new PackOverBudgetException("the pack holds an object larger than the template limits allow");
        }
    }

    /**
     * Reads the tree of a commit.
     * @param branch the branch the commit belongs to
     * @param commit the commit
     * @param maxEntries most entries listed; one more than the limit is enough for the limits rule to report
     * @return the inventory
     * @throws IOException when the commit or its tree cannot be read
     */
    TemplateTree tree(String branch, String commit, int maxEntries) throws IOException {
        List<GitTreeEntry> entries = new ArrayList<>();
        try (RevWalk walk = new RevWalk(repository); ObjectReader reader = repository.newObjectReader();
                TreeWalk files = new TreeWalk(repository)) {
            RevCommit tip = walk.parseCommit(ObjectId.fromString(commit));
            files.addTree(tip.getTree());
            files.setRecursive(true);
            while (entries.size() <= maxEntries && files.next()) {
                FileMode mode = files.getFileMode();
                boolean gitlink = mode == FileMode.GITLINK;
                Long size = gitlink ? null : reader.getObjectSize(files.getObjectId(0), Constants.OBJ_BLOB);
                entries.add(new GitTreeEntry(files.getPathString(), Integer.toOctalString(mode.getBits()),
                        gitlink ? "commit" : GitTreeEntry.TYPE_BLOB, size, files.getObjectId(0).name()));
            }
        }
        return new TemplateTree(branch, commit, entries);
    }

    /**
     * Gives a source that reads the bytes of files from the repository, with the same bound per file the provider has.
     * @return the blob source
     */
    BlobSource blobSource() {
        return (tree, entries, maxBytes) -> {
            Map<String, byte[]> read = new HashMap<>();
            try (ObjectReader reader = repository.newObjectReader()) {
                for (GitTreeEntry entry : entries) {
                    byte[] bytes = bytes(reader, entry, maxBytes);
                    if (bytes != null) {
                        read.put(entry.path(), bytes);
                    }
                }
            } catch (IOException unreadable) {
                throw new java.io.UncheckedIOException(unreadable);
            }
            return read;
        };
    }

    /**
     * Reads the regular files of a tree as text, for the completeness rule.
     * @param tree the inventory
     * @param maxBytes largest file read
     * @return the files that fit the bound
     * @throws IOException when an object cannot be read
     */
    List<WorkspaceFile> files(TemplateTree tree, int maxBytes) throws IOException {
        List<WorkspaceFile> files = new ArrayList<>();
        try (ObjectReader reader = repository.newObjectReader()) {
            for (GitTreeEntry entry : tree.entries()) {
                byte[] bytes = bytes(reader, entry, maxBytes);
                if (bytes != null) {
                    files.add(new WorkspaceFile(entry.path(), new String(bytes, StandardCharsets.UTF_8)));
                }
            }
        }
        return files;
    }

    /**
     * Registers one more holder, which must call {@link #close()} when it is done. The directory is deleted when the
     * last holder lets go, so work that is still running after the push gave up never writes into a deleted folder.
     */
    void retain() {
        holders.incrementAndGet();
    }

    @Override
    public void close() {
        if (holders.decrementAndGet() == 0) {
            repository.close();
            delete(directory);
        }
    }

    private static byte[] bytes(ObjectReader reader, GitTreeEntry entry, int maxBytes) throws IOException {
        if (!entry.isRegularFile() || entry.blobSha() == null) {
            return null;
        }
        ObjectLoader loader = reader.open(ObjectId.fromString(entry.blobSha()), Constants.OBJ_BLOB);
        if (loader.getSize() > maxBytes) {
            return null;
        }
        try {
            return loader.getBytes(maxBytes);
        } catch (LargeObjectException tooLarge) {
            return null;
        }
    }

    private static int checkedHeader(byte[] header) throws IOException {
        for (int index = 0; index < SIGNATURE.length; index++) {
            if (header[index] != SIGNATURE[index]) {
                throw new CorruptObjectException("the push does not hold a pack");
            }
        }
        int version = readInt(header, SIGNATURE.length);
        if (version < FIRST_VERSION || version > MAX_VERSION) {
            throw new CorruptObjectException("the pack version is not supported");
        }
        int count = readInt(header, SIGNATURE.length + Integer.BYTES);
        if (count < 0) {
            throw new CorruptObjectException("the pack declares an impossible number of objects");
        }
        return count;
    }

    private static int readInt(byte[] bytes, int offset) {
        return java.nio.ByteBuffer.wrap(bytes, offset, Integer.BYTES).getInt();
    }

    private static void delete(Path folder) {
        try {
            FileUtils.delete(folder.toFile(), FileUtils.RECURSIVE | FileUtils.RETRY | FileUtils.SKIP_MISSING);
        } catch (IOException failure) {
            // The folder is in the spool directory, which the operator already sweeps; nothing else can be done here.
            log.warn("The temporary repository {} could not be deleted: {}", folder.getFileName(),
                    failure.getClass().getSimpleName());
        }
    }

    /** The pack is over the bounds of a template. */
    static final class PackOverBudgetException extends IOException {

        private static final long serialVersionUID = 1L;

        PackOverBudgetException(String message) {
            super(message);
        }
    }

    /** Sums what the commits and trees expand to and refuses the pack that goes over the budget. */
    private static final class BudgetChecker extends ObjectChecker {

        /** The most bytes allowed. */
        private final long limit;

        /** Bytes seen so far. */
        private long total;

        /** Whether the limit was passed. */
        private boolean over;

        BudgetChecker(long maxBytes) {
            this.limit = maxBytes;
        }

        @Override
        public void check(AnyObjectId id, int objType, byte[] raw) throws CorruptObjectException {
            total += raw.length;
            if (total > limit) {
                over = true;
                throw new CorruptObjectException(BUDGET_MESSAGE);
            }
        }

        boolean exceeded() {
            return over;
        }
    }

    /** Cancels the work when the time is up. */
    private static final class Deadline implements ProgressMonitor {

        /** {@link System#nanoTime()} after which the work is cancelled. */
        private final long deadline;

        Deadline(long nanos) {
            this.deadline = nanos;
        }

        @Override
        public void start(int totalTasks) {
            // Progress is not reported.
        }

        @Override
        public void beginTask(String title, int totalWork) {
            // Progress is not reported.
        }

        @Override
        public void update(int completed) {
            // Progress is not reported.
        }

        @Override
        public void endTask() {
            // Progress is not reported.
        }

        @Override
        public boolean isCancelled() {
            return System.nanoTime() > deadline;
        }

        @Override
        public void showDuration(boolean enabled) {
            // Durations are not reported.
        }
    }
}
