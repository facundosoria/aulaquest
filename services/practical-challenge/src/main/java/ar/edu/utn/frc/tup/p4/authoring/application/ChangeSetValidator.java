package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSetOperation;
import ar.edu.utn.frc.tup.p4.authoring.domain.RepositoryPathPolicy;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringProperties;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Validates a change set received from the LLM against the persisted request,
 * the snapshot that was sent and the repository path and size limits. The
 * service re-applies every rule here instead of trusting the LLM.
 */
@Component
public final class ChangeSetValidator {

    /** Only this change set schema version is understood. */
    private static final int SUPPORTED_SCHEMA_VERSION = 1;

    /** Message of a missing change set. */
    private static final String MISSING_CHANGE_SET = "The change set is required";

    /** Message of a missing expected context. */
    private static final String MISSING_EXPECTED = "The expected change set context is required";

    /** Strict parser: unknown fields and trailing text are rejected. */
    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true)
            .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, true)
            .configure(DeserializationFeature.ACCEPT_FLOAT_AS_INT, false)
            .configure(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS, true)
            .configure(MapperFeature.ALLOW_COERCION_OF_SCALARS, false)
            .configure(JsonParser.Feature.STRICT_DUPLICATE_DETECTION, true);

    /** Service configuration with the path policy and size limit. */
    private final AuthoringProperties properties;

    /**
     * Creates the validator.
     * @param authoringProperties configuration with path and size limits
     */
    public ChangeSetValidator(AuthoringProperties authoringProperties) {
        this.properties = authoringProperties;
    }

    /**
     * Parses a raw change set as plain schema v1 JSON.
     * @param raw the body returned by the LLM
     * @return the parsed change set
     * @throws InvalidChangeSetException when the body is not plain JSON
     */
    public ChangeSet parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidChangeSetException("The change set is empty");
        }
        String trimmed = raw.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            throw new InvalidChangeSetException("The change set is not a plain JSON object");
        }
        try {
            ChangeSet changeSet = JSON.readValue(trimmed, ChangeSet.class);
            if (changeSet == null) {
                throw new InvalidChangeSetException("The change set is empty");
            }
            return changeSet;
        } catch (JsonProcessingException | NullPointerException malformed) {
            throw new InvalidChangeSetException("The change set is not valid schema v1 JSON", malformed);
        }
    }

    /**
     * Parses and validates a raw change set.
     * @param raw the body returned by the LLM
     * @param expected request and sent snapshot
     * @return the validated change set
     * @throws InvalidChangeSetException when any rule is violated
     */
    public ChangeSet validate(String raw, ExpectedChangeSet expected) {
        return validate(parse(raw), expected);
    }

    /**
     * Validates an already parsed change set.
     * @param changeSet the proposed change set
     * @param expected request and sent snapshot
     * @return the same change set when every rule passes
     * @throws InvalidChangeSetException when any rule is violated
     */
    public ChangeSet validate(ChangeSet changeSet, ExpectedChangeSet expected) {
        if (changeSet == null) {
            throw new InvalidChangeSetException(MISSING_CHANGE_SET);
        }
        if (expected == null) {
            throw new InvalidChangeSetException(MISSING_EXPECTED);
        }
        requireSchemaVersion(changeSet);
        requireMatch("request_id", expected.requestId(), changeSet.requestId());
        requireMatch("course_cohort_id", expected.courseCohortId(), changeSet.courseCohortId());
        requireMatch("challenge_id", expected.challengeId(), changeSet.challengeId());
        requireMatch("base_revision", expected.baseRevision(), changeSet.baseRevision());
        requireMatch("snapshot_sha256", expected.snapshotSha256(), changeSet.snapshotSha256());
        new OperationRules(properties).validate(changeSet.operations(), snapshotOf(expected));
        return changeSet;
    }

    private static void requireSchemaVersion(ChangeSet changeSet) {
        if (changeSet.schemaVersion() != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidChangeSetException("Unsupported schema version: " + changeSet.schemaVersion());
        }
    }

    private static void requireMatch(String field, String expected, String actual) {
        if (expected == null || expected.isBlank() || actual == null || actual.isBlank()
                || !Objects.equals(expected, actual)) {
            throw new InvalidChangeSetException("The " + field + " does not match the request");
        }
    }

    private static Map<String, SnapshotFile> snapshotOf(ExpectedChangeSet expected) {
        Map<String, SnapshotFile> snapshot = new HashMap<>();
        for (SnapshotFile file : expected.snapshot()) {
            if (file == null || file.path() == null || file.sha256() == null
                    || snapshot.put(file.path(), file) != null) {
                throw new InvalidChangeSetException("The persisted snapshot is not valid");
            }
        }
        return snapshot;
    }

    /**
     * @param requestId the persisted request id
     * @param courseCohortId the persisted cohort id
     * @param challengeId the persisted challenge id
     * @param baseRevision the pinned challenge revision
     * @param snapshotSha256 the canonical snapshot hash
     * @param snapshot the snapshot sent to the LLM
     */
    public record ExpectedChangeSet(String requestId, String courseCohortId, String challengeId,
            String baseRevision, String snapshotSha256, List<SnapshotFile> snapshot) {

        /**
         * Copies the snapshot.
         */
        public ExpectedChangeSet {
            snapshot = immutable(snapshot);
        }

        private static List<SnapshotFile> immutable(List<SnapshotFile> snapshot) {
            return snapshot == null ? List.of() : List.copyOf(snapshot);
        }
    }

    /**
     * Rules applied to the operations of a change set: paths, snapshot relation
     * and per-file size.
     */
    private static final class OperationRules {

        /** Service configuration with the path policy and size limit. */
        private final AuthoringProperties properties;

        /**
         * Creates the rules.
         * @param authoringProperties configuration with path and size limits
         */
        private OperationRules(AuthoringProperties authoringProperties) {
            this.properties = authoringProperties;
        }

        private void validate(List<ChangeSetOperation> operations, Map<String, SnapshotFile> snapshot) {
            if (operations == null || operations.isEmpty()) {
                throw new InvalidChangeSetException("The change set carries no operations");
            }
            Set<String> paths = new HashSet<>();
            for (ChangeSetOperation operation : operations) {
                requireOperation(operation, snapshot, paths);
            }
        }

        private void requireOperation(ChangeSetOperation operation, Map<String, SnapshotFile> snapshot,
                Set<String> paths) {
            if (operation == null) {
                throw new InvalidChangeSetException("The change set contains a null operation");
            }
            RepositoryPathPolicy policy = properties.getRepositoryPathPolicy();
            if (policy == null || !policy.isAllowed(operation.path())) {
                throw new InvalidChangeSetException("The path is not allowed: " + operation.path());
            }
            if (!paths.add(operation.path())) {
                throw new InvalidChangeSetException("Duplicate path: " + operation.path());
            }
            if (operation.operation() == null) {
                throw new InvalidChangeSetException("The operation kind is required: " + operation.path());
            }
            SnapshotFile before = snapshot.get(operation.path());
            switch (operation.operation()) {
                case CREATE -> requireCreate(operation, before);
                case MODIFY -> requireModify(operation, before);
                case DELETE -> requireDelete(operation, before);
                default -> throw new InvalidChangeSetException("Unsupported operation: " + operation.operation());
            }
            requireSize(operation);
        }

        private static void requireCreate(ChangeSetOperation operation, SnapshotFile before) {
            if (operation.beforeSha256() != null) {
                throw new InvalidChangeSetException("CREATE must not carry before_sha256: " + operation.path());
            }
            if (operation.afterContent() == null || operation.afterContent().isEmpty()) {
                throw new InvalidChangeSetException("CREATE requires after_content: " + operation.path());
            }
            if (before != null) {
                throw new InvalidChangeSetException("CREATE cannot target a snapshot file: " + operation.path());
            }
        }

        private static void requireModify(ChangeSetOperation operation, SnapshotFile before) {
            requireSnapshotTarget(operation, before, "MODIFY");
            if (operation.afterContent() == null) {
                throw new InvalidChangeSetException("MODIFY requires after_content: " + operation.path());
            }
        }

        private static void requireDelete(ChangeSetOperation operation, SnapshotFile before) {
            requireSnapshotTarget(operation, before, "DELETE");
            if (operation.afterContent() != null) {
                throw new InvalidChangeSetException("DELETE must not carry after_content: " + operation.path());
            }
        }

        private static void requireSnapshotTarget(ChangeSetOperation operation, SnapshotFile before, String kind) {
            if (before == null) {
                throw new InvalidChangeSetException(kind + " must target a snapshot file: " + operation.path());
            }
            String hash = operation.beforeSha256();
            if (hash == null || hash.isBlank() || !hash.equals(before.sha256())) {
                throw new InvalidChangeSetException(kind + " before_sha256 does not match the snapshot: "
                        + operation.path());
            }
        }

        private void requireSize(ChangeSetOperation operation) {
            String content = operation.afterContent();
            if (content != null && content.getBytes(StandardCharsets.UTF_8).length > properties.getMaxFileBytes()) {
                throw new InvalidChangeSetException("The file exceeds max-file-bytes: " + operation.path());
            }
        }
    }

    /**
     * Thrown when a change set violates the contract or the service limits.
     */
    public static final class InvalidChangeSetException extends RuntimeException {

        /** Serial version identifier. */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the exception with a message.
         * @param message a message that never contains file contents or secrets
         */
        public InvalidChangeSetException(String message) {
            super(message);
        }

        /**
         * Creates the exception with a message and its cause.
         * @param message a message that never contains file contents or secrets
         * @param cause the underlying parse failure
         */
        public InvalidChangeSetException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
