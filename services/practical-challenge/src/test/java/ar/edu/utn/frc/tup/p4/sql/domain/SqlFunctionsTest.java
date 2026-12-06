package ar.edu.utn.frc.tup.p4.sql.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The function white list: a name followed by a parenthesis is a call and is refused unless it is listed,
 * is syntax, or names an object that the statement itself defines or fills.
 */
class SqlFunctionsTest {

    /** Same view the policy has of a statement: tokens without blanks and comments. */
    private static List<SqlToken> significant(String sql) {
        return SqlTokenizer.tokenize(sql).stream().filter(SqlToken::isSignificant).toList();
    }

    /** The name of the first refused call, or null when every call is allowed. */
    private static String firstUnlisted(String sql) {
        List<SqlToken> tokens = significant(sql);
        int index = SqlFunctions.firstUnlisted(tokens);
        return index < 0 ? null : tokens.get(index).text();
    }

    @Test
    void listedFunctionsAreAllowedInAnyCase() {
        assertThat(firstUnlisted("SELECT COUNT(*), upper(name), Round(price, 2) FROM t")).isNull();
    }

    @Test
    void unlistedFunctionIsReportedByItsNameToken() {
        assertThat(firstUnlisted("SELECT HASH('SHA256', name, 1000000000) FROM t")).isEqualTo("HASH");
    }

    @Test
    void firstOfSeveralUnlistedCallsIsReported() {
        assertThat(firstUnlisted("SELECT SLEEP(10), BENCHMARK(1, 2) FROM t")).isEqualTo("SLEEP");
    }

    @Test
    void allowedListIsUpperCaseAndIncludesTheBoundedRowGenerators() {
        assertThat(SqlFunctions.allowed()).contains("COUNT", "SYSTEM_RANGE", "GENERATE_SERIES")
                .allSatisfy(name -> assertThat(name).isEqualTo(name.toUpperCase(java.util.Locale.ROOT)));
    }

    @Test
    void keywordsFollowedByAParenthesisAreNotCalls() {
        assertThat(firstUnlisted("SELECT * FROM a WHERE x IN (1, 2) AND EXISTS (SELECT 1 FROM b)")).isNull();
        assertThat(firstUnlisted("CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(20), UNIQUE (name))")).isNull();
    }

    @Test
    void tableOfAnInsertIsAnObjectNotACall() {
        assertThat(firstUnlisted("INSERT INTO items (id, name) VALUES (1, 'a')")).isNull();
        assertThat(firstUnlisted("INSERT items (id) VALUES (1)")).isNull();
        assertThat(firstUnlisted("INSERT INTO dbo.items (id) VALUES (1)")).isNull();
    }

    @Test
    void tableOfCreateAndAlterIsAnObjectNotACall() {
        assertThat(firstUnlisted("CREATE TABLE customers (id INT)")).isNull();
        assertThat(firstUnlisted("ALTER TABLE customers ADD (age INT)")).isNull();
    }

    @Test
    void createIndexIgnoresTheIndexNameButAnyOtherNameIsStillChecked() {
        assertThat(firstUnlisted("CREATE UNIQUE INDEX ix ON customers (email)")).isNull();
        assertThat(firstUnlisted("CREATE TABLE t (id INT DEFAULT EVIL(1))")).isEqualTo("EVIL");
    }

    @Test
    void referencedTableIsAnObject() {
        assertThat(firstUnlisted("CREATE TABLE orders (id INT, c INT REFERENCES customers (id))")).isNull();
    }

    @Test
    void commonTableExpressionNamesAreNotCalls() {
        assertThat(firstUnlisted("WITH recent (id) AS (SELECT 1), old AS (SELECT 2) SELECT * FROM recent")).isNull();
    }

    @Test
    void cteDoesNotWhitelistASecondFunctionCallInsideTheQuery() {
        assertThat(firstUnlisted("WITH c AS (SELECT EVIL(1)) SELECT * FROM c")).isEqualTo("EVIL");
    }

    @Test
    void nameAfterAsIsAnAliasNotACall() {
        assertThat(firstUnlisted("SELECT 1 AS total (x)")).isNull();
    }

    @Test
    void insertTargetDoesNotWhitelistFunctionsInItsValues() {
        assertThat(firstUnlisted("INSERT INTO items (id) VALUES (EVIL(1))")).isEqualTo("EVIL");
    }

    @Test
    void quotedIdentifierIsOnlyAllowedWhenItIsListed() {
        assertThat(firstUnlisted("SELECT [COUNT](1)")).isNull();
        assertThat(firstUnlisted("SELECT [SELECT](1)")).isEqualTo("[SELECT]");
    }

    @Test
    void aNameNotFollowedByAParenthesisIsNeverACall() {
        assertThat(firstUnlisted("SELECT evil FROM t")).isNull();
    }
}
