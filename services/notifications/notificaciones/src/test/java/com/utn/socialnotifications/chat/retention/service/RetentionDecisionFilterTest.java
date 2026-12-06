package com.utn.socialnotifications.chat.retention.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionDecisionAudit;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionDecisionAuditRepository;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;

/** Which filters the retention decision listing turns into conditions. */
class RetentionDecisionFilterTest {

    private final ChatChannelRetentionDecisionAuditRepository repository =
            mock(ChatChannelRetentionDecisionAuditRepository.class);
    private final RetentionDecisionServiceImpl service = new RetentionDecisionServiceImpl(repository);

    @SuppressWarnings("unchecked")
    private final Root<ChatChannelRetentionDecisionAudit> root = mock(Root.class);
    private final CriteriaQuery<?> query = mock(CriteriaQuery.class);
    private final CriteriaBuilder cb = mock(CriteriaBuilder.class);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void answerAnEmptyPage() {
        when(repository.findAll(any(Specification.class), any(PageRequest.class))).thenReturn(Page.empty());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void everyFilterGivenBecomesACondition() {
        final UUID organization = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID author = UUID.randomUUID();
        final Instant from = Instant.parse("2026-10-01T00:00:00Z");
        final Instant to = Instant.parse("2026-10-31T00:00:00Z");
        final Path path = mock(Path.class);
        when(root.get(anyString())).thenReturn(path);
        when(cb.equal(any(), any(Object.class))).thenReturn(mock(Predicate.class));
        when(cb.greaterThanOrEqualTo(any(Path.class), any(Instant.class))).thenReturn(mock(Predicate.class));
        when(cb.lessThanOrEqualTo(any(Path.class), any(Instant.class))).thenReturn(mock(Predicate.class));

        service.getDecisions(organization, course, author, RetentionDecisionAction.values()[0], from, to,
                PageRequest.of(0, 20));

        captured().toPredicate(root, query, cb);
        verify(cb).equal(path, organization);
        verify(cb).equal(path, course);
        verify(cb).equal(path, author);
        verify(cb).equal(path, RetentionDecisionAction.values()[0]);
        verify(cb).greaterThanOrEqualTo(path, from);
        verify(cb).lessThanOrEqualTo(path, to);
        verify(root).get("organizationId");
        verify(root).get("responsibleUserId");
        verify(root, times(2)).get("decidedAt");
    }

    @Test
    void withoutFiltersEverythingIsListed() {
        service.getDecisions(null, null, null, null, null, PageRequest.of(0, 20));

        captured().toPredicate(root, query, cb);
        verify(root, never()).get(anyString());
        verify(cb).and(eq(new Predicate[0]));
    }

    @SuppressWarnings("unchecked")
    private Specification<ChatChannelRetentionDecisionAudit> captured() {
        final ArgumentCaptor<Specification<ChatChannelRetentionDecisionAudit>> spec =
                ArgumentCaptor.forClass(Specification.class);
        verify(repository).findAll(spec.capture(), any(PageRequest.class));
        return spec.getValue();
    }

}
