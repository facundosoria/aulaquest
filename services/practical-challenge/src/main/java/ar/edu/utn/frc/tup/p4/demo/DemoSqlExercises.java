package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The SQL exercises the demo seeds when {@code app.sql.enabled} is on: one of each kind (a query, a data change
 * and a definition), read from the example folders under {@code demo/sql/exercises}. Each folder is laid out the
 * way a professor authors an SQL template: the statement, an optional starter and the answer key under
 * {@code tests/}. Their ids are fixed so the front can open them without looking them up.
 */
@SuppressWarnings("PMD.CommentSize")
final class DemoSqlExercises {

    /**
     * Root of the example exercises in the classpath.
     */
    private static final String ROOT = "/demo/sql/exercises/";

    /**
     * Statement of an exercise, at the root of its template.
     */
    private static final String README = "README.md";

    /**
     * Starter text of an exercise, which is optional.
     */
    private static final String STARTER = "starter.sql";

    /**
     * The exercises, one of each kind: query, data and definition.
     */
    static final List<Exercise> ALL = List.of(
            new Exercise("query-join", "d3300000-0000-4000-8000-0000000005c1",
                    "d3300000-0000-4000-8000-0000000005a1"),
            new Exercise("dml-update", "d3300000-0000-4000-8000-0000000005c2",
                    "d3300000-0000-4000-8000-0000000005a2"),
            new Exercise("ddl-create-table", "d3300000-0000-4000-8000-0000000005c3",
                    "d3300000-0000-4000-8000-0000000005a3"));

    private DemoSqlExercises() {
    }

    /**
     * One example exercise.
     * @param directory the folder of the exercise under {@code demo/sql/exercises}
     * @param challengeId the id of the challenge the demo creates
     * @param attemptId the id of the attempt the demo opens for the demo student
     */
    record Exercise(String directory, String challengeId, String attemptId) {

        /**
         * The statement, in Markdown.
         * @return the README of the exercise
         */
        String statement() {
            return read(directory, README);
        }

        /**
         * The title: the first heading of the statement.
         * @return the title
         */
        String title() {
            return statement().lines().filter(line -> line.startsWith("# ")).findFirst()
                    .map(line -> line.substring(2).strip()).orElse(directory);
        }

        /**
         * The files of the template, the way the editor sends them.
         * @param editorRoot the editor root of the repository, blank when the editor works at the root
         * @return the statement, the starter when there is one and the answer key
         */
        List<WorkspaceFile> templateFiles(String editorRoot) {
            String prefix = editorRoot == null || editorRoot.isBlank() ? "" : editorRoot + "/";
            List<WorkspaceFile> files = new ArrayList<>();
            files.add(new WorkspaceFile(prefix + README, statement()));
            if (DemoSqlExercises.class.getResource(ROOT + directory + "/" + STARTER) != null) {
                files.add(new WorkspaceFile(prefix + STARTER, read(directory, STARTER)));
            }
            files.add(new WorkspaceFile(prefix + AnswerKey.PATH, read(directory, AnswerKey.PATH)));
            return List.copyOf(files);
        }
    }

    private static String read(String directory, String path) {
        try (InputStream stream = DemoSqlExercises.class.getResourceAsStream(ROOT + directory + "/" + path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing demo SQL file " + directory + "/" + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }
}
