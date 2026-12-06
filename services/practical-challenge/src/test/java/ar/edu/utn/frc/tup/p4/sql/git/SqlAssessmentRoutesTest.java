package ar.edu.utn.frc.tup.p4.sql.git;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SqlAssessmentRoutesTest {

    @Test
    void matchesOnlyTheThreeSqlRoutesOfAnAttempt() {
        assertThat(SqlAssessmentRoutes.matches("/assessment/attempts/a-1/sql")).isTrue();
        assertThat(SqlAssessmentRoutes.matches("/assessment/attempts/a-1/sql/run")).isTrue();
        assertThat(SqlAssessmentRoutes.matches("/assessment/attempts/a-1/sql/cancel")).isTrue();
    }

    @Test
    void ignoresAnythingElse() {
        assertThat(SqlAssessmentRoutes.matches(null)).isFalse();
        assertThat(SqlAssessmentRoutes.matches("/attempts/a-1/sql")).isFalse();
        assertThat(SqlAssessmentRoutes.matches("/assessment/attempts//sql")).isFalse();
        assertThat(SqlAssessmentRoutes.matches("/assessment/attempts/a-1")).isFalse();
        assertThat(SqlAssessmentRoutes.matches("/assessment/attempts/a-1/submit")).isFalse();
        assertThat(SqlAssessmentRoutes.matches("/assessment/attempts/a-1/sql/other")).isFalse();
        assertThat(SqlAssessmentRoutes.matches("/assessment/attempts/a-1/sql/run/extra")).isFalse();
        assertThat(SqlAssessmentRoutes.matches("/assessment/attempts/a-1/sqlx")).isFalse();
        assertThat(SqlAssessmentRoutes.matches("/assessment/sessions/s-1/sql")).isFalse();
    }
}
