package ar.edu.utn.frc.tup.p4.migrations;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU06 - El usuario con el que se conecta la aplicacion lee y escribe sobre
 * teoricos, y no puede cambiar la estructura.
 *
 * <p>Es la mitad que importa de "hay un usuario sin DDL": que el GRANT se haya
 * escrito se ve leyendo la migracion, que la base <em>rechace</em> un CREATE o
 * un DROP solo se ve intentandolo. Los escenarios 1 a 3 del BDD de la historia
 * estan aca, uno por metodo; el 4 esta en SchemaValidationStopsStartupTest.</p>
 *
 * <p><strong>Este test necesita Docker.</strong> Corre contra la misma imagen de
 * PostgreSQL que el compose porque H2 --el de los demas tests-- acepta cualquier
 * GRANT y no rechaza una sentencia por falta de privilegios: sobre H2 todo esto
 * pasaria en verde sin probar nada. Si no hay Docker, JUnit lo saltea, y saltado
 * significa que CA3 no esta verificado en esa corrida.</p>
 */
@EnabledIfDockerAvailable
class ApplicationUserPermissionsTest {

    /** insufficient_privilege. Se afirma el codigo y no el texto del mensaje, que cambia con el idioma del servidor. */
    private static final String INSUFFICIENT_PRIVILEGE = "42501";

    private static final String TABLE = "teoricos.permission_test";

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        MigratedPostgres.start();

        // La tabla la crea el DUENO y DESPUES de la V2, que es la situacion en
        // la que van a nacer las tablas de V3, V4... Es tambien lo unico que
        // prueba el ALTER DEFAULT PRIVILEGES: si no estuviera, el escenario 1
        // se caeria por no poder leer una tabla propia.
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS " + TABLE + " (id int PRIMARY KEY, content text)");
        }
    }

    @AfterEach
    void cleanUp() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("TRUNCATE TABLE " + TABLE);
        }
    }

    @Test
    void scenario1TheApplicationUserCanWork() throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             Statement statement = app.createStatement()) {

            statement.executeUpdate("INSERT INTO " + TABLE + " (id, content) VALUES (1, 'an answer')");

            try (ResultSet row = statement.executeQuery("SELECT content FROM " + TABLE + " WHERE id = 1")) {
                assertTrue(row.next(), "El usuario de aplicacion no pudo leer lo que acababa de insertar");
                assertEquals("an answer", row.getString(1));
            }

            // SELECT, INSERT y UPDATE estan permitidos para la operacion normal.
            assertEquals(1, statement.executeUpdate("UPDATE " + TABLE + " SET content = 'graded' WHERE id = 1"));

            // HU20: DELETE y TRUNCATE fueron revocados al usuario de aplicacion.
            SQLException deleteRejection = assertThrows(SQLException.class,
                    () -> statement.executeUpdate("DELETE FROM " + TABLE + " WHERE id = 1"));
            assertEquals(INSUFFICIENT_PRIVILEGE, deleteRejection.getSQLState(),
                    "La base fallo, pero no por permisos: " + deleteRejection.getMessage());

            SQLException truncateRejection = assertThrows(SQLException.class,
                    () -> statement.executeUpdate("TRUNCATE " + TABLE));
            assertEquals(INSUFFICIENT_PRIVILEGE, truncateRejection.getSQLState(),
                    "La base fallo, pero no por permisos: " + truncateRejection.getMessage());
        }
    }

    /**
     * HU20 CA2: la aplicacion no puede borrar filas fisicamente. Cualquier
     * intento de DELETE es rechazado a nivel de motor de base de datos.
     */
    @Test
    void theApplicationUserCannotDeleteRows() throws SQLException {
        SQLException rejection = rejectedByTheDatabase("DELETE FROM " + TABLE + " WHERE id = 1");

        assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState(),
                "La base fallo, pero no por permisos: " + rejection.getMessage());
    }

    /**
     * HU20 CA2: la aplicacion tampoco puede vaciar tablas con TRUNCATE.
     */
    @Test
    void theApplicationUserCannotTruncateTables() throws SQLException {
        SQLException rejection = rejectedByTheDatabase("TRUNCATE " + TABLE);

        assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState(),
                "La base fallo, pero no por permisos: " + rejection.getMessage());
    }

    @Test
    void scenario2TheApplicationUserCannotCreateTables() throws SQLException {
        SQLException rejection = rejectedByTheDatabase("CREATE TABLE teoricos.sneaked_table (id int)");

        assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState(),
                "La base fallo, pero no por permisos: " + rejection.getMessage());
    }

    @Test
    void scenario3TheApplicationUserCannotDropTables() throws SQLException {
        SQLException rejection = rejectedByTheDatabase("DROP TABLE " + TABLE);

        assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState(),
                "La base fallo, pero no por permisos: " + rejection.getMessage());
        assertTrue(theTestTableExists(), "La sentencia fue rechazada pero la tabla ya no esta");
    }

    /**
     * Las notas de la historia dicen "no puede CREATE, ALTER ni DROP". ALTER es
     * el que no se prueba solo: no lo tapa ningun escenario del BDD y es el mas
     * facil de habilitar sin querer, porque en PostgreSQL no se otorga --sale de
     * ser dueno de la tabla-- y no aparece en ningun GRANT que alguien pueda leer.
     */
    @Test
    void theApplicationUserCannotAlterTablesEither() throws SQLException {
        SQLException rejection = rejectedByTheDatabase("ALTER TABLE " + TABLE + " ADD COLUMN sneaked_in text");

        assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState(),
                "La base fallo, pero no por permisos: " + rejection.getMessage());
    }

    /**
     * CA1: un solo esquema. Una sentencia sin calificar resuelve en teoricos, y
     * por lo tanto tampoco tiene donde crear una tabla.
     */
    @Test
    void theApplicationWorksOnlyOnItsOwnSchema() throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             Statement statement = app.createStatement();
             ResultSet row = statement.executeQuery("SELECT current_schema()")) {
            assertTrue(row.next());
            assertEquals(MigratedPostgres.SCHEMA, row.getString(1));
        }

        SQLException rejection = rejectedByTheDatabase("CREATE TABLE unqualified_table (id int)");

        assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState(),
                "La base fallo, pero no por permisos: " + rejection.getMessage());
    }

    /**
     * El historial de migraciones es de Flyway. Si la aplicacion pudiera
     * escribirlo, podria declarar una migracion como aplicada sin haberla
     * corrido, y validate-on-migrate dejaria de significar algo.
     */
    @Test
    void theApplicationUserCannotSeeTheMigrationHistory() throws SQLException {
        SQLException rejection = rejectedByTheDatabase("SELECT * FROM teoricos.flyway_schema_history");

        assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState(),
                "La base fallo, pero no por permisos: " + rejection.getMessage());
    }

    /** Ejecuta la sentencia con el usuario de aplicacion y devuelve el rechazo, o hace fallar el test si no lo hubo. */
    private static SQLException rejectedByTheDatabase(String sql) throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             Statement statement = app.createStatement()) {
            return assertThrows(SQLException.class, () -> statement.execute(sql),
                    "La base acepto la sentencia: " + sql);
        }
    }

    private static boolean theTestTableExists() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement();
             ResultSet row = statement.executeQuery(
                     "SELECT to_regclass('" + TABLE + "') IS NOT NULL")) {
            assertTrue(row.next());
            return row.getBoolean(1);
        }
    }

    /**
     * Lo que sostiene al escenario 3 y al de ALTER: si la aplicacion fuera duena
     * de la tabla podria alterarla y borrarla sin necesidad de ningun GRANT, y los
     * dos tests se pondrian rojos sin que nadie hubiera tocado un permiso.
     * Que las tablas sean del usuario de las migraciones no es un detalle del
     * armado del test: es la mitad del mecanismo.
     */
    @Test
    void tablesAreOwnedByTheMigrationUserAndNotByTheApplication() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement();
             ResultSet row = statement.executeQuery(
                     "SELECT tableowner FROM pg_tables WHERE schemaname = 'teoricos'"
                             + " AND tablename = 'permission_test'")) {
            assertTrue(row.next(), "La tabla de prueba no esta");
            assertEquals(MigratedPostgres.OWNER_USER, row.getString(1));
        }
    }

    /**
     * HU34-CA3 / Escenario 3 (Task #4800): inmutabilidad garantizada: el usuario de aplicacion
     * no puede hacer UPDATE sobre correction_history (REVOKE UPDATE).
     */
    @Test
    void theApplicationUserCannotUpdateCorrectionHistory() throws SQLException {
        SQLException rejection = rejectedByTheDatabase("UPDATE teoricos.correction_history SET reason = 'hack'");
        assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState(),
                "La base fallo, pero no por permisos: " + rejection.getMessage());
    }

    /**
     * HU54: el asiento de una rectificacion es inmutable como el historial de HU34 (REVOKE UPDATE).
     */
    @Test
    void theApplicationUserCannotUpdateGradeRectifications() throws SQLException {
        SQLException rejection = rejectedByTheDatabase("UPDATE teoricos.grade_rectification SET reason = 'hack'");
        assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState(),
                "La base fallo, pero no por permisos: " + rejection.getMessage());
    }
    /** PER-02: el historial de preguntas es de solo insercion para la aplicacion. */
    @Test
    void theApplicationUserCannotUpdateItemAudit() throws SQLException {
        SQLException rejection = rejectedByTheDatabase("UPDATE teoricos.item_audit SET author_id = 'hack'");
        assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState());
    }

    /** PER-02 (revision PR #187): tampoco puede borrar ni vaciar el historial de preguntas. */
    @ParameterizedTest
    @ValueSource(strings = {"DELETE FROM teoricos.item_audit", "TRUNCATE teoricos.item_audit"})
    void theApplicationUserCannotDeleteOrTruncateItemAudit(final String sql) throws SQLException {
        SQLException rejection = rejectedByTheDatabase(sql);
        assertEquals(INSUFFICIENT_PRIVILEGE, rejection.getSQLState());
    }

}
