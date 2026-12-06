package ar.edu.utn.frc.tup.p4.workspace.validation.application;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationLimits;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Configuration of the static validation of professor templates, bound from {@code app.template-validation}.
 * The limits are conservative and aligned with what the platform already enforces: the review of a delivery reads
 * up to 100 files of 1 MiB, and the Sandbox bundle holds at most 500 entries.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.template-validation")
@SuppressWarnings("PMD.CommentSize")
public class TemplateValidationProperties {

    /** Default most files in one branch (the entry cap of the Sandbox bundle). */
    private static final int DEFAULT_MAX_FILES = 500;

    /** Default largest single file (the cap of a delivery review). */
    private static final long DEFAULT_MAX_FILE_BYTES = 1_048_576L;

    /** Default largest sum of the files of one branch. */
    private static final long DEFAULT_MAX_TOTAL_BYTES = 8_388_608L;

    /** Default deepest folder nesting. */
    private static final int DEFAULT_MAX_DEPTH = 20;

    /** Default longest path. */
    private static final int DEFAULT_MAX_PATH_LENGTH = 200;

    /** Default longest path segment. */
    private static final int DEFAULT_MAX_SEGMENT_LENGTH = 100;

    /** Default most files whose content is read. */
    private static final int DEFAULT_MAX_BLOB_READS = 300;

    /** Default largest file whose content is read. */
    private static final int DEFAULT_MAX_READ_BYTES = 262_144;

    /** Default time budget of one validation. */
    private static final long DEFAULT_TIME_BUDGET_MILLIS = 20_000L;

    /** Mode of the validation: {@code off}, {@code shadow} or {@code on}. */
    private ValidationMode mode = ValidationMode.SHADOW;

    /** Most files in one branch. */
    private int maxFiles = DEFAULT_MAX_FILES;

    /** Largest single file, in bytes. */
    private long maxFileBytes = DEFAULT_MAX_FILE_BYTES;

    /** Largest sum of the files of one branch, in bytes. */
    private long maxTotalBytes = DEFAULT_MAX_TOTAL_BYTES;

    /** Deepest folder nesting of a path. */
    private int maxDepth = DEFAULT_MAX_DEPTH;

    /** Longest path, in characters. */
    private int maxPathLength = DEFAULT_MAX_PATH_LENGTH;

    /** Longest path segment, in characters. */
    private int maxSegmentLength = DEFAULT_MAX_SEGMENT_LENGTH;

    /** Most files whose content the validation reads. */
    private int maxBlobReads = DEFAULT_MAX_BLOB_READS;

    /** Largest file whose content the validation reads, in bytes. */
    private int maxReadBytes = DEFAULT_MAX_READ_BYTES;

    /** Time budget of one validation, in milliseconds. */
    private long timeBudgetMillis = DEFAULT_TIME_BUDGET_MILLIS;

    /** Folders that are an ERROR when versioned. */
    private Set<String> errorDirectories = Set.of("node_modules", "target", "bin", "obj");

    /** Folders that are a WARN when versioned. */
    private Set<String> warnDirectories = Set.of("dist", ".angular", ".gradle", ".idea", ".vs");

    /** Severity that replaces the default of a composition rule, by rule code such as {@code CMP-006}. */
    private Map<String, DiagnosticSeverity> compositionSeverity = Map.of();

    /**
     * Builds the immutable bounds the rules receive.
     * @return the limits
     */
    public ValidationLimits limits() {
        return new ValidationLimits(maxFiles, maxFileBytes, maxTotalBytes, maxDepth, maxPathLength,
                maxSegmentLength, maxBlobReads, maxReadBytes, timeBudgetMillis, lower(errorDirectories),
                lower(warnDirectories));
    }

    private static Set<String> lower(Set<String> names) {
        return names.stream().map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }
}
