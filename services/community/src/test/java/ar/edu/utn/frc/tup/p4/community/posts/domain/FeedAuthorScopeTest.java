package ar.edu.utn.frc.tup.p4.community.posts.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FeedAuthorScopeTest {

    @Test
    void anAbsentParameterListsEveryAuthor() {
        assertThat(FeedAuthorScope.fromParam(null)).isEqualTo(FeedAuthorScope.ALL);
    }

    @Test
    void studentsParameterNarrowsTheFeedToStudents() {
        assertThat(FeedAuthorScope.fromParam("students")).isEqualTo(FeedAuthorScope.STUDENTS);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENTS", "Students", "", " ", "all", "staff"})
    void anyOtherValueIsRejected(final String value) {
        assertThatThrownBy(() -> FeedAuthorScope.fromParam(value))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown author scope")
                .hasMessageContaining("'" + value + "'");
    }
}
