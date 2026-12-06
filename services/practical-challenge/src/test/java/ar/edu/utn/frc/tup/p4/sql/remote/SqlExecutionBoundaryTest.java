package ar.edu.utn.frc.tup.p4.sql.remote;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class SqlExecutionBoundaryTest {
    @Test
    void compiledProductionSqlCodeCannotDependOnAnExerciseJdbcEngine() throws Exception {
        Path root = Path.of("target/classes/ar/edu/utn/frc/tup/p4/sql");
        assertThat(root.resolve("engine/H2SqlEngine.class")).doesNotExist();
        assertThat(root.resolve("domain/SqlResultComparator.class")).doesNotExist();
        try (var files = Files.walk(root)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                // JVM symbolic references are retained in the class-file constant pool.
                String constants = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                assertThat(constants).as(file.toString()).doesNotContain("java/sql/", "org/h2/", "org.h2.");
            }
        }
    }
}
