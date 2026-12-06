package ar.edu.utn.frc.tup.p4.community.forums.repositories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class ForumRepositoryIT extends AbstractIntegrationTest {

    @Autowired
    private ForumRepository repository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private UUID cohortId;
    private UUID userId;

    @BeforeEach
    void setUpCohort() {
        cohortId = UUID.randomUUID();
        userId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, 'Cohorte', 'ACTIVE', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    @DisplayName("insert enforces foreign key constraint on cohort_id")
    void insert_foreignKeyCohort() {
        final UUID nonExistentCohort = UUID.randomUUID();
        final ForumFields fields = new ForumFields("General", "Description", 0, false);

        assertThatThrownBy(() -> repository.insert(nonExistentCohort, fields, userId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("lockCommunity returns false when community is ACTIVE, true when READ_ONLY, empty when missing")
    void lockCommunity_statuses() {
        final Optional<Boolean> activeLock = repository.lockCommunity(cohortId);
        assertThat(activeLock).contains(false);

        final UUID readOnlyCohort = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, 'Cohorte', 'READ_ONLY', ?)",
                readOnlyCohort, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        final Optional<Boolean> roLock = repository.lockCommunity(readOnlyCohort);
        assertThat(roLock).contains(true);

        final Optional<Boolean> missing = repository.lockCommunity(UUID.randomUUID());
        assertThat(missing).isEmpty();
    }

    @Test
    @DisplayName("findCohortId returns cohort when forum exists, empty when missing")
    void findCohortId_behavior() {
        final ForumFields fields = new ForumFields("Dudas", "Desc", 0, false);
        final ForumResponse created = repository.insert(cohortId, fields, userId);

        assertThat(repository.findCohortId(created.id())).contains(cohortId);
        assertThat(repository.findCohortId(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("hasLivePosts counts the posts that are not soft-deleted, hidden ones included")
    void hasLivePosts_ignoresSoftDeletedPosts() {
        final ForumResponse empty = repository.insert(cohortId, new ForumFields("Vacio", null, 0, false), userId);
        final ForumResponse withDeleted = repository.insert(cohortId, new ForumFields("Borrado", null, 0, false), userId);
        final ForumResponse withHidden = repository.insert(cohortId, new ForumFields("Oculto", null, 0, false), userId);
        insertPost(withDeleted.id(), "OPEN", true);
        insertPost(withHidden.id(), "HIDDEN", false);

        assertThat(repository.hasLivePosts(empty.id())).isFalse();
        assertThat(repository.hasLivePosts(withDeleted.id())).isFalse();
        assertThat(repository.hasLivePosts(withHidden.id())).isTrue();
        assertThat(repository.hasLivePosts(UUID.randomUUID())).isFalse();
    }

    @Test
    @DisplayName("markDeleted hides only the given forum and keeps its row and its posts")
    void markDeleted_hidesOnlyThatForum() {
        final ForumResponse doomed = repository.insert(cohortId, new ForumFields("Borrar", null, 0, false), userId);
        final ForumResponse kept = repository.insert(cohortId, new ForumFields("Quedar", null, 1, false), userId);
        insertPost(doomed.id(), "OPEN", true);

        repository.markDeleted(doomed.id());

        assertThat(repository.findCohortId(doomed.id())).isEmpty();
        assertThat(repository.lockForum(doomed.id())).isEmpty();
        assertThat(repository.findCohortId(kept.id())).contains(cohortId);
        assertThat(repository.findByCohort(cohortId)).extracting(ForumResponse::id).containsExactly(kept.id());
        assertThat(repository.countByCohort(cohortId)).isEqualTo(1);
        assertThat(repository.lockForumsOfCohort(cohortId)).containsExactly(kept.id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM forums WHERE id = ? AND deleted_at IS NOT NULL",
                Integer.class, doomed.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM posts WHERE forum_id = ?", Integer.class,
                doomed.id())).isEqualTo(1);
    }

    @Test
    @DisplayName("lockCommunityExclusively returns false when ACTIVE, true when READ_ONLY, empty when missing")
    void lockCommunityExclusively_statuses() {
        assertThat(repository.lockCommunityExclusively(cohortId)).contains(false);

        final UUID readOnlyCohort = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, 'Cohorte', 'READ_ONLY', ?)",
                readOnlyCohort, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);

        assertThat(repository.lockCommunityExclusively(readOnlyCohort)).contains(true);
        assertThat(repository.lockCommunityExclusively(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("lockCommunityExclusively makes a FOR SHARE lock of another transaction wait until commit")
    void lockCommunityExclusively_blocksSharedLocksUntilCommit() {
        final TransactionTemplate exclusive = new TransactionTemplate(transactionManager);
        final TransactionTemplate other = new TransactionTemplate(transactionManager);
        other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        exclusive.executeWithoutResult(status -> {
            repository.lockCommunityExclusively(cohortId);

            final Boolean sharedWaits = other.execute(inner -> {
                jdbc.execute("SET LOCAL lock_timeout = '300ms'");
                try {
                    repository.lockCommunity(cohortId);
                    return false;
                } catch (final DataAccessException e) {
                    inner.setRollbackOnly();
                    return true;
                }
            });

            assertThat(sharedWaits).isTrue();
        });

        assertThat(repository.lockCommunity(cohortId)).contains(false);
    }

    @Test
    @DisplayName("countByCohort counts every forum of the cohort, archived ones included, and no other cohort")
    void countByCohort_countsEveryForumOfTheCohort() {
        assertThat(repository.countByCohort(cohortId)).isZero();

        repository.insert(cohortId, new ForumFields("Activo", null, 0, false), userId);
        final ForumResponse archived = repository.insert(cohortId, new ForumFields("Archivado", null, 1, true), userId);
        final UUID otherCohort = insertCommunity();
        repository.insert(otherCohort, new ForumFields("Ajeno", null, 0, false), userId);

        assertThat(repository.countByCohort(cohortId)).isEqualTo(2);
        assertThat(repository.countByCohort(otherCohort)).isEqualTo(1);
        assertThat(repository.countByCohort(UUID.randomUUID())).isZero();

        repository.markDeleted(archived.id());

        assertThat(repository.countByCohort(cohortId)).isEqualTo(1);
    }

    @Test
    @DisplayName("lockForum returns empty for non-existent forum")
    void lockForum_missing() {
        assertThat(repository.lockForum(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("lockForumsOfCohort returns the ids of every forum of the cohort, archived included, ordered by id")
    void lockForumsOfCohort_returnsEveryForumOfTheCohortOrderedById() {
        final ForumResponse active = repository.insert(cohortId, new ForumFields("Activo", null, 0, false), userId);
        final ForumResponse archived = repository.insert(cohortId, new ForumFields("Archivado", null, 1, true), userId);
        final UUID otherCohort = insertCommunity();
        repository.insert(otherCohort, new ForumFields("Ajeno", null, 0, false), userId);

        final List<UUID> locked = repository.lockForumsOfCohort(cohortId);

        assertThat(locked).containsExactlyInAnyOrder(active.id(), archived.id());
        assertThat(repository.lockForumsOfCohort(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("updateDisplayOrders writes the index of each id as display_order")
    void updateDisplayOrders_persistsTheIndexOfEachId() {
        final ForumResponse first = repository.insert(cohortId, new ForumFields("Uno", null, 0, false), userId);
        final ForumResponse second = repository.insert(cohortId, new ForumFields("Dos", null, 1, true), userId);
        final ForumResponse third = repository.insert(cohortId, new ForumFields("Tres", null, 2, false), userId);

        repository.updateDisplayOrders(cohortId, List.of(third.id(), first.id(), second.id()));

        final List<ForumResponse> reread = repository.findByCohort(cohortId);
        assertThat(reread).extracting(ForumResponse::id).containsExactly(third.id(), first.id(), second.id());
        assertThat(reread).extracting(ForumResponse::displayOrder).containsExactly(0, 1, 2);
        assertThat(reread).extracting(ForumResponse::title).containsExactly("Tres", "Uno", "Dos");
        assertThat(reread.get(2).isArchived()).isTrue();
    }

    @Test
    @DisplayName("updateDisplayOrders only touches forums of the given cohort")
    void updateDisplayOrders_onlyTouchesTheGivenCohort() {
        final ForumResponse mine = repository.insert(cohortId, new ForumFields("Mio", null, 5, false), userId);
        final UUID otherCohort = insertCommunity();
        final ForumResponse foreign = repository.insert(otherCohort, new ForumFields("Ajeno", null, 7, false), userId);
        final ForumResponse otherSibling = repository.insert(otherCohort, new ForumFields("Otro", null, 8, false), userId);

        repository.updateDisplayOrders(cohortId, List.of(foreign.id(), mine.id()));

        assertThat(repository.findByCohort(cohortId)).extracting(ForumResponse::displayOrder).containsExactly(1);
        assertThat(repository.findByCohort(otherCohort)).extracting(ForumResponse::id, ForumResponse::displayOrder)
                .containsExactly(
                        tuple(foreign.id(), 7),
                        tuple(otherSibling.id(), 8));
    }

    @Test
    @DisplayName("nextDisplayOrder is 0 without forums and the highest display_order plus one otherwise")
    void nextDisplayOrder_isZeroWithoutForumsAndMaxPlusOneOtherwise() {
        assertThat(repository.nextDisplayOrder(cohortId)).isZero();

        repository.insert(cohortId, new ForumFields("Uno", null, 3, false), userId);
        repository.insert(cohortId, new ForumFields("Dos", null, 1, true), userId);
        final UUID otherCohort = insertCommunity();
        repository.insert(otherCohort, new ForumFields("Ajeno", null, 40, false), userId);

        assertThat(repository.nextDisplayOrder(cohortId)).isEqualTo(4);
        assertThat(repository.nextDisplayOrder(otherCohort)).isEqualTo(41);
    }

    private UUID insertCommunity() {
        final UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, 'Otra', 'ACTIVE', ?)",
                other, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        return other;
    }

    private void insertPost(final UUID forumId, final String status, final boolean deleted) {
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                + "content_markdown, status, is_deleted) VALUES (?, ?, ?, ?, 'QUESTION', 'Titulo', 'Contenido', ?, ?)",
                UUID.randomUUID(), cohortId, forumId, userId, status, deleted);
    }
}
