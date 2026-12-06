package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubArchiveClient;
import ar.edu.utn.frc.tup.p4.clients.GitHubArchiveClient.ArchiveVersion;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException;
import ar.edu.utn.frc.tup.p4.clients.GitHubToken;
import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.configs.GitHubArchiveProperties;
import ar.edu.utn.frc.tup.p4.configs.GitHubRepositoryProperties;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Copies the files of a private repository to the object storage, where the
 * viewer of a public one caches them. GitHub only gives them with the teacher's
 * token, which is used for this one download, so every file that can be shown
 * is stored now. Files too large to show are skipped, as in a public one.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class PrivateRepositoryCache {

    /** Downloads the archive of a commit. */
    private final GitHubArchiveClient archives;

    /** Object storage, where the files are kept. */
    private final ObjectStorageService storage;

    /** Largest file shown in the page. */
    private final long maxFileBytes;

    /** Most bytes kept per repository, so a zip cannot unpack into anything. */
    private final long maxKeptBytes;

    /** Files sent to the storage at the same time. */
    private final int uploads;

    /**
     * @param archiveClient downloads the archive of a commit
     * @param objectStorage object storage, where the files are kept
     * @param properties GitHub repository settings
     * @param archive download settings
     */
    public PrivateRepositoryCache(GitHubArchiveClient archiveClient, ObjectStorageService objectStorage,
                                  GitHubRepositoryProperties properties, GitHubArchiveProperties archive) {
        this.archives = archiveClient;
        this.storage = objectStorage;
        this.maxFileBytes = properties.maxFileBytes();
        this.maxKeptBytes = archive.maxBytes();
        this.uploads = archive.uploads();
    }

    /**
     * Stores the files of the saved tree that the page can show. A failure may
     * leave some of them stored; a new attempt overwrites them.
     *
     * @param snapshot the pinned version and the tree that will be saved
     * @param token the teacher's token
     */
    public void fill(RepositorySnapshot snapshot, GitHubToken token) {
        RepositoryVersion version = snapshot.version();
        Set<String> wanted = snapshot.entries().stream()
                .filter(entry -> !entry.directory())
                .filter(entry -> entry.size() == null || entry.size() <= maxFileBytes)
                .map(GitHubTree.Entry::path)
                .collect(Collectors.toSet());
        String prefix = RepositoryFiles.cachePrefix(version);
        List<Future<?>> stored = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(uploads)) {
            archives.read(new ArchiveVersion(version.owner(), version.name(), version.commitSha()), token,
                    zip -> unpack(zip, wanted, (path, bytes) ->
                            stored.add(pool.submit(() -> storage.put(prefix + path, bytes,
                                    RepositoryFiles.CACHED_TYPE)))));
            awaitAll(stored);
        }
    }

    // Each entry is named <repository>-<commit>/<path>; only the wanted paths are kept.
    private void unpack(InputStream archive, Set<String> wanted, FileSink sink) throws IOException {
        long kept = 0;
        try (ZipInputStream zip = new ZipInputStream(archive)) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                String name = entry.getName();
                String path = name.substring(name.indexOf('/') + 1);
                if (!entry.isDirectory() && wanted.contains(path)) {
                    byte[] bytes = zip.readNBytes((int) maxFileBytes + 1);
                    kept += bytes.length;
                    if (kept > maxKeptBytes) {
                        throw new GitHubRepositoryException(GitHubRepositoryException.Reason.TOO_LARGE);
                    }
                    if (bytes.length <= maxFileBytes) {
                        sink.accept(path, bytes);
                    }
                }
                entry = zip.getNextEntry();
            }
        }
    }

    // Waits for every upload; one that failed means the storage is not available.
    private static void awaitAll(List<Future<?>> stored) {
        try {
            for (Future<?> upload : stored) {
                upload.get();
            }
        } catch (ExecutionException failed) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "A file of the repository could not be stored; retry later.", failed);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while storing a repository", interrupted);
        }
    }

    /** Receives each file kept from the archive. */
    @FunctionalInterface
    private interface FileSink {

        /**
         * @param path path from the root of the repository
         * @param bytes the whole file
         */
        void accept(String path, byte[] bytes);
    }
}
