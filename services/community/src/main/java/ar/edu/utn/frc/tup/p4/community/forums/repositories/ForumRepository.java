package ar.edu.utn.frc.tup.p4.community.forums.repositories;

import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** PostgreSQL operations on the official forums of a cohort. */
@Repository
public class ForumRepository {

    /** Every column of the forum representation. */
    private static final String COLUMNS = """
            id, cohort_id, title, description, display_order, is_official, is_archived,
            created_by_user_id, created_at
            """;

    /** Maps one forums row to its representation. */
    private static final RowMapper<ForumResponse> FORUM = (row, index) -> new ForumResponse(
            row.getObject("id", UUID.class), row.getObject("cohort_id", UUID.class),
            row.getString("title"), row.getString("description"), row.getInt("display_order"),
            row.getBoolean("is_official"), row.getBoolean("is_archived"),
            row.getObject("created_by_user_id", UUID.class), row.getTimestamp("created_at").toInstant());

    /** Uses the datasource bound to the caller's transaction. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the repository.
     * @param template transactional JDBC access
     */
    public ForumRepository(final JdbcTemplate template) {
        this.jdbc = template;
    }

    /**
     * Lists every forum of a cohort still in use, archived ones included;
     * deleted ones are left out.
     * @param cohortId owning cohort
     * @return forums by display order, then title; id breaks full ties
     */
    public List<ForumResponse> findByCohort(final UUID cohortId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM forums WHERE cohort_id = ? AND deleted_at IS NULL "
                + "ORDER BY display_order ASC, title ASC, id ASC", FORUM, cohortId);
    }

    /**
     * Holds the community against concurrent archiving until commit.
     * @param cohortId cohort identifier
     * @return whether it is read-only, absent if not provisioned
     */
    public Optional<Boolean> lockCommunity(final UUID cohortId) {
        return jdbc.query("SELECT status = 'READ_ONLY' AS read_only FROM cohort_communities "
                + "WHERE cohort_id = ? FOR SHARE", (row, index) -> row.getBoolean("read_only"), cohortId)
                .stream().findFirst();
    }

    /**
     * Holds the community until commit, excluding every other forum write.
     * FOR NO KEY UPDATE conflicts with FOR SHARE and with itself, not with
     * the FOR KEY SHARE of foreign-key checks, so child inserts do not wait.
     * @param cohortId cohort identifier
     * @return whether it is read-only, absent if not provisioned
     */
    public Optional<Boolean> lockCommunityExclusively(final UUID cohortId) {
        return jdbc.query("SELECT status = 'READ_ONLY' AS read_only FROM cohort_communities "
                + "WHERE cohort_id = ? FOR NO KEY UPDATE", (row, index) -> row.getBoolean("read_only"), cohortId)
                .stream().findFirst();
    }

    /**
     * Counts the forums of a cohort still in use, archived ones included;
     * deleting one frees a slot.
     * @param cohortId cohort identifier
     * @return the number of forums of the cohort that are not deleted
     */
    public int countByCohort(final UUID cohortId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM forums WHERE cohort_id = ? AND deleted_at IS NULL",
                Integer.class, cohortId);
    }

    /**
     * Inserts a forum; is_official keeps its default of true.
     * @param cohortId community locked by the caller
     * @param fields validated columns
     * @param createdBy gateway user
     * @return the persisted forum
     */
    public ForumResponse insert(final UUID cohortId, final ForumFields fields, final UUID createdBy) {
        return jdbc.queryForObject("INSERT INTO forums "
                + "(cohort_id, title, description, display_order, is_archived, created_by_user_id) "
                + "VALUES (?, ?, ?, ?, ?, ?) RETURNING " + COLUMNS, FORUM, cohortId, fields.title(),
                fields.description(), fields.displayOrder(), fields.archived(), createdBy);
    }

    /**
     * Resolves the owning cohort before the remote membership check.
     * @param forumId forum identifier
     * @return its cohort, absent for an unknown or deleted forum
     */
    public Optional<UUID> findCohortId(final UUID forumId) {
        return jdbc.query("SELECT cohort_id FROM forums WHERE id = ? AND deleted_at IS NULL",
                (row, index) -> row.getObject("cohort_id", UUID.class), forumId).stream().findFirst();
    }

    /**
     * Locks the forum so concurrent partial updates cannot overwrite each other.
     * @param forumId forum identifier
     * @return its current state, absent for an unknown or deleted forum
     */
    public Optional<ForumResponse> lockForum(final UUID forumId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM forums WHERE id = ? AND deleted_at IS NULL FOR UPDATE",
                FORUM, forumId).stream().findFirst();
    }

    /**
     * Writes every editable column of a locked forum.
     * @param forumId forum locked by the caller
     * @param fields merged, validated columns
     * @return the updated forum
     */
    public ForumResponse update(final UUID forumId, final ForumFields fields) {
        return jdbc.queryForObject("UPDATE forums SET title = ?, description = ?, display_order = ?, "
                + "is_archived = ? WHERE id = ? RETURNING " + COLUMNS, FORUM, fields.title(),
                fields.description(), fields.displayOrder(), fields.archived(), forumId);
    }

    /**
     * Locks every forum of the cohort still in use, archived ones included,
     * until commit.
     * Rows are taken in id order, so two concurrent callers cannot deadlock.
     * @param cohortId cohort identifier
     * @return the ids of its forums that are not deleted, ordered by id
     */
    public List<UUID> lockForumsOfCohort(final UUID cohortId) {
        return jdbc.query("SELECT id FROM forums WHERE cohort_id = ? AND deleted_at IS NULL "
                + "ORDER BY id FOR UPDATE", (row, index) -> row.getObject("id", UUID.class), cohortId);
    }

    /**
     * Writes the display order of the given forums: the index in the list.
     * @param cohortId cohort whose forums are written, no other is touched
     * @param orderedIds forums locked by the caller, in their new order
     */
    public void updateDisplayOrders(final UUID cohortId, final List<UUID> orderedIds) {
        final List<Object[]> batch = new ArrayList<>(orderedIds.size());
        for (int position = 0; position < orderedIds.size(); position++) {
            batch.add(new Object[] {position, orderedIds.get(position), cohortId});
        }
        jdbc.batchUpdate("UPDATE forums SET display_order = ? WHERE id = ? AND cohort_id = ?", batch);
    }

    /**
     * Computes the position that places a new forum after the last one.
     * @param cohortId cohort identifier
     * @return the highest display order plus one, 0 when it has no forums
     */
    public int nextDisplayOrder(final UUID cohortId) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(display_order) + 1, 0) FROM forums "
                + "WHERE cohort_id = ? AND deleted_at IS NULL", Integer.class, cohortId);
    }

    /**
     * Tells whether the forum has a post that is not soft-deleted;
     * a hidden post counts.
     * @param forumId forum identifier
     * @return true when deleting the forum would take a post out of sight
     */
    public boolean hasLivePosts(final UUID forumId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM posts WHERE forum_id = ? AND NOT is_deleted)", Boolean.class,
                forumId));
    }

    /**
     * Marks a locked forum as deleted. The row stays, so its soft-deleted
     * posts keep their history.
     * @param forumId forum locked by the caller
     */
    public void markDeleted(final UUID forumId) {
        jdbc.update("UPDATE forums SET deleted_at = now() WHERE id = ?", forumId);
    }
}
