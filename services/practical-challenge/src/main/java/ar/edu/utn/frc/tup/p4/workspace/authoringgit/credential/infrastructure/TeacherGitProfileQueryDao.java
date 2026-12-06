package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialFilter;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Database-side paging of the credential profile. The caller's filters are
 * bound as named parameters and the owner and authoritative organization are
 * always part of the SQL; the stable sort is chosen from a closed whitelist,
 * never from user input.
 */
@Repository
@SuppressWarnings({"PMD.CommentSize"})
public class TeacherGitProfileQueryDao {

    /** Hidden challenge sentinel so an empty visible-title set stays a valid bind. */
    private static final String NO_VISIBLE_CHALLENGE = "__none__";

    /** Shared FROM and WHERE clause of the id and count queries. */
    private static final String SCOPE = " from teacher_git_authorization a "
            + " join practical_challenges c on c.practical_challenge_id = a.challenge_id "
            + " left join stub_engine_challenges e "
            + "      on e.challenge_id = coalesce(c.challenge_id, c.practical_challenge_id) "
            + " left join teacher_git_credential_group g on g.group_id = a.group_id "
            + " where c.organization_id = :organizationId and a.owner_user_id = :ownerUserId "
            + " and (:status = '' or (:status = 'REVOKED' and a.revoked_at is not null) "
            + "      or (:status = 'EXPIRED' and a.revoked_at is null and a.expires_at is not null "
            + "          and a.expires_at <= :now) "
            + "      or (:status = 'ACTIVE' and a.revoked_at is null "
            + "          and (a.expires_at is null or a.expires_at > :now))) "
            + " and (:accessMode = '' or a.access_mode = :accessMode) "
            + " and (:challengeId = '' or a.challenge_id = :challengeId) "
            + " and (:groupFilter = 0 or (:groupFilter = 1 and a.group_id = :groupId) "
            + "      or (:groupFilter = 2 and a.group_id is null)) "
            + " and (:q = '' or lower(a.device_label) like :q "
            + "      or lower(coalesce(a.token_prefix, '')) like :q "
            + "      or lower(coalesce(g.name, '')) like :q "
            + "      or (c.practical_challenge_id in (:visibleChallengeIds) "
            + "          and lower(coalesce(e.title, '')) like :q)) ";

    /** Paging gateway. */
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the query object.
     * @param namedParameterJdbcTemplate paging gateway
     */
    public TeacherGitProfileQueryDao(NamedParameterJdbcTemplate namedParameterJdbcTemplate) {
        this.jdbc = namedParameterJdbcTemplate;
    }

    /**
     * Pages the caller's credential ids with every filter applied in the database.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @param filter the validated filter
     * @param like the escaped lowercase search pattern, or an empty string
     * @param visibleChallengeIds challenges whose title the caller may view
     * @param now current server instant
     * @return the ids in stable order and the exact total
     */
    public TeacherGitProfilePage page(UUID organizationId, String ownerUserId, TeacherGitCredentialFilter filter,
            String like, List<String> visibleChallengeIds, Instant now) {
        MapSqlParameterSource parameters = parameters(organizationId, ownerUserId, filter, like,
                visibleChallengeIds, now);
        long total = jdbc.queryForObject("select count(*)" + SCOPE, parameters, Long.class);
        parameters.addValue("limit", filter.pageSize()).addValue("offset",
                (long) filter.page() * filter.pageSize());
        List<UUID> ids = jdbc.query("select a.authorization_id" + SCOPE + orderBy(filter.sort())
                + " limit :limit offset :offset", parameters,
                (resultSet, index) -> resultSet.getObject("authorization_id", UUID.class));
        return new TeacherGitProfilePage(ids, total);
    }

    private static MapSqlParameterSource parameters(UUID organizationId, String ownerUserId,
            TeacherGitCredentialFilter filter, String like, List<String> visibleChallengeIds, Instant now) {
        int groupFilter = filter.ungrouped() ? 2 : filter.groupId() == null ? 0 : 1;
        return new MapSqlParameterSource()
                .addValue("organizationId", organizationId)
                .addValue("ownerUserId", ownerUserId)
                .addValue("status", filter.status() == null ? "" : filter.status())
                .addValue("accessMode", filter.accessMode() == null ? "" : filter.accessMode())
                .addValue("challengeId", filter.challengeId() == null ? "" : filter.challengeId().toString())
                .addValue("groupFilter", groupFilter)
                .addValue("groupId", filter.groupId())
                .addValue("q", like == null ? "" : like)
                .addValue("visibleChallengeIds", visibleChallengeIds.isEmpty()
                        ? List.of(NO_VISIBLE_CHALLENGE) : visibleChallengeIds)
                .addValue("now", Timestamp.from(now));
    }

    private static String orderBy(String sort) {
        String primary = switch (sort == null ? "created_at_desc" : sort) {
            case "created_at_asc" -> "a.created_at asc";
            case "last_used_at_desc" -> "a.last_used_at desc nulls last";
            case "expires_at_asc" -> "a.expires_at asc nulls last";
            case "device_label_asc" -> "lower(a.device_label) asc";
            default -> "a.created_at desc";
        };
        return " order by " + primary + ", a.authorization_id asc";
    }

    /**
     * One page of credential ids.
     *
     * @param ids ordered ids
     * @param total exact total of the same owner and organization
     */
    public record TeacherGitProfilePage(List<UUID> ids, long total) {
    }
}
