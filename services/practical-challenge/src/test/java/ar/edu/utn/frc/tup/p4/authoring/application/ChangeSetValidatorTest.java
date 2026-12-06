package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.application.ChangeSetValidator.ExpectedChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.application.ChangeSetValidator.InvalidChangeSetException;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSetOperation;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSetOperation.Operation;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringProperties;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChangeSetValidatorTest {

    private static final String REQUEST_ID = "11111111-1111-1111-1111-111111111111";
    private static final String COHORT_ID = "22222222-2222-2222-2222-222222222222";
    private static final String CHALLENGE_ID = "33333333-3333-3333-3333-333333333333";
    private static final String BASE_REVISION = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String SNAPSHOT_SHA = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    private static final String BEFORE_SHA = "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc";
    private static final String POM = "pom.xml";
    private static final String OBSOLETE = "obsolete.txt";
    private static final String NEW_TEST = "src/test/java/ar/edu/utn/MainHiddenTest.java";

    private final ChangeSetValidator validator = new ChangeSetValidator(new AuthoringProperties());

    @Test
    void acceptsValidCreateModifyAndDeleteOperationsIncludingPom() {
        ChangeSet changeSet = changeSet(
                operation(Operation.CREATE, NEW_TEST, null, "class T {}"),
                operation(Operation.MODIFY, POM, BEFORE_SHA, "<project/>"),
                operation(Operation.DELETE, OBSOLETE, BEFORE_SHA, null));

        assertThatCode(() -> validator.validate(changeSet, expected())).doesNotThrowAnyException();
    }

    @Test
    void parsesStrictSnakeCaseJson() {
        ChangeSet changeSet = validator.parse(validJson());

        assertThat(changeSet.requestId()).isEqualTo(REQUEST_ID);
        assertThat(changeSet.operations()).hasSize(1);
        assertThat(changeSet.operations().get(0).operation()).isEqualTo(Operation.CREATE);
        assertThatCode(() -> validator.validate(changeSet, expected())).doesNotThrowAnyException();
    }

    @Test
    void rejectsMarkdownUnknownFieldsTrailingTextAndUnknownOperations() {
        assertInvalidRaw("```json\n" + validJson() + "\n```");
        assertInvalidRaw(validJson().replace("\"summary\"", "\"unknown\": true, \"summary\""));
        assertInvalidRaw(validJson() + " trailing");
        assertInvalidRaw(validJson().replace("\"CREATE\"", "\"RENAME\""));
    }

    @Test
    void acceptsFencesInsideAJsonStringButRejectsThemOutside() {
        String internalFence = validJson().replace("\"after_content\": \"class T {}\"",
                "\"after_content\": \"```java\\nclass T {}\\n```\"");

        ChangeSet parsed = validator.parse(internalFence);

        assertThat(parsed.operations().get(0).afterContent()).contains("```java");
        assertInvalidRaw("```json\n" + validJson() + "\n```");
    }

    @Test
    void rejectsNumericSchemaVersionsAndStringCoercion() {
        assertInvalidRaw(validJson().replace("\"schema_version\": 1", "\"schema_version\": 1.5"));
        assertInvalidRaw(validJson().replace("\"schema_version\": 1", "\"schema_version\": \"1\""));
    }

    @Test
    void rejectsNumericOperationValuesAndDuplicateFields() {
        assertInvalidRaw(validJson().replace("\"operation\": \"CREATE\"", "\"operation\": 0"));
        assertInvalidRaw(validJson().replace("\"summary\": \"Adds validation.\"",
                "\"summary\": \"Adds validation.\", \"summary\": \"Again.\""));
    }

    @Test
    void rejectsNullOperationsAndMissingIdentifiers() {
        assertInvalidRaw(validJson().replaceAll("(?s)\"operations\": \\[.*\\]", "\"operations\": null"));
        assertInvalidRaw(validJson().replace("\"request_id\": \"" + REQUEST_ID + "\"", "\"request_id\": null"));
        assertInvalidRaw(validJson().replace("\"snapshot_sha256\": \"" + SNAPSHOT_SHA + "\"",
                "\"snapshot_sha256\": null"));
    }

    @Test
    void rejectsAnUnsupportedSchemaVersion() {
        ChangeSet changeSet = changeSet(1, REQUEST_ID, COHORT_ID, CHALLENGE_ID, BASE_REVISION, SNAPSHOT_SHA,
                List.of());

        assertThatThrownBy(() -> validator.validate(changeSet, expected()))
                .isInstanceOf(InvalidChangeSetException.class);
    }

    @Test
    void rejectsAContextThatDoesNotMatchTheRequest() {
        assertContextRejected(changeSet(1, "other", COHORT_ID, CHALLENGE_ID, BASE_REVISION, SNAPSHOT_SHA,
                List.of()));
        assertContextRejected(changeSet(1, REQUEST_ID, "other", CHALLENGE_ID, BASE_REVISION, SNAPSHOT_SHA,
                List.of()));
        assertContextRejected(changeSet(1, REQUEST_ID, COHORT_ID, "other", BASE_REVISION, SNAPSHOT_SHA,
                List.of()));
        assertContextRejected(changeSet(1, REQUEST_ID, COHORT_ID, CHALLENGE_ID, "other", SNAPSHOT_SHA,
                List.of()));
        assertContextRejected(changeSet(1, REQUEST_ID, COHORT_ID, CHALLENGE_ID, BASE_REVISION, "other",
                List.of()));
    }

    @Test
    void rejectsInvalidCreateOperations() {
        assertOperationRejected(operation(Operation.CREATE, NEW_TEST, BEFORE_SHA, "content"));
        assertOperationRejected(operation(Operation.CREATE, NEW_TEST, null, null));
        assertOperationRejected(operation(Operation.CREATE, NEW_TEST, null, ""));
        assertOperationRejected(operation(Operation.CREATE, POM, null, "content"));
    }

    @Test
    void rejectsInvalidModifyOperations() {
        assertOperationRejected(operation(Operation.MODIFY, POM, null, "content"));
        assertOperationRejected(operation(Operation.MODIFY, POM, " ", "content"));
        assertOperationRejected(operation(Operation.MODIFY, POM, BEFORE_SHA, null));
        assertOperationRejected(operation(Operation.MODIFY, "missing.txt", BEFORE_SHA, "content"));
        assertOperationRejected(operation(Operation.MODIFY, POM, "wrong", "content"));
    }

    @Test
    void rejectsInvalidDeleteOperations() {
        assertOperationRejected(operation(Operation.DELETE, OBSOLETE, null, null));
        assertOperationRejected(operation(Operation.DELETE, OBSOLETE, BEFORE_SHA, "content"));
        assertOperationRejected(operation(Operation.DELETE, "missing.txt", BEFORE_SHA, null));
        assertOperationRejected(operation(Operation.DELETE, OBSOLETE, "wrong", null));
    }

    @Test
    void rejectsAnOperationWithoutKind() {
        assertOperationRejected(new ChangeSetOperation(null, POM, BEFORE_SHA, "<project/>"));
    }

    @Test
    void rejectsInvalidPaths() {
        assertOperationRejected(operation(Operation.CREATE, ".git/config", null, "content"));
        assertOperationRejected(operation(Operation.CREATE, "../outside.txt", null, "content"));
        assertOperationRejected(operation(Operation.CREATE, "/absolute.txt", null, "content"));
        assertOperationRejected(operation(Operation.CREATE, "", null, "content"));
    }

    @Test
    void rejectsDuplicatePaths() {
        ChangeSet changeSet = changeSet(
                operation(Operation.MODIFY, POM, BEFORE_SHA, "a"),
                operation(Operation.MODIFY, POM, BEFORE_SHA, "b"));

        assertThatThrownBy(() -> validator.validate(changeSet, expected()))
                .isInstanceOf(InvalidChangeSetException.class)
                .hasMessageContaining("Duplicate path");
    }

    @Test
    void rejectsAFileLargerThanMaxFileBytes() {
        AuthoringProperties properties = new AuthoringProperties();
        properties.setMaxFileBytes(4);
        ChangeSetValidator small = new ChangeSetValidator(properties);
        ChangeSet changeSet = changeSet(operation(Operation.MODIFY, POM, BEFORE_SHA, "12345"));

        assertThatThrownBy(() -> small.validate(changeSet, expected()))
                .isInstanceOf(InvalidChangeSetException.class)
                .hasMessageContaining("max-file-bytes");
    }

    @Test
    void countsUtf8BytesForTheSizeLimit() {
        AuthoringProperties properties = new AuthoringProperties();
        properties.setMaxFileBytes(3);
        ChangeSetValidator small = new ChangeSetValidator(properties);
        ChangeSet changeSet = changeSet(operation(Operation.MODIFY, POM, BEFORE_SHA, "\u00e1\u00e9\u00ed"));

        assertThatThrownBy(() -> small.validate(changeSet, expected()))
                .isInstanceOf(InvalidChangeSetException.class);
    }

    private void assertInvalidRaw(String raw) {
        assertThatThrownBy(() -> validator.validate(raw, expected()))
                .isInstanceOf(InvalidChangeSetException.class);
    }

    private void assertContextRejected(ChangeSet changeSet) {
        assertThatThrownBy(() -> validator.validate(changeSet, expected()))
                .isInstanceOf(InvalidChangeSetException.class);
    }

    private void assertOperationRejected(ChangeSetOperation operation) {
        ChangeSet changeSet = changeSet(operation);
        assertThatThrownBy(() -> validator.validate(changeSet, expected()))
                .isInstanceOf(InvalidChangeSetException.class);
    }

    private static ChangeSet changeSet(ChangeSetOperation... operations) {
        return changeSet(1, REQUEST_ID, COHORT_ID, CHALLENGE_ID, BASE_REVISION, SNAPSHOT_SHA, List.of(operations));
    }

    private static ChangeSet changeSet(int schemaVersion, String requestId, String cohortId, String challengeId,
            String baseRevision, String snapshotSha, List<ChangeSetOperation> operations) {
        return new ChangeSet(schemaVersion, requestId, cohortId, challengeId, baseRevision, snapshotSha,
                "summary", operations);
    }

    private static ChangeSetOperation operation(Operation kind, String path, String beforeSha, String afterContent) {
        return new ChangeSetOperation(kind, path, beforeSha, afterContent);
    }

    private static ExpectedChangeSet expected() {
        return new ExpectedChangeSet(REQUEST_ID, COHORT_ID, CHALLENGE_ID, BASE_REVISION, SNAPSHOT_SHA,
                List.of(new SnapshotFile(POM, "<project/>", BEFORE_SHA),
                        new SnapshotFile(OBSOLETE, "obsolete", BEFORE_SHA)));
    }

    private static String validJson() {
        return """
                {
                  "schema_version": 1,
                  "request_id": "%s",
                  "course_cohort_id": "%s",
                  "challenge_id": "%s",
                  "base_revision": "%s",
                  "snapshot_sha256": "%s",
                  "summary": "Adds validation.",
                  "operations": [
                    {
                      "operation": "CREATE",
                      "path": "%s",
                      "before_sha256": null,
                      "after_content": "class T {}"
                    }
                  ]
                }
                """.formatted(REQUEST_ID, COHORT_ID, CHALLENGE_ID, BASE_REVISION, SNAPSHOT_SHA, NEW_TEST);
    }
}
