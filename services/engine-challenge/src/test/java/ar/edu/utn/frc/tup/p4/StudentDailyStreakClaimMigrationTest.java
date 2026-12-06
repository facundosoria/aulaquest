package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;

/**
 * Daily-streak claim migration (V64): one claim per course cohort, student and local day,
 * linked to the attempt that earned it. The test checks the migrated schema and the database
 * behaviour the service relies on: the unique key, the attempt foreign key, the calendar-date
 * semantics of {@code claim_date} and the {@code created_at} default.
 *
 * <p>Requires Docker to start PostgreSQL with Testcontainers.
 */
class StudentDailyStreakClaimMigrationTest {

    private static final String TABLE = "student_daily_streak_claim";
    private static final String UNIQUE_CONSTRAINT = "uq_daily_streak_claim";
    private static final String ATTEMPT_UNIQUE_CONSTRAINT = "uq_daily_streak_claim_attempt";
    private static final String BONUS_XP_CHECK = "ck_daily_streak_claim_bonus_xp";
    private static final String BONUS_COINS_CHECK = "ck_daily_streak_claim_bonus_coins";

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(StudentDailyStreakClaimMigrationTest.class);

    private static PGSimpleDataSource dataSource() {
        PGSimpleDataSource datasource = new PGSimpleDataSource();
        datasource.setUrl(DATABASE.getJdbcUrl());
        datasource.setUser(DATABASE.getUsername());
        datasource.setPassword(DATABASE.getPassword());
        return datasource;
    }

    @BeforeAll
    static void migrate() {
        Flyway.configure().dataSource(dataSource()).load().migrate();
    }

    @Test
    void appliesV64WithTheAgreedColumnsAndConstraints() throws Exception {
        try (Connection connection = dataSource().getConnection()) {
            assertThat(versionApplied(connection, "64")).isTrue();

            assertColumn(connection, "id", "uuid", false);
            assertColumn(connection, "organization_id", "uuid", false);
            assertColumn(connection, "course_cohort_id", "uuid", false);
            assertColumn(connection, "user_id", "uuid", false);
            assertColumn(connection, "claim_date", "date", false);
            assertColumn(connection, "attempt_id", "uuid", false);
            assertColumn(connection, "bonus_xp", "integer", false);
            assertColumn(connection, "bonus_coins", "integer", false);
            assertColumn(connection, "created_at", "timestamp with time zone", false);
            assertThat(column(connection, "created_at").defaultValue())
                    .containsIgnoringCase("now()");

            assertThat(primaryKeyColumns(connection)).containsExactly("id");
            assertThat(uniqueColumns(connection, UNIQUE_CONSTRAINT))
                    .containsExactlyInAnyOrder("organization_id", "course_cohort_id", "user_id", "claim_date");
            assertThat(uniqueColumns(connection, ATTEMPT_UNIQUE_CONSTRAINT))
                    .containsExactly("attempt_id");
            assertThat(singleColumnUniqueIndexes(connection))
                    .as("the attempt foreign key is backed by a unique index")
                    .contains("attempt_id");
            assertThat(checkClauses(connection))
                    .anyMatch(clause -> clause.contains("bonus_xp"))
                    .anyMatch(clause -> clause.contains("bonus_coins"));
            assertThat(referencedTable(connection, "attempt_id")).isEqualTo("attempt");
        }
    }

    @Test
    void backfillsExistingClaimsFromTheirAttempts() throws Exception {
        String schema = "streak_upgrade";
        Flyway.configure().dataSource(dataSource()).schemas(schema).defaultSchema(schema)
                .target("82").load().migrate();
        UUID organization = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        UUID attempt = UUID.randomUUID();
        UUID claim = UUID.randomUUID();
        try (Connection connection = dataSource().getConnection()) {
            connection.setSchema(schema);
            execute(connection, "INSERT INTO challenge (id, author_id, type, status, created_by, organization_id) "
                    + "VALUES (?, ?, 'THEORETICAL', 'DRAFT', ?, ?)", challenge, author, author, organization);
            execute(connection, "INSERT INTO challenge_version (id, challenge_id, version_number, title, "
                    + "difficulty, created_by) VALUES (?, ?, 1, 'Version', 'BASIC', ?)", version, challenge, author);
            execute(connection, "INSERT INTO attempt (id, student_id, challenge_id, challenge_version_id, "
                    + "course_id, status, correction_idempotency_key, created_by, organization_id) "
                    + "VALUES (?, ?, ?, ?, ?, 'COMPLETED', ?, ?, ?)", attempt, UUID.randomUUID(), challenge,
                    version, UUID.randomUUID(), attempt, author, organization);
            execute(connection, "INSERT INTO student_daily_streak_claim (id, course_cohort_id, user_id, "
                    + "claim_date, attempt_id, bonus_xp, bonus_coins) VALUES (?, ?, ?, ?, ?, 10, 5)",
                    claim, UUID.randomUUID(), UUID.randomUUID(), LocalDate.of(2026, 10, 22), attempt);
        }
        Flyway.configure().dataSource(dataSource()).schemas(schema).defaultSchema(schema).load().migrate();
        try (Connection connection = dataSource().getConnection()) {
            connection.setSchema(schema);
            try (PreparedStatement select = connection.prepareStatement(
                    "SELECT organization_id FROM student_daily_streak_claim WHERE id = ?")) {
                select.setObject(1, claim);
                try (ResultSet result = select.executeQuery()) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getObject(1, UUID.class)).isEqualTo(organization);
                }
            }
        }
    }

    @Test
    void permitsTheSameCohortStudentAndDayInDifferentOrganizations() throws Exception {
        UUID firstAttempt = insertAttempt();
        UUID secondAttempt = insertAttempt();
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        LocalDate day = LocalDate.of(2026, 10, 22);
        try (Connection connection = dataSource().getConnection()) {
            execute(connection, "UPDATE attempt SET organization_id = ? WHERE id = ?", UUID.randomUUID(), secondAttempt);
            insertClaim(connection, UUID.randomUUID(), cohort, student, day, firstAttempt, null);
            insertClaim(connection, UUID.randomUUID(), cohort, student, day, secondAttempt, null);
            assertThat(claimCount(connection, cohort, student)).isEqualTo(2);
        }
    }

    @Test
    void persistsTheAwardedBonusSnapshot() throws Exception {
        UUID attempt = insertAttempt();
        UUID claim = UUID.randomUUID();
        try (Connection connection = dataSource().getConnection()) {
            insertClaim(connection, claim, UUID.randomUUID(), UUID.randomUUID(),
                    LocalDate.of(2026, 10, 22), attempt, 50, 10, null);

            assertThat(claimBonus(connection, claim, "bonus_xp")).isEqualTo(50);
            assertThat(claimBonus(connection, claim, "bonus_coins")).isEqualTo(10);
        }
    }

    @Test
    void rejectsANegativeBonusSnapshot() throws Exception {
        UUID attempt = insertAttempt();
        LocalDate day = LocalDate.of(2026, 10, 22);
        try (Connection connection = dataSource().getConnection()) {
            assertThatThrownBy(() -> insertClaim(connection, UUID.randomUUID(), UUID.randomUUID(),
                    UUID.randomUUID(), day, attempt, -1, 10, null))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining(BONUS_XP_CHECK);

            assertThatThrownBy(() -> insertClaim(connection, UUID.randomUUID(), UUID.randomUUID(),
                    UUID.randomUUID(), day, attempt, 50, -1, null))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining(BONUS_COINS_CHECK);
        }
    }

    @Test
    void rejectsASecondClaimForTheSameAttempt() throws Exception {
        UUID attempt = insertAttempt();
        try (Connection connection = dataSource().getConnection()) {
            insertClaim(connection, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                    LocalDate.of(2026, 10, 22), attempt, null);

            assertThatThrownBy(() -> insertClaim(connection, UUID.randomUUID(), UUID.randomUUID(),
                    UUID.randomUUID(), LocalDate.of(2026, 10, 23), attempt, null))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining(ATTEMPT_UNIQUE_CONSTRAINT);
        }
    }

    @Test
    void rejectsASecondClaimForTheSameCohortStudentAndDay() throws Exception {
        UUID attempt = insertAttempt();
        UUID otherAttempt = insertAttempt();
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        LocalDate day = LocalDate.of(2026, 10, 22);
        try (Connection connection = dataSource().getConnection()) {
            insertClaim(connection, UUID.randomUUID(), cohort, student, day, attempt, null);

            assertThatThrownBy(() -> insertClaim(connection, UUID.randomUUID(), cohort, student, day,
                    otherAttempt, null))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining(UNIQUE_CONSTRAINT);
        }
    }

    @Test
    void commitsTheLosingTransactionAfterConcurrentDailyClaim() throws Exception {
        UUID firstAttempt = insertAttempt();
        UUID secondAttempt = insertAttempt();
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        LocalDate day = LocalDate.of(2026, 10, 22);
        UUID firstClaim = UUID.randomUUID();
        UUID secondClaim = UUID.randomUUID();

        CyclicBarrier bothReady = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<ClaimAttempt> first = executor.submit(() ->
                    insertConcurrently(bothReady, firstClaim, cohort, student, day, firstAttempt));
            Future<ClaimAttempt> second = executor.submit(() ->
                    insertConcurrently(bothReady, secondClaim, cohort, student, day, secondAttempt));

            List<ClaimAttempt> results = List.of(
                    first.get(30, TimeUnit.SECONDS),
                    second.get(30, TimeUnit.SECONDS));

            assertThat(results).filteredOn(ClaimAttempt::inserted).hasSize(1);
            assertThat(results).filteredOn(result -> !result.inserted()).hasSize(1);

            ClaimAttempt committed = results.stream()
                    .filter(ClaimAttempt::inserted)
                    .findFirst()
                    .orElseThrow();
            assertThat(attemptExperience(firstAttempt)).isEqualTo(100);
            assertThat(attemptExperience(secondAttempt)).isEqualTo(100);
            try (Connection connection = dataSource().getConnection()) {
                assertThat(claimCount(connection, cohort, student)).isEqualTo(1L);
                assertThat(claimExists(connection, committed.claimId())).isTrue();
            }
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void allowsTheSameStudentAndDayInAnotherCohortAndAnotherDay() throws Exception {
        UUID firstAttempt = insertAttempt();
        UUID secondAttempt = insertAttempt();
        UUID thirdAttempt = insertAttempt();
        UUID fourthAttempt = insertAttempt();
        UUID cohort = UUID.randomUUID();
        UUID otherCohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID otherStudent = UUID.randomUUID();
        LocalDate day = LocalDate.of(2026, 10, 22);
        try (Connection connection = dataSource().getConnection()) {
            insertClaim(connection, UUID.randomUUID(), cohort, student, day, firstAttempt, null);
            insertClaim(connection, UUID.randomUUID(), otherCohort, student, day, secondAttempt, null);
            insertClaim(connection, UUID.randomUUID(), cohort, otherStudent, day, thirdAttempt, null);
            insertClaim(connection, UUID.randomUUID(), cohort, student, day.plusDays(1), fourthAttempt, null);

            assertThat(claimCount(connection, cohort, student)).isEqualTo(2L);
            assertThat(claimCount(connection, otherCohort, student)).isEqualTo(1L);
            assertThat(claimCount(connection, cohort, otherStudent)).isEqualTo(1L);
        }
    }

    @Test
    void rejectsAClaimWhoseAttemptDoesNotExist() throws Exception {
        try (Connection connection = dataSource().getConnection()) {
            assertThatThrownBy(() -> insertClaim(connection, UUID.randomUUID(), UUID.randomUUID(),
                    UUID.randomUUID(), LocalDate.of(2026, 10, 22), UUID.randomUUID(), null))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("foreign key");
        }
    }

    @Test
    void stampsCreatedAtWithTheDatabaseDefault() throws Exception {
        UUID attempt = insertAttempt();
        UUID claim = UUID.randomUUID();
        Instant before = Instant.now().minusSeconds(5);
        try (Connection connection = dataSource().getConnection()) {
            insertClaim(connection, claim, UUID.randomUUID(), UUID.randomUUID(),
                    LocalDate.of(2026, 10, 22), attempt, null);

            OffsetDateTime createdAt = createdAt(connection, claim);
            assertThat(createdAt).isNotNull();
            assertThat(createdAt.toInstant())
                    .isBetween(before, Instant.now().plusSeconds(5));
        }
    }

    @Test
    void keepsClaimDateAsANaiveCalendarDay() throws Exception {
        UUID attempt = insertAttempt();
        UUID claim = UUID.randomUUID();
        LocalDate day = LocalDate.of(2026, 3, 8);
        try (Connection connection = dataSource().getConnection()) {
            insertClaim(connection, claim, UUID.randomUUID(), UUID.randomUUID(), day, attempt, null);

            try (PreparedStatement select = connection.prepareStatement(
                    "SELECT claim_date FROM student_daily_streak_claim WHERE id = ?")) {
                select.setObject(1, claim);
                try (ResultSet result = select.executeQuery()) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getObject("claim_date", LocalDate.class)).isEqualTo(day);
                }
            }
        }
    }

    private static boolean versionApplied(Connection connection, String version) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT success FROM flyway_schema_history WHERE version = ?")) {
            select.setString(1, version);
            try (ResultSet result = select.executeQuery()) {
                return result.next() && result.getBoolean("success");
            }
        }
    }

    private static void assertColumn(Connection connection, String name, String dataType,
            boolean nullable) throws SQLException {
        ColumnInfo column = column(connection, name);
        assertThat(column.dataType()).as("type of %s", name).isEqualTo(dataType);
        assertThat(column.nullable()).as("nullability of %s", name).isEqualTo(nullable);
    }

    private static ColumnInfo column(Connection connection, String name) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT data_type, is_nullable, column_default FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?")) {
            select.setString(1, TABLE);
            select.setString(2, name);
            try (ResultSet result = select.executeQuery()) {
                assertThat(result.next()).as("column %s exists", name).isTrue();
                return new ColumnInfo(result.getString("data_type"),
                        "YES".equals(result.getString("is_nullable")),
                        result.getString("column_default"));
            }
        }
    }

    private static List<String> primaryKeyColumns(Connection connection) throws SQLException {
        return constraintColumns(connection, "PRIMARY KEY", null);
    }

    private static List<String> uniqueColumns(Connection connection, String constraint)
            throws SQLException {
        return constraintColumns(connection, "UNIQUE", constraint);
    }

    private static List<String> singleColumnUniqueIndexes(Connection connection) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT a.attname FROM pg_index i "
                        + "JOIN pg_class t ON t.oid = i.indrelid "
                        + "JOIN pg_namespace n ON n.oid = t.relnamespace "
                        + "JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY (i.indkey) "
                        + "WHERE n.nspname = 'public' AND t.relname = ? "
                        + "AND i.indisunique AND i.indnkeyatts = 1")) {
            select.setString(1, TABLE);
            try (ResultSet result = select.executeQuery()) {
                List<String> columns = new ArrayList<>();
                while (result.next()) {
                    columns.add(result.getString("attname"));
                }
                return columns;
            }
        }
    }

    private static List<String> checkClauses(Connection connection) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT cc.check_clause FROM information_schema.check_constraints cc "
                        + "JOIN information_schema.table_constraints tc "
                        + "ON tc.constraint_catalog = cc.constraint_catalog "
                        + "AND tc.constraint_schema = cc.constraint_schema "
                        + "AND tc.constraint_name = cc.constraint_name "
                        + "WHERE tc.table_schema = 'public' AND tc.table_name = ?")) {
            select.setString(1, TABLE);
            try (ResultSet result = select.executeQuery()) {
                List<String> clauses = new ArrayList<>();
                while (result.next()) {
                    clauses.add(result.getString("check_clause"));
                }
                return clauses;
            }
        }
    }

    private static int claimBonus(Connection connection, UUID claim, String column)
            throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT " + column + " FROM student_daily_streak_claim WHERE id = ?")) {
            select.setObject(1, claim);
            try (ResultSet result = select.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getInt(1);
            }
        }
    }

    private static List<String> constraintColumns(Connection connection, String type, String name)
            throws SQLException {
        String sql = "SELECT kcu.column_name FROM information_schema.table_constraints tc "
                + "JOIN information_schema.key_column_usage kcu "
                + "ON tc.constraint_schema = kcu.constraint_schema "
                + "AND tc.constraint_name = kcu.constraint_name "
                + "WHERE tc.table_schema = 'public' AND tc.table_name = ? AND tc.constraint_type = ?"
                + (name == null ? "" : " AND tc.constraint_name = ?")
                + " ORDER BY kcu.ordinal_position";
        try (PreparedStatement select = connection.prepareStatement(sql)) {
            select.setString(1, TABLE);
            select.setString(2, type);
            if (name != null) {
                select.setString(3, name);
            }
            try (ResultSet result = select.executeQuery()) {
                List<String> columns = new ArrayList<>();
                while (result.next()) {
                    columns.add(result.getString("column_name"));
                }
                return columns;
            }
        }
    }

    private static String referencedTable(Connection connection, String column) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT ccu.table_name FROM information_schema.table_constraints tc "
                        + "JOIN information_schema.key_column_usage kcu "
                        + "ON tc.constraint_schema = kcu.constraint_schema "
                        + "AND tc.constraint_name = kcu.constraint_name "
                        + "JOIN information_schema.constraint_column_usage ccu "
                        + "ON tc.constraint_schema = ccu.constraint_schema "
                        + "AND tc.constraint_name = ccu.constraint_name "
                        + "WHERE tc.table_schema = 'public' AND tc.table_name = ? "
                        + "AND tc.constraint_type = 'FOREIGN KEY' AND kcu.column_name = ?")) {
            select.setString(1, TABLE);
            select.setString(2, column);
            try (ResultSet result = select.executeQuery()) {
                assertThat(result.next()).as("foreign key on %s exists", column).isTrue();
                return result.getString("table_name");
            }
        }
    }

    private static int attemptExperience(UUID attempt) throws SQLException {
        try (Connection connection = dataSource().getConnection();
                PreparedStatement select = connection.prepareStatement(
                        "SELECT experience FROM attempt WHERE id = ?")) {
            select.setObject(1, attempt);
            try (ResultSet result = select.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getInt(1);
            }
        }
    }

    private static long claimCount(Connection connection, UUID cohort, UUID student) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT count(*) FROM student_daily_streak_claim "
                        + "WHERE course_cohort_id = ? AND user_id = ?")) {
            select.setObject(1, cohort);
            select.setObject(2, student);
            try (ResultSet result = select.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private static boolean claimExists(Connection connection, UUID claim) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT 1 FROM student_daily_streak_claim WHERE id = ?")) {
            select.setObject(1, claim);
            try (ResultSet result = select.executeQuery()) {
                return result.next();
            }
        }
    }

    private static ClaimAttempt insertConcurrently(CyclicBarrier bothReady, UUID claim, UUID cohort,
            UUID student, LocalDate day, UUID attempt) throws Exception {
        try (Connection connection = dataSource().getConnection()) {
            connection.setAutoCommit(false);
            execute(connection, "UPDATE attempt SET experience = 100 WHERE id = ?", attempt);
            bothReady.await(10, TimeUnit.SECONDS);
            int inserted = insertClaimIfAbsent(connection, claim, cohort, student, day, attempt);
            try (ResultSet result = connection.createStatement().executeQuery("SELECT 1")) {
                assertThat(result.next()).isTrue();
            }
            connection.commit();
            return new ClaimAttempt(claim, inserted == 1);
        }
    }

    private static int insertClaimIfAbsent(Connection connection, UUID id, UUID cohort,
            UUID student, LocalDate day, UUID attempt) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO student_daily_streak_claim (id, course_cohort_id, user_id, "
                        + "claim_date, attempt_id, bonus_xp, bonus_coins, organization_id) "
                        + "VALUES (?, ?, ?, ?, ?, 0, 0, (SELECT organization_id FROM attempt WHERE id = ?)) "
                        + "ON CONFLICT DO NOTHING")) {
            insert.setObject(1, id);
            insert.setObject(2, cohort);
            insert.setObject(3, student);
            insert.setObject(4, day);
            insert.setObject(5, attempt);
            insert.setObject(6, attempt);
            return insert.executeUpdate();
        }
    }

    private static OffsetDateTime createdAt(Connection connection, UUID claim) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT created_at FROM student_daily_streak_claim WHERE id = ?")) {
            select.setObject(1, claim);
            try (ResultSet result = select.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject("created_at", OffsetDateTime.class);
            }
        }
    }

    private static UUID insertAttempt() throws SQLException {
        UUID challenge = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        UUID attempt = UUID.randomUUID();
        try (Connection connection = dataSource().getConnection()) {
            execute(connection,
                    "INSERT INTO challenge (id, author_id, type, status, created_by, organization_id) "
                            + "VALUES (?, ?, 'THEORETICAL', 'DRAFT', ?, ?)",
                    challenge, author, author, TestOrganizations.TEST_ORGANIZATION);
            execute(connection,
                    "INSERT INTO challenge_version (id, challenge_id, version_number, title, "
                            + "difficulty, created_by) VALUES (?, ?, 1, 'Claimed version', 'BASIC', ?)",
                    version, challenge, author);
            execute(connection,
                    "INSERT INTO attempt (id, student_id, challenge_id, challenge_version_id, "
                            + "course_id, status, correction_idempotency_key, created_by, organization_id) "
                            + "VALUES (?, ?, ?, ?, ?, 'COMPLETED', ?, ?, ?)",
                    attempt, UUID.randomUUID(), challenge, version, UUID.randomUUID(), attempt, author,
                    TestOrganizations.TEST_ORGANIZATION);
        }
        return attempt;
    }

    private static void insertClaim(Connection connection, UUID id, UUID cohort, UUID student,
            LocalDate day, UUID attempt, Instant createdAt) throws SQLException {
        insertClaim(connection, id, cohort, student, day, attempt, 0, 0, createdAt);
    }

    private static void insertClaim(Connection connection, UUID id, UUID cohort, UUID student,
            LocalDate day, UUID attempt, int bonusXp, int bonusCoins, Instant createdAt)
            throws SQLException {
        String columns = "(id, course_cohort_id, user_id, claim_date, attempt_id, bonus_xp, "
                + "bonus_coins, organization_id";
        String values = "(?, ?, ?, ?, ?, ?, ?, COALESCE((SELECT organization_id FROM attempt WHERE id = ?), ?)";
        if (createdAt != null) {
            columns += ", created_at";
            values += ", ?";
        }
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO student_daily_streak_claim " + columns + ") VALUES " + values + ")")) {
            insert.setObject(1, id);
            insert.setObject(2, cohort);
            insert.setObject(3, student);
            insert.setObject(4, day);
            insert.setObject(5, attempt);
            insert.setInt(6, bonusXp);
            insert.setInt(7, bonusCoins);
            insert.setObject(8, attempt);
            insert.setObject(9, TestOrganizations.TEST_ORGANIZATION);
            if (createdAt != null) {
                insert.setObject(10, OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC));
            }
            insert.executeUpdate();
        }
    }

    private static void execute(Connection connection, String sql, Object... parameters)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < parameters.length; index++) {
                statement.setObject(index + 1, parameters[index]);
            }
            statement.executeUpdate();
        }
    }

    private record ClaimAttempt(UUID claimId, boolean inserted) {
    }

    private record ColumnInfo(String dataType, boolean nullable, String defaultValue) {
    }
}
