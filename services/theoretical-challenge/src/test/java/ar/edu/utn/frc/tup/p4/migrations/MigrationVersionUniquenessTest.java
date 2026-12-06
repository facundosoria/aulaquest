package ar.edu.utn.frc.tup.p4.migrations;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Detecta colisiones entre ramas y recursos obsoletos aun sin Docker. */
class MigrationVersionUniquenessTest {
    @Test
    void packagedMigrationsHaveUniqueVersions() throws Exception {
        final var resources = new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/V*.sql");
        final Set<String> versions = new HashSet<>();
        for (final var resource : resources) {
            final String name = resource.getFilename();
            assertTrue(versions.add(name.substring(0, name.indexOf("__"))), "Version duplicada: " + name);
        }
        assertTrue(versions.contains("V12"), "Falta la migracion de HU47 en el artefacto");
    }
}
