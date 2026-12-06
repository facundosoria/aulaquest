package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.BaseRevisionUnavailableException;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.InvalidSnapshotException;
import ar.edu.utn.frc.tup.p4.authoring.domain.RepositoryPathPolicy;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Draft snapshot validation helpers, separated from snapshot identity and hashing.
 */
final class AuthoringDraftValidator {

    /** Maximum files of a complete draft, matching the LLM input contract. */
    private static final int MAX_DRAFT_FILES = 100;

    /** Maximum aggregate draft content, matching the LLM input contract. */
    private static final long MAX_DRAFT_CONTENT_BYTES = 262_144L;

    /** Maximum draft path length, a bounded application policy. */
    private static final int MAX_DRAFT_PATH_LENGTH = 1_000;

    static void requireDraft(String baseRevision, List<WorkspaceFile> files,
            RepositoryPathPolicy policy, int maxFileBytes) {
        if (baseRevision == null || baseRevision.isBlank()) {
            throw new BaseRevisionUnavailableException("The challenge has no pinned template revision");
        }
        if (files == null) {
            throw new InvalidSnapshotException("The draft files are required");
        }
        if (files.size() > MAX_DRAFT_FILES) {
            throw new InvalidSnapshotException("The draft exceeds the maximum of " + MAX_DRAFT_FILES + " files");
        }
        Map<String, String> paths = new LinkedHashMap<>();
        long contentBytes = 0;
        for (WorkspaceFile file : files) {
            requireDraftFile(file, policy, paths, maxFileBytes);
            contentBytes += file.content().getBytes(StandardCharsets.UTF_8).length;
            if (contentBytes > MAX_DRAFT_CONTENT_BYTES) {
                throw new InvalidSnapshotException("The draft exceeds the maximum of "
                        + MAX_DRAFT_CONTENT_BYTES + " bytes of content");
            }
        }
        requireNoFileDirectoryCollision(paths);
    }

    private static void requireDraftFile(WorkspaceFile file, RepositoryPathPolicy policy,
            Map<String, String> paths, int maxFileBytes) {
        if (file == null || file.path() == null || !policy.isAllowed(file.path())) {
            throw new InvalidSnapshotException("The draft contains an invalid path: "
                    + (file == null ? null : file.path()));
        }
        if (file.path().length() > MAX_DRAFT_PATH_LENGTH) {
            throw new InvalidSnapshotException("The draft path exceeds the maximum of "
                    + MAX_DRAFT_PATH_LENGTH + " characters: " + file.path());
        }
        String normalized = file.path().toLowerCase(Locale.ROOT);
        if (paths.put(normalized, file.path()) != null) {
            throw new InvalidSnapshotException("The draft contains a duplicate path: " + file.path());
        }
        if (file.content() == null) {
            throw new InvalidSnapshotException("The draft file has no content: " + file.path());
        }
        if (file.content().getBytes(StandardCharsets.UTF_8).length > maxFileBytes) {
            throw new InvalidSnapshotException("The draft file exceeds the maximum of "
                    + maxFileBytes + " bytes: " + file.path());
        }
    }

    private static void requireNoFileDirectoryCollision(Map<String, String> paths) {
        for (String path : paths.values()) {
            for (int index = path.indexOf('/'); index >= 0; index = path.indexOf('/', index + 1)) {
                if (paths.containsKey(path.substring(0, index).toLowerCase(Locale.ROOT))) {
                    throw new InvalidSnapshotException("The draft contains a file-directory collision: " + path);
                }
            }
        }
    }
}
