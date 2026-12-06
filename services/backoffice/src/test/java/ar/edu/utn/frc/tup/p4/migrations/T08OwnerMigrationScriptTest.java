package ar.edu.utn.frc.tup.p4.migrations;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Verifies that the T08 owner migration preserves producer authorizations. */
class T08OwnerMigrationScriptTest {
    private static final String SCRIPT = "db/migration/V55__t08_owner_accounting.sql";
    private static String sql;

    @BeforeAll
    static void loadScript() throws IOException {
        try (InputStream input = T08OwnerMigrationScriptTest.class.getClassLoader().getResourceAsStream(SCRIPT)) {
            assertNotNull(input, "Missing migration " + SCRIPT);
            String raw = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            sql = raw.replaceAll("--[^\\r\\n]*", " ")
                    .toLowerCase(Locale.ROOT)
                    .replaceAll("\\s+", " ");
        }
    }

    @Test
    @DisplayName("V55 migrates every legacy producer authorization without dropping aliases")
    void script_v55_preservesLegacyProducerAuthorizations() {
        // GIVEN
        String migration = "update administration.parameter_catalog_producer old_producer "
                + "set owner_microservice = 't08_accounting' "
                + "where old_producer.owner_microservice = 't08_bank'";
        String duplicateGuard = "and not exists ( select 1 from administration.parameter_catalog_producer new_producer";

        // WHEN / THEN
        assertTrue(sql.contains(migration), "V55 must migrate legacy producer rows");
        assertTrue(sql.contains(duplicateGuard), "V55 must avoid duplicate producer primary keys");
        assertTrue(sql.contains("delete from administration.parameter_catalog_producer old_producer"),
                "V55 must remove only legacy rows left after the migration");
    }
}
