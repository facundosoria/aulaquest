package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies the Criteria ID probe uses offset and limit 1 without full counts. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Audit entry repository custom fragment")
class AuditEntryRepositoryCustomImplTest {

    /** Mocked JPA entry point. */
    @Mock
    private EntityManager entityManager;

    /** Subject under test. */
    @InjectMocks
    private AuditEntryRepositoryCustomImpl repository;

    /** Probes offset with LIMIT 1 and returns true when an ID exists at or beyond the offset. */
    @Test
    @DisplayName("Returns true when an ID is found at the requested offset with LIMIT 1")
    void existsAtOrBeyondOffset_matchingRow_returnsTrue() {
        // GIVEN
        CriteriaBuilder builder = mock(CriteriaBuilder.class);
        CriteriaQuery<UUID> query = mockCriteriaQuery();
        Root<AuditEntry> root = mockRoot();
        Path<UUID> idPath = mockIdPath();
        TypedQuery<UUID> typedQuery = mockTypedQuery();
        Predicate predicate = mock(Predicate.class);
        Specification<AuditEntry> specification = mockSpecification();
        when(entityManager.getCriteriaBuilder()).thenReturn(builder);
        when(builder.createQuery(UUID.class)).thenReturn(query);
        when(query.from(AuditEntry.class)).thenReturn(root);
        when(root.<UUID>get("id")).thenReturn(idPath);
        when(specification.toPredicate(root, query, builder)).thenReturn(predicate);
        when(entityManager.createQuery(query)).thenReturn(typedQuery);
        when(typedQuery.setFirstResult(10)).thenReturn(typedQuery);
        when(typedQuery.setMaxResults(1)).thenReturn(typedQuery);
        when(typedQuery.getResultList()).thenReturn(List.of(UUID.randomUUID()));

        // WHEN
        boolean exists = repository.existsAtOrBeyondOffset(specification, 10);

        // THEN
        assertThat(exists).isTrue();
        verify(query).select(idPath);
        verify(query).where(predicate);
        verify(typedQuery).setFirstResult(10);
        verify(typedQuery).setMaxResults(1);
    }

    /** Handles null predicates and empty results cleanly without invoking WHERE. */
    @Test
    @DisplayName("Returns false when no row exists at the offset and omits WHERE on null predicate")
    void existsAtOrBeyondOffset_emptyResultWithNullPredicate_returnsFalse() {
        // GIVEN
        CriteriaBuilder builder = mock(CriteriaBuilder.class);
        CriteriaQuery<UUID> query = mockCriteriaQuery();
        Root<AuditEntry> root = mockRoot();
        Path<UUID> idPath = mockIdPath();
        TypedQuery<UUID> typedQuery = mockTypedQuery();
        Specification<AuditEntry> specification = mockSpecification();
        when(entityManager.getCriteriaBuilder()).thenReturn(builder);
        when(builder.createQuery(UUID.class)).thenReturn(query);
        when(query.from(AuditEntry.class)).thenReturn(root);
        when(root.<UUID>get("id")).thenReturn(idPath);
        when(specification.toPredicate(root, query, builder)).thenReturn(null);
        when(entityManager.createQuery(query)).thenReturn(typedQuery);
        when(typedQuery.setFirstResult(0)).thenReturn(typedQuery);
        when(typedQuery.setMaxResults(1)).thenReturn(typedQuery);
        when(typedQuery.getResultList()).thenReturn(List.of());

        // WHEN
        boolean exists = repository.existsAtOrBeyondOffset(specification, 0);

        // THEN
        assertThat(exists).isFalse();
        verify(query).select(idPath);
        verify(query, never()).where(any(Predicate.class));
        verify(typedQuery).setFirstResult(0);
        verify(typedQuery).setMaxResults(1);
    }

    /** Rejects null specifications and negative offsets before querying the entity manager. */
    @Test
    @DisplayName("Null specifications and negative offsets fail before touching JPA")
    void existsAtOrBeyondOffset_invalidArguments_throwsWithoutQuerying() {
        // GIVEN
        Specification<AuditEntry> specification = mockSpecification();

        // WHEN / THEN
        assertThrows(NullPointerException.class, () -> repository.existsAtOrBeyondOffset(null, 0));
        assertThrows(IllegalArgumentException.class, () -> repository.existsAtOrBeyondOffset(specification, -1));
        verifyNoInteractions(entityManager);
    }

    @SuppressWarnings("unchecked")
    private static CriteriaQuery<UUID> mockCriteriaQuery() {
        return mock(CriteriaQuery.class);
    }

    @SuppressWarnings("unchecked")
    private static Root<AuditEntry> mockRoot() {
        return mock(Root.class);
    }

    @SuppressWarnings("unchecked")
    private static Path<UUID> mockIdPath() {
        return mock(Path.class);
    }

    @SuppressWarnings("unchecked")
    private static TypedQuery<UUID> mockTypedQuery() {
        return mock(TypedQuery.class);
    }

    @SuppressWarnings("unchecked")
    private static Specification<AuditEntry> mockSpecification() {
        return mock(Specification.class);
    }
}
