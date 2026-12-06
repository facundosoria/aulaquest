package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKeyParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * The three example exercises under {@code src/main/resources/demo/sql/exercises}: a query with a join, a data
 * change and a table definition. The front end can use the same files with its mock.
 */
public final class SqlFixtures {

    /**
     * Query exercise with a join.
     */
    public static final String QUERY_JOIN = "query-join";

    /**
     * Data exercise with an update.
     */
    public static final String DML_UPDATE = "dml-update";

    /**
     * Definition exercise with a create table.
     */
    public static final String DDL_CREATE_TABLE = "ddl-create-table";

    private SqlFixtures() {
    }

    /**
     * Reads a file of an exercise.
     * @param exercise the exercise folder
     * @param path the path inside the folder
     * @return the text of the file
     */
    public static String file(String exercise, String path) {
        try (InputStream stream = SqlFixtures.class.getResourceAsStream("/demo/sql/exercises/" + exercise + "/" + path)) {
            if (stream == null) {
                throw new IllegalArgumentException("Missing fixture " + exercise + "/" + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    /**
     * Reads the starter text of an exercise, which is optional.
     * @param exercise the exercise folder
     * @return the starter text, empty when the exercise has none
     */
    public static String starter(String exercise) {
        return SqlFixtures.class.getResource("/demo/sql/exercises/" + exercise + "/starter.sql") == null ? ""
                : file(exercise, "starter.sql");
    }

    /**
     * The parsed answer key of an exercise.
     * @param exercise the exercise folder
     * @return its answer key
     */
    public static AnswerKey key(String exercise) {
        return AnswerKeyParser.parse(file(exercise, "tests/answer-key.yml"));
    }
}
