package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.application.ChangeSetValidator.InvalidChangeSetException;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Persistence support of the authoring workflow: it reads the canonical
 * manifest a snapshot produced and stores a validated change set with the
 * explicit snake_case properties of its records. Parsing and validation of the
 * LLM answer stay in the B2 {@link ChangeSetValidator}.
 */
public final class AuthoringWireJson {

    /** Strict mapper of the stored canonical JSON. */
    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true)
            .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, true);

    private AuthoringWireJson() {
    }

    /**
     * Reads a persisted canonical manifest back into the snapshot records.
     * @param raw the canonical JSON array
     * @return the snapshot files
     */
    public static List<SnapshotFile> readManifest(String raw) {
        try {
            return JSON.readValue(raw, JSON.getTypeFactory().constructCollectionType(List.class,
                    SnapshotFile.class));
        } catch (JsonProcessingException failure) {
            throw new InvalidChangeSetException("The persisted snapshot is not valid", failure);
        }
    }

    /**
     * Serialises a validated change set with the snake_case wire keys.
     * @param changeSet the validated change set
     * @return the compact JSON
     */
    public static String changeSetJson(ChangeSet changeSet) {
        try {
            return JSON.writeValueAsString(changeSet);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("The change set cannot be serialised", failure);
        }
    }

    /**
     * Computes the lowercase hex SHA-256 of a UTF-8 string.
     * @param value the text
     * @return the digest
     */
    public static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", missing);
        }
    }
}
