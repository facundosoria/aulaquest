package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubRawClient;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException;
import ar.edu.utn.frc.tup.p4.configs.GitHubRepositoryProperties;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryEntry;
import ar.edu.utn.frc.tup.p4.entities.RepositoryEntryType;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepositoryEntryRepository;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriUtils;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Browses the saved tree of a GITHUB_REPO and reads its files. A folder comes
 * from the database; a file is read once from GitHub's raw host and cached in
 * the object storage under its commit, so later reads never reach GitHub. The
 * files of a private one were all stored when it was published. The caller
 * must have checked that the content can be read.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class RepositoryFiles {

    /** Logger; never receives file contents. */
    private static final Logger LOG = LoggerFactory.getLogger(RepositoryFiles.class);

    /** Storage folder that holds every cached repository file. */
    private static final String CACHE_ROOT = "repositories/";

    /** Type of the cached bytes; whether they are text is decided on read. */
    static final String CACHED_TYPE = "application/octet-stream";

    /** A README, with or without extension. */
    private static final Pattern README = Pattern.compile("readme(\\.[a-z0-9]+)?");

    /** Separator of path segments. */
    private static final String SLASH = "/";

    /** Folders first, then files, each group by name. */
    private static final Comparator<CourseContentRepositoryEntry> FOLDER_ORDER = Comparator
            .comparing((CourseContentRepositoryEntry entry) -> entry.getEntryType() != RepositoryEntryType.DIRECTORY)
            .thenComparing(entry -> name(entry).toLowerCase(Locale.ROOT));

    /** Persistence of the saved trees. */
    private final CourseContentRepositoryEntryRepository entries;

    /** Reads files from GitHub's raw host. */
    private final GitHubRawClient raw;

    /** Object storage, where read files are cached. */
    private final ObjectStorageService storage;

    /** Largest file shown in the page. */
    private final long maxFileBytes;

    /**
     * @param entryRepository persistence of the saved trees
     * @param rawClient reads files from GitHub's raw host
     * @param objectStorage object storage, where read files are cached
     * @param properties GitHub repository settings
     */
    public RepositoryFiles(CourseContentRepositoryEntryRepository entryRepository, GitHubRawClient rawClient,
                           ObjectStorageService objectStorage, GitHubRepositoryProperties properties) {
        this.entries = entryRepository;
        this.raw = rawClient;
        this.storage = objectStorage;
        this.maxFileBytes = properties.maxFileBytes();
    }

    /**
     * @param version a published version
     * @return the storage folder of its cached files, ending in a slash
     */
    static String cachePrefix(RepositoryVersion version) {
        return CACHE_ROOT + version.owner() + SLASH + version.name() + SLASH + version.commitSha() + SLASH;
    }

    /**
     * Lists one folder of the saved tree.
     *
     * @param content a readable GITHUB_REPO content
     * @param rawPath folder as the client sent it; blank for the root
     * @return the folder, with its README if it has one
     */
    public RepositoryFolder folder(CourseContent content, String rawPath) {
        String path = normalize(rawPath);
        if (!path.isEmpty()) {
            entries.findByCourseContentIdAndPath(content.getId(), path)
                    .filter(entry -> entry.getEntryType() == RepositoryEntryType.DIRECTORY)
                    .orElseThrow(RepositoryErrors::pathNotFound);
        }
        List<CourseContentRepositoryEntry> children = entries
                .findByCourseContentIdAndParentPathOrderByPathAsc(content.getId(), path).stream()
                .sorted(FOLDER_ORDER)
                .toList();
        String readme = children.stream()
                .filter(entry -> entry.getEntryType() == RepositoryEntryType.FILE)
                .filter(entry -> README.matcher(name(entry).toLowerCase(Locale.ROOT)).matches())
                .map(CourseContentRepositoryEntry::getPath)
                .findFirst().orElse(null);
        return new RepositoryFolder(path, readme, content.getRepository(), children);
    }

    /**
     * Reads one file of the saved tree.
     *
     * @param content a readable GITHUB_REPO content
     * @param rawPath file as the client sent it
     * @return its text, or why it is shown only on GitHub
     */
    public RepositoryFileView file(CourseContent content, String rawPath) {
        String path = normalize(rawPath);
        CourseContentRepositoryEntry entry = entries.findByCourseContentIdAndPath(content.getId(), path)
                .filter(found -> found.getEntryType() == RepositoryEntryType.FILE)
                .orElseThrow(RepositoryErrors::pathNotFound);
        RepositoryVersion version = content.getRepository();
        String htmlUrl = "https://github.com/" + version.owner() + SLASH + version.name() + "/blob/"
                + version.commitSha() + SLASH + UriUtils.encodePath(path, StandardCharsets.UTF_8);
        Long size = entry.getSizeBytes();
        if (size != null && size > maxFileBytes) {
            return new RepositoryFileView(path, size, null, RepositoryFileView.Reason.TOO_LARGE, htmlUrl);
        }
        byte[] bytes = load(version, path);
        if (bytes.length > maxFileBytes) {
            return new RepositoryFileView(path, (long) bytes.length, null,
                    RepositoryFileView.Reason.TOO_LARGE, htmlUrl);
        }
        String text = text(bytes);
        return new RepositoryFileView(path, (long) bytes.length, text,
                text == null ? RepositoryFileView.Reason.BINARY : null, htmlUrl);
    }

    // Only an optimization: with the storage down, GitHub is read directly. A
    // private repository can only be read from the storage.
    private byte[] load(RepositoryVersion version, String path) {
        String key = cachePrefix(version) + path;
        boolean cacheUp = true;
        try {
            Optional<byte[]> cached = storage.read(key);
            if (cached.isPresent()) {
                return cached.get();
            }
        } catch (ResponseStatusException unavailable) {
            if (version.isPrivate()) {
                throw unavailable;
            }
            LOG.warn("Repository file cache unavailable; reading GitHub directly");
            cacheUp = false;
        }
        if (version.isPrivate()) {
            throw RepositoryErrors.privateFileMissing();
        }
        byte[] bytes;
        try {
            bytes = raw.file(version.owner(), version.name(), version.commitSha(), path);
        } catch (GitHubRepositoryException failure) {
            throw RepositoryErrors.fromRawFile(failure);
        }
        if (cacheUp && bytes.length <= maxFileBytes) {
            try {
                storage.put(key, bytes, CACHED_TYPE);
            } catch (ResponseStatusException unavailable) {
                LOG.warn("Could not cache a repository file");
            }
        }
        return bytes;
    }

    // A NUL byte or an invalid UTF-8 sequence means the file is not text to show.
    private static String text(byte[] bytes) {
        for (byte value : bytes) {
            if (value == 0) {
                return null;
            }
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException notText) {
            return null;
        }
    }

    // Outer slashes are ignored; a path longer than any saved one cannot exist.
    private static String normalize(String rawPath) {
        String path = rawPath == null ? "" : rawPath.trim();
        while (path.startsWith(SLASH)) {
            path = path.substring(1);
        }
        while (path.endsWith(SLASH)) {
            path = path.substring(0, path.length() - 1);
        }
        if (path.length() > CourseContentRepositoryEntry.MAX_PATH_LENGTH) {
            throw RepositoryErrors.pathNotFound();
        }
        return path;
    }

    private static String name(CourseContentRepositoryEntry entry) {
        return entry.getPath().substring(entry.getPath().lastIndexOf('/') + 1);
    }
}
