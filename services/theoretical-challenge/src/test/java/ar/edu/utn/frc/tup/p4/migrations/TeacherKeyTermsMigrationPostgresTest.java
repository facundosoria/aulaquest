package ar.edu.utn.frc.tup.p4.migrations;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * llm 4.109.0 - La migracion de los terminos del profesor: columnas JSONB opcionales y una revision que arranca en
 * 0 y no puede ser negativa.
 */
@EnabledIfDockerAvailable
class TeacherKeyTermsMigrationPostgresTest {

    @Test
    @DisplayName("llm 4.109.0: las columnas nuevas existen, son JSONB opcionales y la revision arranca en 0")
    void theNewColumnsAreOptionalJsonAndTheRevisionStartsAtZero() throws SQLException {
        MigratedPostgres.start();
        try (Connection owner = MigratedPostgres.asOwner()) {
            assertThat(column(owner, "content_items", "key_terms")).isEqualTo("jsonb:YES:null");
            assertThat(column(owner, "content_items", "key_terms_revision")).isEqualTo("integer:NO:0");
            assertThat(column(owner, "items", "key_terms")).isEqualTo("jsonb:YES:null");
        }
    }

    @Test
    @DisplayName("llm 4.109.0: la revision no puede ser negativa")
    void theRevisionCannotBeNegative() throws SQLException {
        MigratedPostgres.start();
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement check = owner.prepareStatement("select pg_get_constraintdef(oid) from pg_constraint "
                     + "where conname = 'ck_content_items_key_terms_revision'")) {
            try (ResultSet rows = check.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).contains("key_terms_revision >= 0");
            }
        }
    }

    private static String column(final Connection connection, final String table, final String name)
            throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("select data_type, is_nullable, column_default "
                + "from information_schema.columns where table_schema = 'teoricos' and table_name = ? "
                + "and column_name = ?")) {
            query.setString(1, table);
            query.setString(2, name);
            try (ResultSet rows = query.executeQuery()) {
                assertThat(rows.next()).as(table + "." + name).isTrue();
                return rows.getString(1) + ":" + rows.getString(2) + ":" + rows.getString(3);
            }
        }
    }
}
