package com.utn.socialnotifications.chat.moderation.history.repository;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.moderation.history.ModerationHistoryFilter;
import com.utn.socialnotifications.chat.model.ChatMessage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Repository;

/**
 * Criteria implementation of the moderation history read (HU 3/20 - T01).
 *
 * <p>The criteria are added one by one rather than written as a single query with
 * {@code :param IS NULL OR ...}: PostgreSQL cannot infer the type of a parameter that only ever
 * appears in an IS NULL test, and one plan that has to fit every combination of four optional
 * criteria is worse than a plan built for the criteria the caller actually sent. The same reason
 * {@code ChatMessageRepository} splits its cursor query in two.</p>
 *
 * <p>The author lives on the message, not on the incident, so narrowing by user is an EXISTS over
 * {@code chat_message}. It stays a predicate instead of a join because the history returns one row
 * per incident and a join would have to be de-duplicated afterwards.</p>
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class ModerationHistoryRepositoryImpl implements ModerationHistoryRepository {

    /** Persistence context the criteria queries run in. */
    private final EntityManager entityManager;

    /**
     * Creates the repository.
     *
     * @param persistenceContext persistence context the criteria queries run in.
     */
    public ModerationHistoryRepositoryImpl(final EntityManager persistenceContext) {
        this.entityManager = Objects.requireNonNull(persistenceContext);
    }

    /**
     * Reads the page of incidents a selection matches, newest first.
     *
     * <p>Ordered by the moment the incident was opened and then by its identifier: the timestamp
     * alone is not unique, and two incidents opened in the same millisecond would otherwise be free
     * to swap places between one page and the next.</p>
     *
     * @param filter criteria to narrow by; every absent criterion widens the selection.
     * @param pageable page to read and its size.
     * @return the matching incidents, newest first, with the total the selection matches.
     */
    @Override
    public Page<ChatIncident> search(final ModerationHistoryFilter filter, final Pageable pageable) {
        final CriteriaBuilder builder = entityManager.getCriteriaBuilder();
        final CriteriaQuery<ChatIncident> query = builder.createQuery(ChatIncident.class);
        final Root<ChatIncident> incident = query.from(ChatIncident.class);

        query.select(incident)
                .where(predicates(builder, query, incident, filter))
                .orderBy(builder.desc(incident.get("openedAt")), builder.desc(incident.get("id")));

        final List<ChatIncident> content = entityManager.createQuery(query)
                .setFirstResult((int) pageable.getOffset())
                .setMaxResults(pageable.getPageSize())
                .getResultList();

        return PageableExecutionUtils.getPage(content, pageable, () -> count(filter));
    }

    /**
     * Counts every incident the selection matches, ignoring the page.
     *
     * @param filter criteria to narrow by.
     * @return how many incidents match.
     */
    private long count(final ModerationHistoryFilter filter) {
        final CriteriaBuilder builder = entityManager.getCriteriaBuilder();
        final CriteriaQuery<Long> query = builder.createQuery(Long.class);
        final Root<ChatIncident> incident = query.from(ChatIncident.class);

        query.select(builder.count(incident))
                .where(predicates(builder, query, incident, filter));

        return entityManager.createQuery(query).getSingleResult();
    }

    /**
     * Builds the predicate for every criterion the selection carries.
     *
     * @param builder criteria builder in use.
     * @param query query the predicates belong to, needed to hold the author subquery.
     * @param incident root the predicates apply to.
     * @param filter criteria to narrow by.
     * @return the predicates, empty when the selection narrows by nothing.
     */
    private Predicate[] predicates(final CriteriaBuilder builder, final CriteriaQuery<?> query,
                                   final Root<ChatIncident> incident, final ModerationHistoryFilter filter) {
        final List<Predicate> predicates = new ArrayList<>();

        if (filter.organizationId() != null) {
            predicates.add(builder.equal(incident.get("organizationId"), filter.organizationId()));
        }
        if (filter.hasCourse()) {
            predicates.add(builder.equal(incident.get("courseId"), filter.courseId()));
        }
        if (filter.hasFrom()) {
            predicates.add(builder.greaterThanOrEqualTo(incident.get("openedAt"), filter.from()));
        }
        if (filter.hasTo()) {
            predicates.add(builder.lessThan(incident.get("openedAt"), filter.to()));
        }
        if (filter.hasUser()) {
            predicates.add(writtenBy(builder, query, incident, filter.userId()));
        }

        return predicates.toArray(new Predicate[0]);
    }

    /**
     * Matches the incidents whose originating message was written by one author.
     *
     * @param builder criteria builder in use.
     * @param query query the subquery belongs to.
     * @param incident root the predicate applies to.
     * @param authorId author to narrow to.
     * @return the EXISTS predicate over the originating message.
     */
    private Predicate writtenBy(final CriteriaBuilder builder, final CriteriaQuery<?> query,
                                final Root<ChatIncident> incident, final UUID authorId) {
        final Subquery<UUID> subquery = query.subquery(UUID.class);
        final Root<ChatMessage> message = subquery.from(ChatMessage.class);

        subquery.select(message.get("id"))
                .where(builder.equal(message.get("id"), incident.get("originMessageId")),
                        builder.equal(message.get("authorId"), authorId));

        return builder.exists(subquery);
    }
}
