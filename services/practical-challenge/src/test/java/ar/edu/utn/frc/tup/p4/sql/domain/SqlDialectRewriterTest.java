package ar.edu.utn.frc.tup.p4.sql.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Token-level T-SQL rewrites: {@code SELECT DISTINCT TOP n} is reordered and the schema qualifiers are
 * written the way the engine names them, without ever touching literals or comments.
 */
class SqlDialectRewriterTest {

    private static String rewrite(String sql) {
        List<SqlToken> rewritten = SqlDialectRewriter.rewrite(SqlTokenizer.tokenize(sql));
        StringBuilder out = new StringBuilder();
        rewritten.forEach(token -> out.append(token.text()));
        return out.toString();
    }

    @Test
    void distinctTopNumberIsReorderedToTopNumberDistinct() {
        assertThat(rewrite("SELECT DISTINCT TOP 5 name FROM t")).isEqualTo("SELECT TOP 5 DISTINCT name FROM t");
    }

    @Test
    void distinctTopWithParenthesizedNumberDropsTheParentheses() {
        assertThat(rewrite("SELECT DISTINCT TOP (10) name FROM t"))
                .isEqualTo("SELECT TOP 10 DISTINCT name FROM t");
    }

    @Test
    void keywordsAreMatchedCaseInsensitively() {
        assertThat(rewrite("select distinct top 3 name from t")).isEqualTo("select TOP 3 DISTINCT name from t");
    }

    @Test
    void distinctWithoutTopIsLeftAlone() {
        assertThat(rewrite("SELECT DISTINCT name FROM t")).isEqualTo("SELECT DISTINCT name FROM t");
    }

    @Test
    void topWithoutDistinctIsLeftAlone() {
        assertThat(rewrite("SELECT TOP 5 name FROM t")).isEqualTo("SELECT TOP 5 name FROM t");
    }

    @Test
    void topWithANonNumericArgumentIsNotRewritten() {
        assertThat(rewrite("SELECT DISTINCT TOP n name FROM t")).isEqualTo("SELECT DISTINCT TOP n name FROM t");
    }

    @Test
    void malformedParenthesizedArgumentIsNotRewritten() {
        assertThat(rewrite("SELECT DISTINCT TOP (5 name FROM t")).isEqualTo("SELECT DISTINCT TOP (5 name FROM t");
    }

    @Test
    void danglingDistinctTopAtTheEndOfTheScriptDoesNotFail() {
        assertThat(rewrite("SELECT DISTINCT TOP")).isEqualTo("SELECT DISTINCT TOP");
    }

    @Test
    void textInsideLiteralsAndCommentsIsNeverTouched() {
        String sql = "SELECT 'DISTINCT TOP 5', 1 -- DISTINCT TOP 5\nFROM t";

        assertThat(rewrite(sql)).isEqualTo(sql);
    }

    @Test
    void schemaQualifiersAreUppercasedOnlyWhenFollowedByADot() {
        assertThat(rewrite("SELECT * FROM dbo.items")).isEqualTo("SELECT * FROM DBO.items");
        assertThat(rewrite("SELECT * FROM information_schema.tables"))
                .isEqualTo("SELECT * FROM INFORMATION_SCHEMA.tables");
    }

    @Test
    void bracketQuotedSchemaBecomesAPlainWord() {
        assertThat(rewrite("SELECT * FROM [dbo].items")).isEqualTo("SELECT * FROM DBO.items");
    }

    @Test
    void schemaNameUsedAsAnAliasWithoutADotIsNotRewritten() {
        assertThat(rewrite("SELECT 1 AS dbo")).isEqualTo("SELECT 1 AS dbo");
    }

    @Test
    void emptyInputGivesEmptyOutput() {
        assertThat(SqlDialectRewriter.rewrite(List.of())).isEmpty();
    }
}
