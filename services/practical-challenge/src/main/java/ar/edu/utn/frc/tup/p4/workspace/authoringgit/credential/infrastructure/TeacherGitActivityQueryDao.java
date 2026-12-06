package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitActivityFilter;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Database-side paging of the credential history. Owner and organization
 * are always in the SQL, as is the exclusion of group rename and delete
 * events; the ordering is fixed. Each optional filter adds a typed
 * condition only when set (an empty-string cast fails on H2).
 */
@Repository
public class TeacherGitActivityQueryDao {

    /** Shared FROM and mandatory WHERE clause of the id and count queries. */
    private static final String SCOPE = " from teacher_git_credential_activity e "
            + " where e.organization_id = :organizationId and e.owner_user_id = :ownerUserId "
            + " and e.action not in ('GROUP_RENAMED', 'GROUP_DELETED') ";

    /** Room for every optional condition, so the builder never grows. */
    private static final int OPTIONAL_CONDITIONS_CAPACITY = 256;

    /** Paging gateway. */
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the query object.
     * @param namedParameterJdbcTemplate paging gateway
     */
    public TeacherGitActivityQueryDao(NamedParameterJdbcTemplate namedParameterJdbcTemplate) {
        this.jdbc = namedParameterJdbcTemplate;
    }

    /**
     * Pages the caller's history.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @param filter the validated filter
     * @return the event ids in stable order and the exact total
     */
    public TeacherGitActivityPage page(UUID organizationId, String ownerUserId, TeacherGitActivityFilter filter) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("organizationId", organizationId)
                .addValue("ownerUserId", ownerUserId);
        String where = SCOPE + optionalConditions(filter, parameters);
        long total = jdbc.queryForObject("select count(*)" + where, parameters, Long.class);
        parameters.addValue("limit", filter.pageSize()).addValue("offset",
                (long) filter.page() * filter.pageSize());
        List<UUID> ids = jdbc.query("select e.event_id" + where
                + " order by e.occurred_at desc, e.event_id asc limit :limit offset :offset", parameters,
                (resultSet, index) -> resultSet.getObject("event_id", UUID.class));
        return new TeacherGitActivityPage(ids, total);
    }

    private static String optionalConditions(TeacherGitActivityFilter filter, MapSqlParameterSource parameters) {
        StringBuilder sql = new StringBuilder(OPTIONAL_CONDITIONS_CAPACITY);
        if (filter.authorizationId() != null) {
            sql.append(" and e.authorization_id = :authorizationId ");
            parameters.addValue("authorizationId", filter.authorizationId());
        }
        if (filter.groupId() != null) {
            sql.append(" and e.group_id = :groupId ");
            parameters.addValue("groupId", filter.groupId());
        }
        if (filter.action() != null) {
            sql.append(" and e.action = :action ");
            parameters.addValue("action", filter.action().name());
        }
        if (filter.outcome() != null) {
            sql.append(" and e.outcome = :outcome ");
            parameters.addValue("outcome", filter.outcome().name());
        }
        if (filter.fromTime() != null) {
            sql.append(" and e.occurred_at >= :fromTime ");
            parameters.addValue("fromTime", utc(filter.fromTime()));
        }
        if (filter.toTime() != null) {
            sql.append(" and e.occurred_at < :toTime ");
            parameters.addValue("toTime", utc(filter.toTime()));
        }
        return sql.toString();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    /**
     * One page of activity ids.
     *
     * @param ids ordered ids
     * @param total exact total of the same owner and organization
     */
    public record TeacherGitActivityPage(List<UUID> ids, long total) {
    }
}
