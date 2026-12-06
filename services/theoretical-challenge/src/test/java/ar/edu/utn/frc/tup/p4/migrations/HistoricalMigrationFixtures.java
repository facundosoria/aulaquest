package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * HU112: separa las actualizaciones historicas del arranque de la plataforma sobre bases vacias.
 *
 * <p>El escenario historico conserva sus filas y prueba las migraciones anteriores a organizaciones. Para leer
 * sus resultados con el modelo actual, se crea otra base vacia, se aplican todas las migraciones reales y se
 * cargan esos resultados como fixtures con una organizacion explicita. No se cambia ninguna migracion ni
 * se simula que HU112 soporta actualizar una base poblada.</p>
 */
final class HistoricalMigrationFixtures {

    /** Ultima version del esquema anterior al corte de bases vacias de HU112. */
    static final String BEFORE_ORGANIZATIONS = "20261025190000";

    /** Raices que necesitan una organizacion explicita al cargar el fixture actual. */
    private static final Set<String> ROOTS = Set.of("items", "item_categories", "contents", "challenge_owner",
            "anonymization_run", "outbox_event", "processed_event", "course_cohort_state");

    private HistoricalMigrationFixtures() {
    }

    /**
     * Crea un esquema actual desde cero y carga exclusivamente los resultados del escenario historico.
     *
     * @param database nombre exclusivo de la base de este test
     * @param historicalUrl base historica, que permanece intacta para sus propias aserciones
     * @param organization organizacion explicita de los datos de prueba
     * @param tables tablas en orden de dependencias
     * @param sequences tablas cuyas reservas de ids tambien forman parte del escenario
     * @return URL de la base actual
     * @throws SQLException si no puede crear o cargar el fixture
     */
    static String currentDatabase(final String database, final String historicalUrl, final UUID organization,
                                  final List<String> tables, final List<String> sequences) throws SQLException {
        final String currentUrl = historicalUrl.replaceFirst("/[^/?]+(\\?|$)", "/" + database + "$1");
        try (Connection admin = MigratedPostgres.asOwner(); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
        }
        Flyway.configure().dataSource(currentUrl, MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD)
                .schemas(MigratedPostgres.SCHEMA).defaultSchema(MigratedPostgres.SCHEMA)
                .locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER, "app_password", MigratedPostgres.APP_PASSWORD))
                .load().migrate();
        try (Connection historical = owner(historicalUrl); Connection current = owner(currentUrl)) {
            for (String table : tables) {
                copyRows(historical, current, table, organization);
            }
            for (String table : sequences) {
                copySequence(historical, current, table);
            }
        }
        return currentUrl;
    }

    /**
     * Copia los datos de una tabla; la organizacion es un argumento del fixture, nunca un valor por defecto.
     *
     * @param historical conexion del escenario historico
     * @param current conexion del esquema actual ya migrado
     * @param table tabla de la lista estatica del test
     * @param organization organizacion del fixture
     * @throws SQLException si una fila no respeta el esquema actual
     */
    private static void copyRows(final Connection historical, final Connection current, final String table,
                                 final UUID organization) throws SQLException {
        try (Statement select = historical.createStatement();
             ResultSet rows = select.executeQuery("SELECT * FROM teoricos." + table + " ORDER BY id")) {
            final ResultSetMetaData metadata = rows.getMetaData();
            final int columns = metadata.getColumnCount();
            final List<String> names = new ArrayList<>();
            for (int column = 1; column <= columns; column++) {
                names.add(metadata.getColumnName(column));
            }
            final boolean scoped = ROOTS.contains(table);
            if (scoped) {
                names.add("organization_id");
            }
            final String sql = "INSERT INTO teoricos." + table + " (" + String.join(",", names) + ") VALUES ("
                    + String.join(",", Collections.nCopies(names.size(), "?")) + ")";
            try (PreparedStatement insert = current.prepareStatement(sql)) {
                while (rows.next()) {
                    for (int column = 1; column <= columns; column++) {
                        insert.setObject(column, rows.getObject(column));
                    }
                    if (scoped) {
                        insert.setObject(columns + 1, organization);
                    }
                    insert.executeUpdate();
                }
            }
        }
    }

    /**
     * Conserva la reserva que produjo la migracion historica, incluido el primer bloque aun no consumido.
     *
     * @param historical conexion historica
     * @param current conexion actual
     * @param table tabla cuya secuencia se comprueba
     * @throws SQLException si no puede leer o restaurar la reserva del fixture
     */
    private static void copySequence(final Connection historical, final Connection current, final String table)
            throws SQLException {
        final String sequence = "teoricos." + table + "_id_seq";
        try (Statement select = historical.createStatement();
             ResultSet state = select.executeQuery("SELECT last_value, is_called FROM " + sequence);
             PreparedStatement reserve = current.prepareStatement("SELECT setval('" + sequence + "', ?, ?)")) {
            state.next();
            reserve.setLong(1, state.getLong(1));
            reserve.setBoolean(2, state.getBoolean(2));
            reserve.execute();
        }
    }

    /**
     * Abre la conexion duena de una de las dos bases aisladas del test.
     *
     * @param databaseUrl URL de la base aislada
     * @return conexion duena
     * @throws SQLException si no puede conectar
     */
    private static Connection owner(final String databaseUrl) throws SQLException {
        return DriverManager.getConnection(databaseUrl, MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD);
    }
}
