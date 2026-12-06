package ar.edu.utn.frc.tup.p4.migration;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The schema scripts never name a tenant and never default an organization column. */
class NoDefaultOrganizationSourcesTest {

    private static final Path SQL_ROOT = Path.of("src/main/resources/db");

    private static final Pattern ORGANIZATION_LITERAL =
            Pattern.compile("00000000-0000-4000-8000-0000000000[0-9a-f]{2}");

    private static final Pattern ORGANIZATION_DEFAULT =
            Pattern.compile("organization_id[^,;]*\\bDEFAULT\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern ORGANIZATION_BACKFILL =
            Pattern.compile("SET\\s+organization_id\\s*=", Pattern.CASE_INSENSITIVE);

    @Test
    void migrationsAndSeedsCarryNoOrganizationLiteralDefaultOrBackfill() throws IOException {
        List<String> offenders;
        try (Stream<Path> files = Files.walk(SQL_ROOT)) {
            offenders = files.filter(path -> path.toString().endsWith(".sql"))
                    .filter(NoDefaultOrganizationSourcesTest::hasOrganizationDebt)
                    .map(Path::toString)
                    .toList();
        }
        assertEquals(List.of(), offenders);
    }

    private static boolean hasOrganizationDebt(Path file) {
        try {
            String sql = Files.readString(file);
            return ORGANIZATION_LITERAL.matcher(sql).find()
                    || ORGANIZATION_DEFAULT.matcher(sql).find()
                    || ORGANIZATION_BACKFILL.matcher(sql).find();
        } catch (IOException exception) {
            throw new IllegalStateException(file.toString(), exception);
        }
    }
}
