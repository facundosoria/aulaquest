package com.utn.socialnotifications.chat.retention.service;

import com.utn.socialnotifications.chat.retention.dto.RetentionDecisionResponse;
import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionDecisionAudit;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionDecisionAuditRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Default implementation of {@link RetentionDecisionService} querying immutable decision audits (HU 5/5 - T04).
 */
@Service
@Transactional(readOnly = true)
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class RetentionDecisionServiceImpl implements RetentionDecisionService {

    /** Repository for immutable retention decision audits. */
    private final ChatChannelRetentionDecisionAuditRepository auditRepository;

    /**
     * Constructs the service with required audit repository.
     *
     * @param repository audit repository.
     */
    @Autowired
    public RetentionDecisionServiceImpl(final ChatChannelRetentionDecisionAuditRepository repository) {
        this.auditRepository = Objects.requireNonNull(repository, "repository must not be null");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Page<RetentionDecisionResponse> getDecisions(
            final UUID courseId,
            final UUID author,
            final RetentionDecisionAction action,
            final Instant fromDate,
            final Instant toDate,
            final Pageable pageable) {
        return getDecisions(null, courseId, author, action, fromDate, toDate, pageable);
    }

    /** {@inheritDoc} */
    @Override
    public Page<RetentionDecisionResponse> getDecisions(
            final UUID organizationId,
            final UUID courseId,
            final UUID author,
            final RetentionDecisionAction action,
            final Instant fromDate,
            final Instant toDate,
            final Pageable pageable) {

        final Specification<ChatChannelRetentionDecisionAudit> spec = (root, query, cb) -> {
            final List<Predicate> predicates = new ArrayList<>();
            if (organizationId != null) {
                predicates.add(cb.equal(root.get("organizationId"), organizationId));
            }
            if (courseId != null) {
                predicates.add(cb.equal(root.get("courseId"), courseId));
            }
            if (author != null) {
                predicates.add(cb.equal(root.get("responsibleUserId"), author));
            }
            if (action != null) {
                predicates.add(cb.equal(root.get("action"), action));
            }
            if (fromDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("decidedAt"), fromDate));
            }
            if (toDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("decidedAt"), toDate));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return auditRepository.findAll(spec, pageable).map(RetentionDecisionResponse::of);
    }
}
