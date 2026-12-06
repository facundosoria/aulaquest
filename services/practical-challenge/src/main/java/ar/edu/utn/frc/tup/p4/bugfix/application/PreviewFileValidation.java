package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftLayout;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.dtos.validation.SafeRelativePathValidator;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.springframework.http.HttpStatus;

import java.util.List;

/** Size, path and test-exclusion rules for the files of an editor preview. */
final class PreviewFileValidation {

    /** The project's relative-path rule, also enforced on the web request. */
    private static final SafeRelativePathValidator SAFE_PATHS = new SafeRelativePathValidator();

    /** Maximum number of source files retained in a preview. */
    private static final int MAX_FILES = 100;

    /** Maximum UTF-8 bytes retained in a preview. */
    private static final int MAX_SOURCE_BYTES = 512 * 1024;

    private PreviewFileValidation() {
    }

    static void validate(List<WorkspaceFile> files, PreviewTestSource source, boolean optionalPreview) {
        validate(DraftLayout.JAVA, files, source, optionalPreview);
    }

    static void validate(DraftLayout layout, List<WorkspaceFile> files, PreviewTestSource source,
            boolean optionalPreview) {
        if (files == null || files.isEmpty()) {
            throw new BugFixBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE, "Provide at least one source file");
        }
        if (optionalPreview && files.size() > MAX_FILES) {
            throw new BugFixBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_TOO_LARGE, "Preview accepts at most 100 files");
        }
        long bytes = 0;
        boolean hasSource = false;
        for (WorkspaceFile file : files) {
            checkFile(layout, file, source);
            bytes += file.content().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (optionalPreview && bytes > MAX_SOURCE_BYTES) {
                break;
            }
            hasSource |= layout.isSource(file.path().replace('\\', '/'));
        }
        if (optionalPreview && bytes > MAX_SOURCE_BYTES) {
            throw new BugFixBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_TOO_LARGE, "Preview must not exceed 512 KiB");
        }
        if (!hasSource) {
            throw new BugFixBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE,
                    "Preview requires " + layout.sourceLabel() + " source files");
        }
    }

    private static void checkFile(DraftLayout layout, WorkspaceFile file, PreviewTestSource source) {
        if (file == null || file.path() == null || file.content() == null || file.path().isBlank()) {
            throw new BugFixBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.VALIDATION_ERROR, "Preview files need a path and content");
        }
        String path = file.path().replace('\\', '/');
        boolean testsExcluded = source == PreviewTestSource.SAVED;
        if (!SAFE_PATHS.isValid(file.path(), null) || path.contains(":")) {
            throw new BugFixBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_WORKSPACE_PATH_INVALID, "Preview files must use safe paths");
        }
        if (testsExcluded && layout.isTestInput(path)) {
            throw new BugFixBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_TEST_SOURCE_MISPLACED, "Saved-test previews must exclude test files");
        }
    }
}
