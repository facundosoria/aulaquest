package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies bounded audit reads never silently truncate an export. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Audit export administration read port")
class AuditExportReadServiceImplTest {
    /** Owning tenant. */
    private static final UUID ORGANIZATION = new UUID(0, 1);
    /** Repository boundary. */
    @Mock
    private AuditEntryRepository repository;
    /** Subject under test. */
    @InjectMocks
    private AuditExportReadServiceImpl service;

    /** Reads one sentinel beyond the limit while keeping criteria ordering. */
    @Test
    @DisplayName("A result exactly at the cap is returned in repository order")
    void findEntries_atLimit_returnsRowsWithUnsortedPageable() {
        // GIVEN
        List<AuditEntry> entries = List.of(new AuditEntry());
        when(repository.findAll(anySpecification(), any(Pageable.class))).thenReturn(new PageImpl<>(entries));
        // WHEN
        List<AuditEntry> result = service.findEntries(AuditHistoryFilter.NONE, "entity_name,asc", ORGANIZATION, 1);
        // THEN
        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findAll(anySpecification(), page.capture());
        assertThat(page.getValue().getPageSize()).isEqualTo(2);
        assertThat(page.getValue().getSort().isUnsorted()).isTrue();
        assertThat(result).containsExactlyElementsOf(entries);
    }

    /** Overflow must reject rather than produce a misleading partial file. */
    @Test
    @DisplayName("A result beyond the cap fails with BACKOFFICE_REPORT_TOO_LARGE instead of truncating")
    void findEntries_overLimit_rejectsExport() {
        // GIVEN
        when(repository.findAll(anySpecification(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(new AuditEntry(), new AuditEntry())));
        // WHEN
        BusinessRuleViolationException error = assertThrows(BusinessRuleViolationException.class,
                () -> service.findEntries(AuditHistoryFilter.NONE, null, ORGANIZATION, 1));
        // THEN
        assertThat(error.getErrorCode()).isEqualTo(BackofficeErrorCode.BACKOFFICE_REPORT_TOO_LARGE);
        assertThat(error.getParams()).isEqualTo(Map.of("limit", 1));
        assertThat(error).hasMessage("The audit export covers more than 1 entries; narrow its filters or period");
    }

    /** Offset probe reports overflow only when at least one row exists beyond the cap. */
    @Test
    @DisplayName("exceedsLimit probes offset at cap with limit 1 without counting or loading rows")
    void exceedsLimit_matchingOffsetProbe_returnsExpectedBoolean() {
        // GIVEN
        when(repository.existsAtOrBeyondOffset(anySpecification(), eq(2))).thenReturn(false, true);
        // WHEN / THEN
        assertFalse(service.exceedsLimit(AuditHistoryFilter.NONE, ORGANIZATION, 2));
        assertTrue(service.exceedsLimit(AuditHistoryFilter.NONE, ORGANIZATION, 2));
        verify(repository, times(2)).existsAtOrBeyondOffset(anySpecification(), eq(2));
    }

    /** Invalid caps must not execute an unbounded query.
     * @param limit invalid row cap
     */
    @ParameterizedTest
    @ValueSource(ints = {-1, 0, Integer.MAX_VALUE})
    @DisplayName("Invalid limits fail before querying")
    void findEntries_invalidLimit_rejectsRead(int limit) {
        // GIVEN
        // WHEN
        assertThrows(IllegalArgumentException.class,
                () -> service.findEntries(AuditHistoryFilter.NONE, null, ORGANIZATION, limit));
        assertThrows(IllegalArgumentException.class,
                () -> service.exceedsLimit(AuditHistoryFilter.NONE, ORGANIZATION, limit));
        // THEN
        verifyNoInteractions(repository);
    }

    /** No matches are a valid empty dataset. */
    @Test
    @DisplayName("Empty matches return an empty list")
    void findEntries_noMatches_returnsEmpty() {
        // GIVEN
        when(repository.findAll(anySpecification(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        // WHEN
        List<AuditEntry> result = service.findEntries(AuditHistoryFilter.NONE, null, ORGANIZATION, 1);
        // THEN
        assertThat(result).isEmpty();
    }

    /** Existence must use a dedicated repository query. */
    @Test
    @DisplayName("Existence does not fetch rows or count the full dataset")
    void hasEntries_matchingRows_usesExists() {
        // GIVEN
        when(repository.exists(anySpecification())).thenReturn(true);
        // WHEN
        boolean result = service.hasEntries(AuditHistoryFilter.NONE, ORGANIZATION);
        // THEN
        assertThat(result).isTrue();
        verify(repository).exists(anySpecification());
    }

    /** Missing tenant predicates must never reach the repository. */
    @Test
    @DisplayName("Reads without an organization fail closed")
    void findEntries_missingOrganization_rejectsRead() {
        // GIVEN
        // WHEN
        assertThrows(NullPointerException.class,
                () -> service.findEntries(AuditHistoryFilter.NONE, null, null, 1));
        assertThrows(NullPointerException.class, () -> service.hasEntries(AuditHistoryFilter.NONE, null));
        assertThrows(NullPointerException.class, () -> service.exceedsLimit(AuditHistoryFilter.NONE, null, 1));
        // THEN
        verifyNoInteractions(repository);
    }

    /** Keeps the generic specification matcher type safe.
     * @return matcher value
     */
    @SuppressWarnings("unchecked")
    private static Specification<AuditEntry> anySpecification() {
        return any(Specification.class);
    }
}