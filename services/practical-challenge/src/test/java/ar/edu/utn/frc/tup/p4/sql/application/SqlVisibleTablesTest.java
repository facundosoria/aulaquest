package ar.edu.utn.frc.tup.p4.sql.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDataset;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlKind;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlTableView;
import ar.edu.utn.frc.tup.p4.sql.engine.H2SqlEngine;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlCatalogReader;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlExecutionGuard;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlGuardException;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlTestProperties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * The tables the student sees, read from a database built with the schema and the visible dataset.
 */
class LegacySqlVisibleTablesTest {

    private SqlExecutionGuard guard;

    private LegacySqlVisibleTables tables;

    @BeforeEach
    void setUp() {
        SqlProperties properties = SqlTestProperties.enabled();
        guard = new SqlExecutionGuard(properties, SqlTestProperties.noRegistry());
        tables = new LegacySqlVisibleTables(new SqlCatalogReader(new H2SqlEngine(guard, properties), properties));
    }

    @AfterEach
    void tearDown() {
        guard.shutdown();
    }

    private static SqlAnswerKey key(String schema, String... seeds) {
        List<SqlDataset> datasets = new java.util.ArrayList<>();
        for (int index = 0; index < seeds.length; index++) {
            datasets.add(new SqlDataset(index == 0 ? "visible" : "hidden-" + index, seeds[index]));
        }
        return new SqlAnswerKey(SqlKind.QUERY, schema, datasets, "SELECT 1", null, null);
    }

    private static SqlTableView table(List<SqlTableView> all, String name) {
        return all.stream().filter(view -> view.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void describesTheTablesOfAnExerciseFromItsCatalogAndItsVisibleRows() {
        SqlAnswerKey sql = SqlFixtures.key(SqlFixtures.QUERY_JOIN).sql();

        List<SqlTableView> described = tables.of(UUID.randomUUID(), sql);

        assertThat(described).extracting(SqlTableView::name).containsExactly("department", "employee");
        SqlTableView employee = table(described, "employee");
        assertThat(employee.columns()).extracting(SqlTableView.Column::name)
                .containsExactly("id", "name", "salary", "department_id");
        assertThat(employee.columns()).extracting(SqlTableView.Column::type)
                .containsExactly("INT", "NVARCHAR(60)", "DECIMAL(10,2)", "INT");
        assertThat(employee.columns()).extracting(SqlTableView.Column::primaryKey)
                .containsExactly(true, false, false, false);
        assertThat(employee.columns()).extracting(SqlTableView.Column::nullable)
                .containsExactly(false, false, true, true);
        assertThat(employee.columns().get(3).references()).isEqualTo(new SqlTableView.Reference("department", "id"));
        assertThat(employee.columns().get(0).references()).isNull();
        assertThat(employee.rowCount()).isEqualTo(5);
        assertThat(employee.truncated()).isFalse();
        assertThat(employee.rows().get(0)).containsExactly(new BigDecimal("1"), "Ana", new BigDecimal("1500.00"),
                new BigDecimal("1"));
        assertThat(table(described, "department").rows()).hasSize(3);
    }

    @Test
    void nothingOfTheHiddenDatasetsIsEverReturned() throws Exception {
        SqlAnswerKey sql = SqlFixtures.key(SqlFixtures.QUERY_JOIN).sql();

        String wire = JsonMapper.builder().build().writeValueAsString(tables.of(UUID.randomUUID(), sql));

        assertThat(sql.datasets()).hasSizeGreaterThan(1);
        assertThat(wire).contains("Ana", "Elena").doesNotContain("Fede", "Gala", "Hugo", "Ines", "Juan", "Kira",
                "Ops", "Legal", "Research");
        assertThat(wire).doesNotContain("9999.99", "1200.01");
    }

    @Test
    void theHiddenSeedIsNotEvenAppliedWhenTheTablesAreBuilt() {
        SqlAnswerKey sql = key("CREATE TABLE t (id INT PRIMARY KEY, v NVARCHAR(10))",
                "INSERT INTO t VALUES (1, 'shown')", "INSERT INTO t VALUES (2, 'secret')");

        List<SqlTableView> described = tables.of(UUID.randomUUID(), sql);

        assertThat(table(described, "t").rowCount()).isEqualTo(1);
        assertThat(table(described, "t").rows()).containsExactly(List.of(new BigDecimal("1"), "shown"));
    }

    @Test
    void aTableIsCutToFiftyRowsAndSaysSo() {
        SqlAnswerKey sql = key("CREATE TABLE big (n INT PRIMARY KEY)",
                "INSERT INTO big SELECT X FROM SYSTEM_RANGE(1, 120)");

        SqlTableView big = table(tables.of(UUID.randomUUID(), sql), "big");

        assertThat(big.rows()).hasSize(SqlCatalogReader.MAX_ROWS_PER_TABLE);
        assertThat(big.rowCount()).isEqualTo(120);
        assertThat(big.truncated()).isTrue();
        assertThat(big.rows().get(0)).containsExactly(new BigDecimal("1"));
    }

    @Test
    void aTableWithExactlyFiftyRowsIsNotTruncated() {
        SqlAnswerKey sql = key("CREATE TABLE fifty (n INT PRIMARY KEY)",
                "INSERT INTO fifty SELECT X FROM SYSTEM_RANGE(1, 50)");

        SqlTableView fifty = table(tables.of(UUID.randomUUID(), sql), "fifty");

        assertThat(fifty.rows()).hasSize(50);
        assertThat(fifty.truncated()).isFalse();
    }

    @Test
    void theTypesAreTheOnesTheProfessorWroteAndTheEngineNamesTheRest() {
        SqlAnswerKey sql = key("CREATE TABLE [dbo].[Item] ([Id] INT NOT NULL PRIMARY KEY, [Name] VARCHAR(100) NULL,"
                + " Price DECIMAL(12, 2) DEFAULT 0, Ratio DOUBLE PRECISION, Created DATETIME2);"
                + " ALTER TABLE Item ADD Note NVARCHAR(30)", "");

        SqlTableView item = table(tables.of(UUID.randomUUID(), sql), "Item");

        assertThat(item.columns()).extracting(SqlTableView.Column::name)
                .containsExactly("Id", "Name", "Price", "Ratio", "Created", "Note");
        assertThat(item.columns()).extracting(SqlTableView.Column::type).containsExactly("INT", "VARCHAR(100)",
                "DECIMAL(12,2)", "DOUBLE PRECISION", "DATETIME2", "CHARACTER VARYING(30)");
        assertThat(item.rows()).isEmpty();
        assertThat(item.rowCount()).isZero();
    }

    @Test
    void aCompositeKeyAndAForeignKeyDeclaredAtTheEndOfTheTableAreRead() {
        SqlAnswerKey sql = key("CREATE TABLE p (a INT, b INT, PRIMARY KEY (a, b));"
                + " CREATE TABLE c (id INT PRIMARY KEY, pa INT, pb INT, CONSTRAINT fk_c FOREIGN KEY (pa, pb)"
                + " REFERENCES p (a, b))", "INSERT INTO p VALUES (1, 2)");

        List<SqlTableView> described = tables.of(UUID.randomUUID(), sql);

        assertThat(table(described, "p").columns()).extracting(SqlTableView.Column::primaryKey)
                .containsExactly(true, true);
        assertThat(table(described, "c").columns().get(1).references()).isEqualTo(new SqlTableView.Reference("p", "a"));
        assertThat(table(described, "c").columns().get(2).references()).isEqualTo(new SqlTableView.Reference("p", "b"));
    }

    @Test
    void aGradingVersionNeverChangesSoItsTablesAreBuiltOnce() {
        SqlCatalogReader reader = Mockito.mock(SqlCatalogReader.class);
        Mockito.when(reader.read(Mockito.anyList(), Mockito.any())).thenReturn(List.of());
        LegacySqlVisibleTables cached = new LegacySqlVisibleTables(reader);
        UUID version = UUID.randomUUID();
        SqlAnswerKey sql = key("CREATE TABLE t (id INT)", "");

        cached.of(version, sql);
        cached.of(version, sql);
        cached.of(UUID.randomUUID(), sql);

        Mockito.verify(reader, Mockito.times(2)).read(Mockito.anyList(), Mockito.any());
    }

    @Test
    void whenTheServiceIsBusyTheTablesAreRefusedAndWhenTheyFailTheStudentStillGetsTheExercise() {
        SqlCatalogReader busy = Mockito.mock(SqlCatalogReader.class);
        Mockito.when(busy.read(Mockito.anyList(), Mockito.any()))
                .thenThrow(new SqlGuardException(SqlGuardException.Reason.BUSY));
        SqlCatalogReader slow = Mockito.mock(SqlCatalogReader.class);
        Mockito.when(slow.read(Mockito.anyList(), Mockito.any()))
                .thenThrow(new SqlGuardException(SqlGuardException.Reason.TIMEOUT));
        SqlCatalogReader broken = Mockito.mock(SqlCatalogReader.class);
        Mockito.when(broken.read(Mockito.anyList(), Mockito.any())).thenThrow(new IllegalStateException("setup"));
        SqlAnswerKey sql = key("CREATE TABLE t (id INT)", "");

        assertThatThrownBy(() -> new LegacySqlVisibleTables(busy).of(UUID.randomUUID(), sql))
                .isInstanceOf(SqlUnavailableException.class);
        assertThat(new LegacySqlVisibleTables(slow).of(UUID.randomUUID(), sql)).isEmpty();
        assertThat(new LegacySqlVisibleTables(broken).of(UUID.randomUUID(), sql)).isEmpty();
    }
}
