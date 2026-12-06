package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionRequestEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("US9464__goals_schema.sql contract against JPA entities and enums")
class GoalSchemaSqlContractTest {

    private static final String SCRIPT_PATH = "db/manual/US9464__goals_schema.sql";

    private static String sql;

    @BeforeAll
    static void loadSqlScript() throws IOException {
        ClassPathResource resource = new ClassPathResource(SCRIPT_PATH);
        sql = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("Script includes read-only preflight SELECT, single transaction BEGIN/COMMIT, and idempotent DDL")
    void scriptStructureFollowsManualMigrationConventions() {
        int preflightIdx = sql.indexOf("SELECT c.relname AS table_name");
        int beginIdx = sql.indexOf("BEGIN;");
        int commitIdx = sql.lastIndexOf("COMMIT;");

        assertTrue(preflightIdx >= 0, "Preflight SELECT must be present");
        assertTrue(beginIdx > preflightIdx, "BEGIN; must appear after the read-only preflight SELECT");
        assertTrue(commitIdx > beginIdx, "COMMIT; must close the transaction");
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS goal ("));
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS goal_contribution ("));
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS goal_contribution_request ("));
        assertTrue(sql.contains("CREATE INDEX IF NOT EXISTS " + GoalEntity.COURSE_STATUS_INDEX));
        assertTrue(sql.contains("CREATE INDEX IF NOT EXISTS " + GoalEntity.STATUS_CLOSES_AT_INDEX));
        assertTrue(sql.contains("CREATE INDEX IF NOT EXISTS " + GoalContributionEntity.HOLD_ID_INDEX));
        assertTrue(sql.contains("fk_goal_contribution_goal"));
        assertTrue(sql.contains("FOREIGN KEY (goal_id, organization_id) REFERENCES goal (id, organization_id)"));
    }

    @Test
    @DisplayName("Every persisted field of GoalEntity, GoalContributionEntity, and GoalContributionRequestEntity matches CREATE TABLE")
    void everyEntityColumnMatchesCreateTableDefinition() {
        assertEntityMatchesCreateTable(GoalEntity.class);
        assertEntityMatchesCreateTable(GoalContributionEntity.class);
        assertEntityMatchesCreateTable(GoalContributionRequestEntity.class);
    }

    @Test
    @DisplayName("Every @Table unique constraint and index constant appears in the SQL script")
    void uniqueConstraintsAndIndexesMatchEntityAnnotations() {
        assertTableConstraintsAndIndexesPresent(GoalEntity.class);
        assertTableConstraintsAndIndexesPresent(GoalContributionEntity.class);
        assertTableConstraintsAndIndexesPresent(GoalContributionRequestEntity.class);
    }

    @Test
    @DisplayName("Every enum constant of the 7 goal/item enums appears in its CHECK constraint")
    void enumCheckConstraintsContainAllEnumValues() {
        assertEnumValuesInConstraint("chk_goal_status", GoalStatus.values());
        assertEnumValuesInConstraint("chk_goal_benefit_type", GoalBenefitType.values());
        assertEnumValuesInConstraint("chk_goal_contribution_mode", GoalContributionMode.values());
        assertEnumValuesInConstraint("chk_goal_on_failure", GoalFailurePolicy.values());
        // A robot skin is never a goal reward, so the goal CHECK deliberately does not list it.
        assertEnumValuesInConstraint("chk_goal_item_type", java.util.Arrays.stream(ItemType.values())
                .filter(type -> type != ItemType.ROBOT_SKIN).toArray(ItemType[]::new));
        assertEnumValuesInConstraint("chk_goal_contribution_status", GoalContributionStatus.values());
        assertEnumValuesInConstraint("chk_goal_contribution_item_status", GoalItemDeliveryStatus.values());
    }

    @Test
    @DisplayName("CA5 amount invariant CHECK constraints are declared for all three tables")
    void ca5AmountCheckConstraintsArePresent() {
        assertTrue(sql.contains("chk_goal_amounts_order"));
        assertTrue(sql.contains("confirmed_amount >= 0"));
        assertTrue(sql.contains("committed_amount >= confirmed_amount"));
        assertTrue(sql.contains("target_amount >= committed_amount"));
        assertTrue(sql.contains("chk_goal_contributors_count_non_negative"));
        assertTrue(sql.contains("contributors_count >= 0"));
        assertTrue(sql.contains("chk_goal_mode_amounts_non_negative"));
        assertTrue(sql.contains("chk_goal_contribution_amounts_non_negative"));
        assertTrue(sql.contains("pending_amount >= 0"));
        assertTrue(sql.contains("chk_goal_contribution_request_effective_amount_positive"));
        assertTrue(sql.contains("effective_amount > 0"));
    }

    private void assertEntityMatchesCreateTable(Class<?> entityClass) {
        Table table = entityClass.getAnnotation(Table.class);
        assertNotNull(table, entityClass.getSimpleName() + " must have @Table");
        String tableName = table.name();

        Map<String, String> sqlColumns = extractCreateTableColumns(tableName);
        Map<String, String> expectedColumns = new LinkedHashMap<>();

        for (Field field : entityClass.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            Id id = field.getAnnotation(Id.class);
            Column col = field.getAnnotation(Column.class);
            if (id != null) {
                expectedColumns.put("id", "BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY");
                continue;
            }
            assertNotNull(col, "Non-static field " + field.getName() + " in "
                    + entityClass.getSimpleName() + " must have @Column");
            String colName = col.name();
            String expectedType = expectedSqlType(field, col);
            String nullability = col.nullable() ? "" : " NOT NULL";
            String defaultClause;
            if (field.isAnnotationPresent(Version.class)) {
                defaultClause = " DEFAULT 0";
            } else if (field.isAnnotationPresent(ColumnDefault.class)) {
                defaultClause = " DEFAULT "
                        + field.getAnnotation(ColumnDefault.class).value().toUpperCase(Locale.ROOT);
            } else {
                defaultClause = "";
            }
            expectedColumns.put(colName, expectedType + nullability + defaultClause);
        }

        assertEquals(expectedColumns.keySet(), sqlColumns.keySet(),
                "Column names in CREATE TABLE " + tableName + " must match " + entityClass.getSimpleName());
        for (Map.Entry<String, String> entry : expectedColumns.entrySet()) {
            assertEquals(entry.getValue(), sqlColumns.get(entry.getKey()),
                    "Column definition mismatch for " + tableName + "." + entry.getKey());
        }
    }

    private String expectedSqlType(Field field, Column col) {
        JdbcTypeCode jdbcTypeCode = field.getAnnotation(JdbcTypeCode.class);
        if (jdbcTypeCode != null && jdbcTypeCode.value() == SqlTypes.LONG32VARCHAR) {
            return "TEXT";
        }
        Class<?> type = field.getType();
        if (type == Long.class) {
            return "BIGINT";
        }
        if (type == Integer.class) {
            return "INTEGER";
        }
        if (type == BigDecimal.class) {
            return "NUMERIC(" + col.precision() + "," + col.scale() + ")";
        }
        if (type == Boolean.class) {
            return "BOOLEAN";
        }
        if (type == UUID.class) {
            return "UUID";
        }
        if (type == LocalDateTime.class) {
            return "TIMESTAMP(6) WITHOUT TIME ZONE";
        }
        if (type == String.class || type.isEnum()) {
            return "VARCHAR(" + col.length() + ")";
        }
        throw new IllegalArgumentException("Unsupported field type: " + type);
    }

    private Map<String, String> extractCreateTableColumns(String tableName) {
        Pattern pattern = Pattern.compile(
                "CREATE\\s+TABLE\\s+IF\\s+NOT\\s+EXISTS\\s+" + Pattern.quote(tableName) + "\\s*\\((.*?)\\);",
                Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
        Matcher matcher = pattern.matcher(sql);
        assertTrue(matcher.find(), "CREATE TABLE IF NOT EXISTS " + tableName + " not found");
        String body = matcher.group(1);

        Map<String, String> columns = new LinkedHashMap<>();
        for (String rawLine : body.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("--")) {
                continue;
            }
            if (line.endsWith(",")) {
                line = line.substring(0, line.length() - 1).trim();
            }
            String[] parts = line.split("\\s+", 2);
            String colName = parts[0].toLowerCase(Locale.ROOT);
            String colDef = parts[1].replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
            columns.put(colName, colDef);
        }
        return columns;
    }

    private void assertTableConstraintsAndIndexesPresent(Class<?> entityClass) {
        Table table = entityClass.getAnnotation(Table.class);
        for (UniqueConstraint uk : table.uniqueConstraints()) {
            assertTrue(sql.contains(uk.name()),
                    "Missing unique constraint " + uk.name() + " in SQL script");
            for (String columnName : uk.columnNames()) {
                assertTrue(sql.contains(columnName),
                        "Missing column " + columnName + " for unique constraint " + uk.name());
            }
        }
        for (Index idx : table.indexes()) {
            assertTrue(sql.contains(idx.name()),
                    "Missing index " + idx.name() + " in SQL script");
            assertTrue(sql.contains(idx.columnList()),
                    "Missing columnList " + idx.columnList() + " for index " + idx.name());
        }
    }

    private void assertEnumValuesInConstraint(String constraintName, Enum<?>[] values) {
        int idx = sql.indexOf("ADD CONSTRAINT " + constraintName);
        assertTrue(idx >= 0, "Constraint " + constraintName + " not found in SQL script");
        int endIdx = sql.indexOf("END IF;", idx);
        String block = sql.substring(idx, endIdx);
        for (Enum<?> value : values) {
            assertTrue(block.contains("'" + value.name() + "'"),
                    "Enum constant " + value.name() + " missing from " + constraintName);
        }
    }
}
