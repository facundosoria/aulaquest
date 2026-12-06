package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Nulls;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies the criteria contract independently of the database runtime. */
@Tag("unit")
@DisplayName("Audit entry specifications")
@ExtendWith(MockitoExtension.class)
class AuditEntrySpecificationsTest {

    /** Tenant required for every query. */
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();
    /** Entity root. */
    @Mock
    private Root<AuditEntry> root;
    /** Select query. */
    @Mock
    private CriteriaQuery<AuditEntry> query;
    /** Count query without select ordering. */
    @Mock
    private CriteriaQuery<Long> count;
    /** Criteria factory. */
    @Mock
    private CriteriaBuilder builder;
    /** Common attribute expression for predicates. */
    @Mock
    private Path<Object> attribute;
    /** Occurrence tie-break attribute. */
    @Mock
    private Path<Object> occurredAt;
    /** Identifier tie-break attribute. */
    @Mock
    private Path<Object> id;
    /** Case-normalized name expression. */
    @Mock
    private Expression<String> lower;
    /** Final combined predicate. */
    @Mock
    private Predicate combined;
    /** Descending order expression. */
    @Mock
    private Order descending;
    /** Ascending order expression. */
    @Mock
    private Order ascending;
    /** Captures the ordered expressions sent to the select query. */
    @Captor
    private ArgumentCaptor<List<Order>> orders;

    /** Rejects missing tenant context before executing a query. */
    @Test
    @DisplayName("A missing organization cannot produce an unscoped query")
    void of_missingOrganization_rejectsQuery() {
        // GIVEN
        AuditHistoryFilter filter = AuditHistoryFilter.NONE;
        // WHEN
        NullPointerException failure = assertThrows(NullPointerException.class,
                () -> AuditEntrySpecifications.of(filter, null));
        // THEN
        assertEquals("Audit reads require an organization", failure.getMessage());
    }

    /** Rejects an absent normalized filter explicitly. */
    @Test
    @DisplayName("A null normalized filter is rejected")
    void of_missingFilter_rejectsQuery() {
        // GIVEN / WHEN
        NullPointerException failure = assertThrows(NullPointerException.class,
                () -> AuditEntrySpecifications.of(null, ORGANIZATION_ID));
        // THEN
        assertEquals("Audit filters must not be null", failure.getMessage());
    }

    /** Keeps the tenant predicate even with no optional filters. */
    @Test
    @DisplayName("An empty filter still scopes rows by organization")
    void of_emptyFilter_keepsOrganizationPredicate() {
        // GIVEN
        when(root.get("organizationId")).thenReturn(attribute);
        when(builder.equal(attribute, ORGANIZATION_ID)).thenReturn(combined);
        when(builder.and(any(Predicate[].class))).thenReturn(combined);
        // WHEN
        Predicate result = AuditEntrySpecifications.of(AuditHistoryFilter.NONE, ORGANIZATION_ID)
                .toPredicate(root, query, builder);
        // THEN
        assertSame(combined, result);
        verify(builder).equal(attribute, ORGANIZATION_ID);
        verify(builder).and(new Predicate[]{combined});
    }

    /** Checks every optional filter and escaped text in one conjunction. */
    @Test
    @DisplayName("Filters combine with AND and search escapes literal wildcards")
    void of_allFilters_buildsInclusivePredicatesAndEscapedSearch() {
        // GIVEN
        Instant boundary = Instant.parse("2026-01-01T00:00:00Z");
        UUID courseId = UUID.randomUUID();
        AuditHistoryFilter filter = AuditHistoryFilter.of(AuditQueryDto.builder()
                .resource("key").actorId("actor").eventType(List.of("NEW"))
                .entityType(List.of("COURSE")).courseId(courseId)
                .from(boundary).to(boundary).q("  A%_\\B  ").build());
        when(root.get(anyString())).thenReturn(attribute);
        when(builder.lower(any())).thenReturn(lower);
        when(builder.and(any(Predicate[].class))).thenReturn(combined);
        // WHEN
        Predicate result = AuditEntrySpecifications.of(filter, ORGANIZATION_ID)
                .toPredicate(root, query, builder);
        // THEN
        assertSame(combined, result);
        verify(builder).equal(attribute, ORGANIZATION_ID);
        verify(builder).equal(attribute, "key");
        verify(builder).equal(attribute, "actor");
        verify(builder).equal(attribute, courseId);
        verify(attribute).in(Set.of("NEW"));
        verify(attribute).in(Set.of("COURSE"));
        verify(builder).greaterThanOrEqualTo(root.<Instant>get("occurredAt"), boundary);
        verify(builder).lessThanOrEqualTo(root.<Instant>get("occurredAt"), boundary);
        verify(builder, times(4)).like(lower, "%a\\%\\_\\\\b%", '\\');
        verify(builder).equal(attribute, "A%_\\B");
        verify(root).get("entityLabel");
        verify(root).get("actorName");
        verify(root).get("reason");
    }

    /** Covers every primary sort, direction, and deterministic tie-break. */
    @ParameterizedTest
    @CsvSource({"occurred_at,asc", "occurred_at,desc", "entity_key,asc", "entity_key,desc",
            "entity_name,asc", "entity_name,desc", "actor_name,asc", "actor_name,desc",
            "event_type,asc", "event_type,desc", "entity_type,asc", "entity_type,desc"})
    @DisplayName("Each sort appends stable tie-breaks and actor nulls remain last")
    void orderedBy_publicSort_appliesStableOrder(String field, String direction) {
        // GIVEN
        when(query.getResultType()).thenReturn(AuditEntry.class);
        when(root.get(anyString())).thenAnswer(invocation -> switch ((String) invocation.getArgument(0)) {
            case "occurredAt" -> occurredAt;
            case "id" -> id;
            default -> attribute;
        });
        when(builder.desc(any())).thenReturn(descending);
        boolean actor = "actor_name".equals(field);
        boolean name = actor || "entity_name".equals(field);
        boolean asc = "asc".equals(direction);
        if (asc && !actor) {
            when(builder.asc(any())).thenReturn(ascending);
        }
        if (name) {
            when(builder.lower(any())).thenReturn(lower);
        }
        if (actor) {
            if (asc) {
                when(builder.asc(any(), eq(Nulls.LAST))).thenReturn(ascending);
            } else {
                when(builder.desc(any(), eq(Nulls.LAST))).thenReturn(descending);
            }
        }
        // WHEN
        Predicate result = AuditEntrySpecifications.orderedBy(field + "," + direction)
                .toPredicate(root, query, builder);
        // THEN
        assertNull(result);
        verify(query).orderBy(orders.capture());
        List<Order> actual = orders.getValue();
        assertEquals("occurred_at".equals(field) ? 2 : 3, actual.size());
        assertSame(asc ? ascending : descending, actual.getFirst());
        assertSame(descending, actual.getLast());
        verify(builder).desc(id);
        if (!"occurred_at".equals(field)) {
            verify(builder).desc(occurredAt);
        }
        if (actor) {
            if (asc) {
                verify(builder).asc(lower, Nulls.LAST);
            } else {
                verify(builder).desc(lower, Nulls.LAST);
            }
        }
        if (name) {
            verify(builder).lower(any());
        }
    }

    /** Leaves both primitive and boxed count queries free of ordering. */
    @Test
    @DisplayName("Count queries do not acquire select ordering")
    void orderedBy_countQueries_doesNotApplyOrdering() {
        // GIVEN
        Specification<AuditEntry> specification = AuditEntrySpecifications.orderedBy("actor_name,desc");
        when(count.getResultType()).thenReturn(Long.class, long.class);
        // WHEN
        assertNull(specification.toPredicate(root, count, builder));
        assertNull(specification.toPredicate(root, count, builder));
        // THEN
        verifyNoInteractions(root, builder);
    }
}
