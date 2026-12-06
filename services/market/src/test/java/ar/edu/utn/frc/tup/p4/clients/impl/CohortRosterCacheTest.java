package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Unit tests of {@link CohortRosterCache} (US-9478 / Task-9556): a short
 * cache of the students of a course, with a clock that the test moves.
 */
class CohortRosterCacheTest {

    private static final int TTL_SECONDS = 60;
    private static final String COURSE = "course-1";

    private final MovableClock clock = new MovableClock();
    private final AtomicInteger calls = new AtomicInteger();
    private CourseClientProperties properties;
    private CohortRosterCache cache;

    @BeforeEach
    void setUp() {
        properties = new CourseClientProperties();
        properties.setRosterCacheTtlSeconds(TTL_SECONDS);
        cache = new CohortRosterCache(properties, clock);
    }

    private CohortStudentRoster roster(String... studentIds) {
        calls.incrementAndGet();
        return new CohortStudentRoster(true, java.util.Arrays.stream(studentIds)
                .map(id -> new CohortStudent(id, "Name " + id)).toList());
    }

    @Test
    @DisplayName("The same course id of two organizations is two entries: neither is served the other's roster")
    void get_sameCourseInTwoOrganizations_keepsOneEntryEach() {
        CohortStudentRoster ofA = cache.get(TestOrganizations.ORG_A, COURSE, id -> roster("a1"));

        CohortStudentRoster ofB = cache.get(TestOrganizations.ORG_B, COURSE, id -> roster("b1"));

        assertThat(ofB).isNotSameAs(ofA);
        assertThat(ofB.students()).extracting(CohortStudent::studentId).containsExactly("b1");
        assertThat(cache.get(TestOrganizations.ORG_A, COURSE, id -> roster("again")).students())
                .extracting(CohortStudent::studentId).containsExactly("a1");
        assertThat(calls).hasValue(2);
        assertThat(cache.size()).isEqualTo(2);
    }

    @Test
    @DisplayName("A second request inside the TTL returns the stored roster without asking Cursos")
    void get_withinTtl_returnsStoredRosterWithoutCallingLoader() {
        CohortStudentRoster first = cache.get(TestOrganizations.ORG_A, COURSE, id -> roster("s1"));
        clock.advance(Duration.ofSeconds(TTL_SECONDS - 1));

        CohortStudentRoster second = cache.get(TestOrganizations.ORG_A, COURSE, id -> roster("other"));

        assertThat(second).isSameAs(first);
        assertThat(calls).hasValue(1);
    }

    @Test
    @DisplayName("Once the TTL has passed the roster is asked again")
    void get_afterTtl_callsLoaderAgain() {
        cache.get(TestOrganizations.ORG_A, COURSE, id -> roster("s1"));
        clock.advance(Duration.ofSeconds(TTL_SECONDS));

        CohortStudentRoster second = cache.get(TestOrganizations.ORG_A, COURSE, id -> roster("s2"));

        assertThat(second.students()).extracting(CohortStudent::studentId).containsExactly("s2");
        assertThat(calls).hasValue(2);
    }

    @Test
    @DisplayName("A failure of Cursos is not stored: the next request asks again")
    void get_loaderFails_doesNotStoreTheFailure() {
        Throwable thrown = catchThrowable(() -> cache.get(TestOrganizations.ORG_A, COURSE, id -> {
            throw new CourseServiceUnavailableException(new IllegalStateException("down"));
        }));

        CohortStudentRoster next = cache.get(TestOrganizations.ORG_A, COURSE, id -> roster("s1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
        assertThat(next.students()).hasSize(1);
        assertThat(calls).hasValue(1);
        assertThat(cache.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("A roster that is not available is returned but not stored")
    void get_unavailableRoster_isNotStored() {
        CohortStudentRoster first = cache.get(TestOrganizations.ORG_A, COURSE, id -> {
            calls.incrementAndGet();
            return CohortStudentRoster.unavailable();
        });

        cache.get(TestOrganizations.ORG_A, COURSE, id -> roster("s1"));

        assertThat(first.available()).isFalse();
        assertThat(calls).hasValue(2);
    }

    @Test
    @DisplayName("With a TTL of 0 the cache is off: every request asks Cursos and nothing is stored")
    void get_ttlZero_alwaysCallsLoader() {
        properties.setRosterCacheTtlSeconds(0);

        cache.get(TestOrganizations.ORG_A, COURSE, id -> roster("s1"));
        cache.get(TestOrganizations.ORG_A, COURSE, id -> roster("s1"));

        assertThat(calls).hasValue(2);
        assertThat(cache.size()).isZero();
    }

    @Test
    @DisplayName("Two courses never share a roster")
    void get_differentCourses_areKeptApart() {
        cache.get(TestOrganizations.ORG_A, "course-a", id -> roster("a1"));
        CohortStudentRoster other = cache.get(TestOrganizations.ORG_A, "course-b", id -> roster("b1"));

        assertThat(other.students()).extracting(CohortStudent::studentId).containsExactly("b1");
        assertThat(cache.get(TestOrganizations.ORG_A, "course-a", id -> roster("x")).students())
                .extracting(CohortStudent::studentId).containsExactly("a1");
        assertThat(calls).hasValue(2);
    }

    @Test
    @DisplayName("An available roster with no students is stored")
    void get_emptyAvailableRoster_isStored() {
        cache.get(TestOrganizations.ORG_A, COURSE, id -> roster());
        CohortStudentRoster second = cache.get(TestOrganizations.ORG_A, COURSE, id -> roster("s1"));

        assertThat(second.available()).isTrue();
        assertThat(second.students()).isEmpty();
        assertThat(calls).hasValue(1);
    }

    @Test
    @DisplayName("Storing a roster drops the entries that have expired")
    void get_whenStoring_dropsExpiredEntries() {
        cache.get(TestOrganizations.ORG_A, "old-1", id -> roster("s1"));
        cache.get(TestOrganizations.ORG_A, "old-2", id -> roster("s2"));
        assertThat(cache.size()).isEqualTo(2);
        clock.advance(Duration.ofSeconds(TTL_SECONDS + 1));

        cache.get(TestOrganizations.ORG_A, "fresh", id -> roster("s3"));

        assertThat(cache.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("The loader receives the course id that was asked for")
    void get_passesTheCourseIdToTheLoader() {
        List<String> seen = new java.util.ArrayList<>();

        cache.get(TestOrganizations.ORG_A, COURSE, id -> {
            seen.add(id);
            return roster();
        });

        assertThat(seen).containsExactly(COURSE);
    }

    /**
     * A clock that only moves when the test says so.
     */
    private static final class MovableClock extends Clock {

        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
