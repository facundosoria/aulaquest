package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitActivityFilter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * The history query on H2, the database of the dev profile. The filters used to be written as
 * {@code (:x = '' or col = cast(:x as ...))}, and H2 failed on the empty cast, so the endpoint answered 500.
 */
class TeacherGitActivityQueryDaoH2Test {

    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final String OWNER = "professor-1";
    private static final Instant T1 = Instant.parse("2026-11-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-11-03T10:00:00Z");
    private static final Instant T3 = Instant.parse("2026-11-05T10:00:00Z");

    private final UUID authorization = UUID.randomUUID();
    private final UUID group = UUID.randomUUID();
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final UUID third = UUID.randomUUID();
    private TeacherGitActivityQueryDao dao;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("create table teacher_git_credential_activity (event_id uuid primary key, "
                + "organization_id uuid not null, owner_user_id varchar(255) not null, "
                + "occurred_at timestamp with time zone not null, authorization_id uuid, group_id uuid, "
                + "action varchar(32) not null, outcome varchar(32) not null)");
        insert(jdbc, first, OWNER, T1, authorization, null, TeacherGitActivityAction.CREATED,
                TeacherGitActivityOutcome.SUCCEEDED);
        insert(jdbc, second, OWNER, T2, authorization, group, TeacherGitActivityAction.REVOKED,
                TeacherGitActivityOutcome.SUCCEEDED);
        insert(jdbc, third, OWNER, T3, null, null, TeacherGitActivityAction.GIT_READ,
                TeacherGitActivityOutcome.REJECTED);
        insert(jdbc, UUID.randomUUID(), "professor-2", T2, null, null, TeacherGitActivityAction.CREATED,
                TeacherGitActivityOutcome.SUCCEEDED);
        dao = new TeacherGitActivityQueryDao(new NamedParameterJdbcTemplate(dataSource));
    }

    @Test
    void withoutFiltersListsTheOwnerHistoryNewestFirst() {
        TeacherGitActivityQueryDao.TeacherGitActivityPage page = dao.page(ORGANIZATION, OWNER, filter(null, null,
                null, null, null, null));

        assertThat(page.total()).isEqualTo(3);
        assertThat(page.ids()).containsExactly(third, second, first);
    }

    @Test
    void filtersByAuthorizationGroupActionAndOutcome() {
        assertThat(dao.page(ORGANIZATION, OWNER, filter(authorization, null, null, null, null, null)).ids())
                .containsExactly(second, first);
        assertThat(dao.page(ORGANIZATION, OWNER, filter(null, group, null, null, null, null)).ids())
                .containsExactly(second);
        assertThat(dao.page(ORGANIZATION, OWNER,
                filter(null, null, TeacherGitActivityAction.GIT_READ, null, null, null)).ids())
                .containsExactly(third);
        assertThat(dao.page(ORGANIZATION, OWNER,
                filter(null, null, null, TeacherGitActivityOutcome.REJECTED, null, null)).ids())
                .containsExactly(third);
    }

    @Test
    void filtersByTimeRangeWithTheLowerBoundInclusiveAndTheUpperExclusive() {
        assertThat(dao.page(ORGANIZATION, OWNER, filter(null, null, null, null, T2, null)).ids())
                .containsExactly(third, second);
        assertThat(dao.page(ORGANIZATION, OWNER, filter(null, null, null, null, null, T3)).ids())
                .containsExactly(second, first);
        assertThat(dao.page(ORGANIZATION, OWNER, filter(null, null, null, null, T2, T3)).ids())
                .containsExactly(second);
    }

    @Test
    void combinesFiltersAndKeepsTheTotalIndependentOfThePage() {
        TeacherGitActivityFilter firstPage = new TeacherGitActivityFilter(authorization, null, null, null, null,
                null, 0, 1);
        TeacherGitActivityQueryDao.TeacherGitActivityPage page = dao.page(ORGANIZATION, OWNER, firstPage);

        assertThat(page.total()).isEqualTo(2);
        assertThat(page.ids()).containsExactly(second);
    }

    @Test
    void neverShowsAnotherOwnerOrAnotherOrganization() {
        assertThat(dao.page(ORGANIZATION, "nobody", filter(null, null, null, null, null, null)).total()).isZero();
        assertThat(dao.page(UUID.randomUUID(), OWNER, filter(null, null, null, null, null, null)).total())
                .isZero();
    }

    private static TeacherGitActivityFilter filter(UUID authorizationId, UUID groupId,
            TeacherGitActivityAction action, TeacherGitActivityOutcome outcome, Instant from, Instant to) {
        return new TeacherGitActivityFilter(authorizationId, groupId, action, outcome, from, to, 0, 50);
    }

    private static void insert(JdbcTemplate jdbc, UUID id, String owner, Instant at, UUID authorizationId,
            UUID groupId, TeacherGitActivityAction action, TeacherGitActivityOutcome outcome) {
        jdbc.update("insert into teacher_git_credential_activity (event_id, organization_id, owner_user_id, "
                + "occurred_at, authorization_id, group_id, action, outcome) values (?, ?, ?, ?, ?, ?, ?, ?)",
                id, ORGANIZATION, owner, OffsetDateTime.ofInstant(at, ZoneOffset.UTC), authorizationId, groupId,
                action.name(), outcome.name());
    }
}
