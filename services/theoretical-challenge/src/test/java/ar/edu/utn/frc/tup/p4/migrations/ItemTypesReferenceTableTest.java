package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deuda tecnica de V11/V14: sumar un tipo de pregunta reescribia el CHECK
 * {@code ck_item_versions_type} entero, y dos migraciones que lo hacen en
 * paralelo se pisan en silencio (ver CONTRIBUTING.md, seccion 8). La
 * migracion {@code V20260924120000} lo reemplaza por
 * {@code teoricos.item_types} mas una foreign key, y este test prueba las
 * dos mitades: que la lista historica de ocho tipos quedo intacta, y que la
 * base sigue rechazando un tipo que no existe, la misma garantia que daba el
 * CHECK.
 *
 * <p><strong>Necesita Docker</strong>, igual que
 * {@link ApplicationUserPermissionsTest}: H2 no tiene foreign keys reales que
 * rechacen un valor por su cuenta.</p>
 */
@EnabledIfDockerAvailable
class ItemTypesReferenceTableTest {

    /** foreign_key_violation. Se afirma el codigo y no el texto del mensaje, que cambia con el idioma del servidor. */
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    @BeforeAll
    static void migrate() {
        MigratedPostgres.start();
    }

    /**
     * Compara contra {@link ItemType}, no contra una lista escrita a mano: si
     * alguien suma un valor al enum y se olvida del {@code INSERT} en
     * {@code item_types}, esto lo marca acá en vez de esperar a que la FK
     * rechace el insert recien en produccion.
     */
    @Test
    void itemTypesHasExactlyTheValuesOfItemType() throws SQLException {
        final Set<String> expected = Arrays.stream(ItemType.values())
                .map(Enum::name)
                .collect(Collectors.toSet());

        final Set<String> found = new HashSet<>();
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement();
             ResultSet rows = statement.executeQuery("SELECT code FROM teoricos.item_types")) {
            while (rows.next()) {
                found.add(rows.getString(1));
            }
        }
        assertEquals(expected, found);
    }

    @Test
    void anItemVersionWithATypeOutsideItemTypesIsRejected() throws SQLException {
        final long itemId = insertItem();

        final SQLException rejection = assertThrows(SQLException.class,
                () -> insertItemVersion(itemId, "NOT_A_REAL_TYPE"),
                "La base acepto un tipo que no esta en item_types");

        assertEquals(FOREIGN_KEY_VIOLATION, rejection.getSQLState(),
                "Rechazo, pero no por la foreign key: " + rejection.getMessage());
    }

    @Test
    void anItemVersionWithARegisteredTypeIsAccepted() throws SQLException {
        final long itemId = insertItem();

        assertTrue(insertItemVersion(itemId, "MULTIPLE_CHOICE") > 0,
                "La foreign key rechazo un tipo que si esta en item_types");
    }

    /**
     * HU38: {@code CALCULATED_MULTIPLE_CHOICE} tiene 26 caracteres y las columnas eran
     * {@code VARCHAR(20)}. En H2 no se nota (el enum es un ENUM nativo); en Postgres la
     * migracion fallaba con 22001 y la app no arrancaba.
     */
    @Test
    void theLongestItemTypeFitsInItemVersions() throws SQLException {
        final String longest = Arrays.stream(ItemType.values()).map(Enum::name)
                .max(java.util.Comparator.comparingInt(String::length)).orElseThrow();

        assertTrue(insertItemVersion(insertItem(), longest) > 0,
                "La columna type no admite el tipo mas largo: " + longest);
    }

    private static long insertItem() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement statement = owner.prepareStatement(
                     "INSERT INTO teoricos.items (organization_id, author_id) VALUES ('" + TestOrganizations.PRIMARY + "', ?) RETURNING id")) {
            statement.setString(1, "test-author");
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                return row.getLong(1);
            }
        }
    }

    private static int insertItemVersion(final long itemId, final String type) throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement statement = owner.prepareStatement(
                     "INSERT INTO teoricos.item_versions (item_id, version_number, statement, type, payload, criterion) "
                             + "VALUES (?, 1, 'stmt', ?, '{}', '{}')")) {
            statement.setLong(1, itemId);
            statement.setString(2, type);
            return statement.executeUpdate();
        }
    }
}
