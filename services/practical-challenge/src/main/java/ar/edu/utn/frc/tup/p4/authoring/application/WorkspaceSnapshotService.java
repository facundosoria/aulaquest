package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.domain.RepositoryPathPolicy;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringProperties;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.TemplateFilesRead;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Snapshot of a challenge template and its canonical manifest hash.
 * It is read at the pinned revision and sorted by UTF-8 path bytes.
 */
@Service
public final class WorkspaceSnapshotService {

    /** JSON key of a manifest entry path. */
    private static final String PATH = "path";

    /** JSON key of a manifest entry content. */
    private static final String CONTENT = "content";

    /** JSON key of a manifest entry hash. */
    private static final String SHA_256_FIELD = "sha256";

    /** Hash algorithm required by the contract. */
    private static final String SHA_256 = "SHA-256";

    /** Manifest order: unsigned UTF-8 path bytes. */
    private static final Comparator<SnapshotFile> PATH_ORDER = (left, right) -> Arrays.compareUnsigned(
            left.path().getBytes(StandardCharsets.UTF_8), right.path().getBytes(StandardCharsets.UTF_8));

    /** Canonical compact JSON writer, with no ASCII-only escaping. */
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Source of the professor template read. */
    private final ChallengeProvisioningService provisioning;

    /** Service configuration with the path policy. */
    private final AuthoringProperties properties;

    /**
     * Creates the service.
     * @param challengeProvisioning source of the challenge template files
     * @param authoringProperties service configuration with the path policy
     */
    public WorkspaceSnapshotService(ChallengeProvisioningService challengeProvisioning,
            AuthoringProperties authoringProperties) {
        this.provisioning = challengeProvisioning;
        this.properties = authoringProperties;
    }

    /**
     * Builds the snapshot of the challenge template at its pinned revision.
     * @param challenge the challenge whose template is read
     * @param teacherId the professor who owns the challenge
     * @return the snapshot, its canonical manifest and hash
     * @throws BaseRevisionUnavailableException when no revision is pinned
     * @throws InvalidSnapshotException when a file cannot be snapshotted
     */
    public WorkspaceSnapshot snapshotFor(PracticalChallengeEntity challenge, String teacherId) {
        String baseRevision = challenge.getVersionCommitSha();
        if (baseRevision == null || baseRevision.isBlank()) {
            throw new BaseRevisionUnavailableException("The challenge has no pinned template revision");
        }
        TemplateFilesRead read = provisioning.professorTemplateFiles(challenge.getId(), teacherId, baseRevision);
        return of(baseRevision, read.files());
    }

    /**
     * Builds the snapshot of a complete unsaved draft without reading the
     * template or writing Git.
     * @param baseRevision the persisted challenge revision
     * @param files the complete draft files
     * @return the snapshot, its canonical manifest and hash
     * @throws InvalidSnapshotException when the draft violates a path or size rule
     */
    public WorkspaceSnapshot draftSnapshot(String baseRevision, List<WorkspaceFile> files) {
        AuthoringDraftSnapshotSupport.requireDraft(baseRevision, files,
                properties.getRepositoryPathPolicy(), properties.getMaxDraftFileBytes());
        return of(baseRevision, files);
    }

    /**
     * Builds a snapshot from files already read, in the canonical order.
     * @param baseRevision the pinned template revision
     * @param files the template files
     * @return the snapshot, its canonical manifest and hash
     */
    WorkspaceSnapshot of(String baseRevision, List<WorkspaceFile> files) {
        if (files == null) {
            throw new InvalidSnapshotException("The template files are required");
        }
        RepositoryPathPolicy policy = properties.getRepositoryPathPolicy();
        List<SnapshotFile> snapshotFiles = new ArrayList<>(files.size());
        Set<String> paths = new HashSet<>();
        for (WorkspaceFile file : files) {
            requireSnapshotFile(file, policy, paths);
            snapshotFiles.add(new SnapshotFile(file.path(), file.content(), sha256(file.content())));
        }
        snapshotFiles.sort(PATH_ORDER);
        String manifestJson = manifestOf(snapshotFiles);
        return new WorkspaceSnapshot(baseRevision, sha256(manifestJson), manifestJson, snapshotFiles);
    }

    private static void requireSnapshotFile(WorkspaceFile file, RepositoryPathPolicy policy, Set<String> paths) {
        if (file == null || !policy.isAllowed(file.path())) {
            throw new InvalidSnapshotException("The template contains an invalid path: "
                    + (file == null ? null : file.path()));
        }
        if (file.content() == null) {
            throw new InvalidSnapshotException("The template file has no content: " + file.path());
        }
        if (!paths.add(file.path())) {
            throw new InvalidSnapshotException("The template contains a duplicate path: " + file.path());
        }
    }

    /**
     * Serializes the manifest as compact JSON.
     * Entries carry path, content and sha256.
     * @param files the snapshot files sorted by path
     * @return the canonical compact JSON manifest
     */
    private static String manifestOf(List<SnapshotFile> files) {
        List<Map<String, String>> manifest = files.stream().map(WorkspaceSnapshotService::manifestEntry).toList();
        try {
            return JSON.writeValueAsString(manifest);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("The snapshot manifest cannot be serialised", failure);
        }
    }

    private static Map<String, String> manifestEntry(SnapshotFile file) {
        Map<String, String> entry = new LinkedHashMap<>();
        entry.put(PATH, file.path());
        entry.put(CONTENT, file.content());
        entry.put(SHA_256_FIELD, file.sha256());
        return entry;
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance(SHA_256);
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", missing);
        }
    }

    /**
     * Snapshot of a challenge template, its canonical manifest and its hash.
     * @param baseRevision the pinned template revision
     * @param sha256 the canonical manifest hash
     * @param manifestJson the canonical manifest JSON
     * @param files the snapshot files sorted by path
     */
    public record WorkspaceSnapshot(String baseRevision, String sha256, String manifestJson,
            List<SnapshotFile> files) {

        /**
         * Copies the files so the snapshot cannot be mutated through the list.
         */
        public WorkspaceSnapshot {
            files = List.copyOf(files);
        }

        /**
         * Returns the exact UTF-8 bytes the snapshot hash is computed over.
         * @return a fresh copy of the canonical manifest bytes
         */
        public byte[] manifestBytes() {
            return manifestJson.getBytes(StandardCharsets.UTF_8);
        }
    }

    /**
     * One file of a workspace snapshot.
     * @param path normalized repository relative path
     * @param content the file content
     * @param sha256 the canonical content hash
     */
    public record SnapshotFile(
            @JsonProperty("path") String path,
            @JsonProperty("content") String content,
            @JsonProperty("sha256") String sha256) {
    }

    /**
     * Thrown when the challenge has no pinned template revision.
     */
    public static final class BaseRevisionUnavailableException extends RuntimeException {

        /** Serial version identifier. */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the exception with a message.
         * @param message a message that never contains secrets
         */
        public BaseRevisionUnavailableException(String message) {
            super(message);
        }
    }

    /**
     * Thrown when the template files cannot build a valid snapshot.
     */
    public static final class InvalidSnapshotException extends RuntimeException {

        /** Serial version identifier. */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the exception with a message.
         * @param message a message that never contains file contents or secrets
         */
        public InvalidSnapshotException(String message) {
            super(message);
        }
    }
}
