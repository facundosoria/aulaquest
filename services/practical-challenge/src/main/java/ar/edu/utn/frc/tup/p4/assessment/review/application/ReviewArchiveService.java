package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewArchiveTooLargeException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewNotAvailableException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewArchiveJpaRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds the ZIP the desktop reviewer mode downloads from the frozen submission.
 *
 * <p>The archive contains the same safe files the review screen can list: inside the editor root,
 * without hidden tests, credentials or binaries. It is bounded before it leaves this class, and its
 * SHA-256 and size travel with it so the desktop refuses anything that does not match.</p>
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.GodClass"})
public class ReviewArchiveService {

    /** Largest archive the desktop reviewer mode accepts. */
    static final long MAX_ARCHIVE_BYTES = 64L * 1024L * 1024L;

    /** Version of the archive policy: bump it when the allowlist or the sanitizer changes. */
    static final int ARCHIVE_POLICY_VERSION = 3;

    /**
     * Hidden files that travel because a build needs them and they carry no credentials. Every other
     * hidden file or folder stays out, except the {@code .mvn} wrapper folder.
     */
    static final Set<String> ALLOWED_DOTFILES = Set.of(
            ".npmrc", ".nvmrc", ".babelrc", ".editorconfig", ".gitattributes", ".dockerignore");

    /** Frozen submission metadata, used to authorize the teacher. */
    private final AttemptSubmissionQueryService submissions;

    /** Attempts, to load the challenge the workspace reader needs. */
    private final AttemptJpaRepository attempts;

    /** Workspace reader; absent where no Git provider is configured. */
    private final ObjectProvider<WorkspaceService> workspace;

    /** Archives of earlier review codes, reused when the frozen commit and the policy match. */
    private final ReviewArchiveJpaRepository archives;

    /**
     * Creates the service.
     * @param submissionReads frozen submission reads
     * @param attemptRepository attempts
     * @param workspaceReader workspace reader
     * @param archiveRepository stored archives
     */
    public ReviewArchiveService(AttemptSubmissionQueryService submissionReads, AttemptJpaRepository attemptRepository,
            ObjectProvider<WorkspaceService> workspaceReader, ReviewArchiveJpaRepository archiveRepository) {
        this.submissions = submissionReads;
        this.attempts = attemptRepository;
        this.workspace = workspaceReader;
        this.archives = archiveRepository;
    }

    /**
     * Confirms that the teacher may read the frozen submission. Public review requests carry no
     * tenant headers, so the assignment is checked from the review session.
     * @param attemptId the attempt
     * @param teacherId the teacher of the review session
     */
    public void requireReviewAccess(String attemptId, String teacherId) {
        submissions.metadataForReview(attemptId, teacherId);
    }

    /**
     * Returns the archive of an earlier review code for the same frozen submission and policy, so a
     * second code does not read Git again. The bytes are the verified ones: the desktop still
     * checks the SHA-256 and the size it receives.
     * @param attemptId the attempt
     * @param submittedSha the frozen commit
     * @return the stored archive, when one was already built
     */
    @Transactional(readOnly = true)
    public Optional<Archive> reusableArchive(String attemptId, String submittedSha) {
        if (attemptId == null || submittedSha == null || submittedSha.isBlank()) {
            return Optional.empty();
        }
        return archives.findFirstByAttemptIdAndSubmittedShaAndPolicyVersionOrderByCreatedAtDesc(
                        attemptId, submittedSha, ARCHIVE_POLICY_VERSION)
                .map(stored -> new Archive(stored.getArchive(), stored.getSha256(), stored.getByteLength(),
                        stored.getReviewId()));
    }

    /**
     * Builds the archive of an attempt for a teacher.
     * @param attemptId the attempt
     * @param teacherId the teacher who issued the review code
     * @return the ZIP with its SHA-256 and size
     */
    public Archive build(String attemptId, String teacherId) {
        // The exchange validated the signed ticket; this read keeps the teaching-assignment check
        // without the request-scoped tenant guard, which a public request does not carry.
        submissions.metadataForReview(attemptId, teacherId);
        WorkspaceService reader = workspace.getIfAvailable();
        AttemptEntity attempt = attempts.findByIdWithEvaluationContext(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (reader == null) {
            throw new ReviewNotAvailableException("The review workspace is not available.");
        }
        List<WorkspaceFile> files = reader.getFrozenSubmissionFiles(attempt).stream()
                .filter(file -> isArchivePath(file.path()))
                .map(file -> new WorkspaceFile(file.path(), archiveContent(file.path(), file.content())))
                // A binary cannot travel as UTF-8 text: `zip` re-encodes it and the desktop would
                // receive a corrupted jar or icon. The review reads source, not build artifacts.
                .filter(file -> file.content() != null && isText(file.content()))
                .toList();
        if (files.isEmpty()) {
            throw new ReviewNotAvailableException("The frozen submission has no file to review.");
        }
        long contentBytes = files.stream()
                .mapToLong(file -> file.content().getBytes(StandardCharsets.UTF_8).length)
                .sum();
        if (contentBytes > MAX_ARCHIVE_BYTES) {
            throw new ReviewArchiveTooLargeException();
        }
        byte[] bytes = zip(files);
        if (bytes.length > MAX_ARCHIVE_BYTES) {
            throw new ReviewArchiveTooLargeException();
        }
        return new Archive(bytes, sha256(bytes), bytes.length, null);
    }

    /**
     * Keeps the files a build needs and drops the ones that may carry a secret or the repository
     * metadata. The workspace reader already removed hidden tests; this adds the archive policy:
     * {@code .mvn} is kept because the Maven wrapper needs it, the known build dotfiles travel so a
     * submission builds the same way it did for the student, and every other hidden folder,
     * {@code .env} file, key, secret or credential is left out.
     * @param path repository-relative path
     * @return true when the path may travel in the archive
     */
    static boolean isArchivePath(String path) {
        String normalized = path.replace('\\', '/').toLowerCase(java.util.Locale.ROOT);
        if (normalized.startsWith(".git/") || normalized.contains("/.git/")
                || normalized.startsWith(".env") || normalized.contains("/.env")) {
            return false;
        }
        String name = normalized.substring(normalized.lastIndexOf('/') + 1);
        // Exact secret-bearing names and key formats, never a substring: `CredentialService.java`
        // and `SecretController.java` are source files the project needs to compile.
        if (name.endsWith(".pem") || name.endsWith(".key") || name.endsWith(".p12")
                || name.endsWith(".pfx") || name.endsWith(".jks") || name.endsWith(".keystore")
                || "id_rsa".equals(name) || "id_dsa".equals(name) || "id_ecdsa".equals(name)
                || "id_ed25519".equals(name)
                || name.matches("(?:credentials|secrets)(?:\\.[a-z0-9]+)?")
                || name.matches("application[-_]secrets?(?:\\.[a-z0-9]+)?")
                || name.matches("service[-_]account(?:[-_][a-z0-9]+)?\\.json")) {
            return false;
        }
        String[] segments = normalized.split("/");
        for (int index = 0; index < segments.length - 1; index++) {
            if (segments[index].startsWith(".") && !".mvn".equals(segments[index])) {
                return false;
            }
        }
        String file = segments[segments.length - 1];
        return !file.startsWith(".") || ALLOWED_DOTFILES.contains(file);
    }

    /**
     * Removes the lines of an {@code .npmrc} that carry credentials, so a registry token never
     * travels to the teacher's machine. Everything else (registry, flags, comments) is kept byte for
     * byte, and a file left with nothing to say is dropped.
     * @param path repository-relative path
     * @param content file content
     * @return the content that may travel, or {@code null} when nothing is left
     */
    static String archiveContent(String path, String content) {
        if (!path.replace('\\', '/').toLowerCase(java.util.Locale.ROOT).endsWith(".npmrc")) {
            return content;
        }
        List<String> kept = new ArrayList<>();
        boolean saysSomething = false;
        for (String line : content.split("\\R", -1)) {
            if (carriesCredentials(line)) {
                continue;
            }
            kept.add(line);
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith(";")) {
                saysSomething = true;
            }
        }
        return saysSomething ? String.join("\n", kept) : null;
    }

    private static boolean carriesCredentials(String line) {
        String normalized = line.toLowerCase(java.util.Locale.ROOT);
        return normalized.contains("_authtoken")
                || normalized.contains("_auth")
                || normalized.contains("_password")
                || normalized.contains("authorization")
                || normalized.startsWith("token=");
    }

    private static boolean isText(String content) {
        return content.indexOf('\0') < 0 && content.indexOf('\uFFFD') < 0;
    }

    private static byte[] zip(List<WorkspaceFile> files) {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
                for (WorkspaceFile file : files) {
                    ZipEntry entry = new ZipEntry(file.path());
                    zip.putNextEntry(entry);
                    zip.write(file.content().getBytes(StandardCharsets.UTF_8));
                    zip.closeEntry();
                }
            }
            return output.toByteArray();
        } catch (IOException failure) {
            throw new ReviewNotAvailableException("The frozen submission could not be packed.", failure);
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }

    /**
     * A verified archive ready to be stored or downloaded.
     * @param bytes the ZIP
     * @param sha256 SHA-256 of the ZIP, hex encoded
     * @param byteLength number of bytes of the ZIP
     * @param sourceReviewId session that owns the stored ZIP, or null when this archive was built
     */
    public record Archive(byte[] bytes, String sha256, long byteLength, UUID sourceReviewId) {

        /**
         * Builds an archive that stores its own ZIP.
         * @param zip the ZIP
         * @param zipSha256 SHA-256 of the ZIP
         * @param zipLength number of bytes of the ZIP
         */
        public Archive(byte[] zip, String zipSha256, long zipLength) {
            this(zip, zipSha256, zipLength, null);
        }
    }
}
