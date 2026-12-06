package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditEntryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditPageDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.mappers.AuditEntryMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OffsetLimitRequest;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Verifies repository paging and mapping with every collaborator mocked. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Administrative audit query service")
class AdministrativeAuditQueryServiceImplTest {

    /** Default service page size. */
    private static final int DEFAULT_LIMIT = 50;

    /** Audit persistence boundary. */
    @Mock
    private AuditEntryRepository repository;

    /** Response mapper, isolated from query orchestration. */
    @Mock
    private AuditEntryMapper auditEntryMapper;

    /** Service under test. */
    @InjectMocks
    private AdministrativeAuditQueryServiceImpl service;

    /** Installs the trusted organization header for each service call. */
    @BeforeEach
    void setOrganization() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    /** Removes request-local organization state after each test. */
    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    /** Verifies unknown event types still execute the database query. */
    @Test
    @DisplayName("Unknown event types query the audit store and return its empty page")
    void findAuditEvents_unknownEventType_delegatesToRepository() {
        // GIVEN
        AuditQueryDto query = AuditQueryDto.builder().eventType(List.of("UNKNOWN_EVENT")).build();
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        // WHEN
        AuditPageDto page = service.findAuditEvents(query);
        // THEN
        assertThat(page.getItems()).isEmpty();
        assertThat(page.getTotal()).isZero();
        assertThat(page.getNextOffset()).isNull();
        assertThat(page.isSortApplied()).isTrue();
        verify(repository).findAll(any(Specification.class), eq(new OffsetLimitRequest(0, DEFAULT_LIMIT, Sort.unsorted())));
        verifyNoInteractions(auditEntryMapper);
    }

    /** Verifies bounds for service calls outside HTTP validation.
     * @param limit requested limit
     * @param offset requested offset
     * @param size expected page size
     * @param start expected row offset
     */
    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {"null,null,50,0", "0,-1,50,0", "-1,0,50,0", "1,1,1,1", "250,0,100,0"})
    @DisplayName("Limits and offsets are normalized before database paging")
    void findAuditEvents_invalidWindow_normalizesBounds(Integer limit, Integer offset, int size, int start) {
        // GIVEN
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        // WHEN
        AuditPageDto page = service.findAuditEvents(AuditQueryDto.builder().limit(limit).offset(offset).build());
        // THEN
        assertThat(page.getItems()).isEmpty();
        assertThat(page.getNextOffset()).isNull();
        verify(repository).findAll(any(Specification.class), eq(new OffsetLimitRequest(start, size, Sort.unsorted())));
        verifyNoInteractions(auditEntryMapper);
    }

    /** Verifies missing queries preserve the existing default page size. */
    @Test
    @DisplayName("Null queries use offset zero and the default limit with database ordering")
    void findAuditEvents_nullQuery_usesDefaults() {
        // GIVEN
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        // WHEN
        AuditPageDto page = service.findAuditEvents(null);
        // THEN
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findAll(any(Specification.class), pageable.capture());
        assertThat(pageable.getValue()).isInstanceOf(OffsetLimitRequest.class);
        assertThat(pageable.getValue().getOffset()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(DEFAULT_LIMIT);
        assertThat(pageable.getValue().getSort().isUnsorted()).isTrue();
        assertThat(page.getItems()).isEmpty();
        assertThat(page.isSortApplied()).isTrue();
        verifyNoInteractions(auditEntryMapper);
    }

    /** Verifies accepted limits reach the repository unchanged.
     * @param limit accepted boundary
     */
    @ParameterizedTest
    @CsvSource({"1", "100"})
    @DisplayName("The minimum and maximum limits are retained")
    void findAuditEvents_limitBoundary_preservesPageSize(int limit) {
        // GIVEN
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        // WHEN
        service.findAuditEvents(AuditQueryDto.builder().limit(limit).build());
        // THEN
        verify(repository).findAll(any(Specification.class), eq(new OffsetLimitRequest(0, limit, Sort.unsorted())));
    }

    /** Verifies continuation uses the requested offset and mapped row count.
     * @param total full result cardinality
     * @param offset first requested row
     * @param next expected continuation, or null at the end
     */
    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {"3,0,1", "1,0,null", "3,2,null", "10,2,3"})
    @DisplayName("Total and continuation come from the repository page")
    void findAuditEvents_nonEmptyPage_preservesMetadata(long total, int offset, Integer next) {
        // GIVEN
        AuditEntry row = new AuditEntry();
        AuditEntryDto dto = AuditEntryDto.builder().eventId("stored-event").build();
        OffsetLimitRequest request = new OffsetLimitRequest(offset, 1, Sort.unsorted());
        when(repository.findAll(any(Specification.class), eq(request)))
                .thenReturn(new PageImpl<>(List.of(row), request, total));
        when(auditEntryMapper.toDto(row)).thenReturn(dto);
        // WHEN
        AuditPageDto page = service.findAuditEvents(AuditQueryDto.builder().sort("actor_name,desc")
                .q("needle").offset(offset).limit(1).build());
        // THEN
        assertThat(page.getItems()).containsExactly(dto);
        assertThat(page.getTotal()).isEqualTo(total);
        assertThat(page.getNextOffset()).isEqualTo(next);
        assertThat(page.isSortApplied()).isTrue();
        verify(repository).findAll(any(Specification.class), eq(request));
        verify(auditEntryMapper).toDto(row);
        verifyNoMoreInteractions(repository, auditEntryMapper);
    }

    /** Verifies mapping does not reorder the selected database page. */
    @Test
    @DisplayName("Only selected audit entries are mapped in database order")
    void findAuditEvents_multipleRows_mapsOnlySelectedRowsInOrder() {
        // GIVEN
        AuditEntry first = new AuditEntry();
        AuditEntry second = new AuditEntry();
        AuditEntryDto firstDto = AuditEntryDto.builder().eventId("first").build();
        AuditEntryDto secondDto = AuditEntryDto.builder().eventId("second").build();
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(first, second)));
        when(auditEntryMapper.toDto(first)).thenReturn(firstDto);
        when(auditEntryMapper.toDto(second)).thenReturn(secondDto);
        // WHEN
        AuditPageDto page = service.findAuditEvents(AuditQueryDto.builder().build());
        // THEN
        assertThat(page.getItems()).containsExactly(firstDto, secondDto);
        assertThat(page.getTotal()).isEqualTo(2);
        assertThat(page.getNextOffset()).isNull();
        verify(auditEntryMapper).toDto(first);
        verify(auditEntryMapper).toDto(second);
        verifyNoMoreInteractions(auditEntryMapper);
    }

    /** Verifies audit cannot be queried without tenant identity. */
    @Test
    @DisplayName("Missing organization fails before reading or mapping audit entries")
    void findAuditEvents_missingOrganization_throwsForbidden() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        // WHEN
        BackofficeException exception = assertThrows(BackofficeException.class, () -> service.findAuditEvents(null));
        // THEN
        assertThat(exception.getMessage()).isEqualTo("Organization context is required");
        verifyNoInteractions(repository, auditEntryMapper);
    }

    /** Verifies invalid ordering is rejected before repository access. */
    @Test
    @DisplayName("Unknown sort fails before reading or mapping audit entries")
    void findAuditEvents_unknownSort_throwsIllegalArgument() {
        // GIVEN
        AuditQueryDto query = AuditQueryDto.builder().sort("unknown").build();
        // WHEN
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> service.findAuditEvents(query));
        // THEN
        assertThat(exception.getMessage()).isEqualTo("Invalid audit sort: unknown");
        verifyNoInteractions(repository, auditEntryMapper);
    }

    /** Verifies persistence failures are not converted to empty successes. */
    @Test
    @DisplayName("Repository failures propagate without mapping")
    void findAuditEvents_repositoryFailure_propagatesException() {
        // GIVEN
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenThrow(new DataAccessResourceFailureException("Audit store unavailable"));
        // WHEN
        DataAccessResourceFailureException exception = assertThrows(DataAccessResourceFailureException.class,
                () -> service.findAuditEvents(null));
        // THEN
        assertThat(exception.getMessage()).isEqualTo("Audit store unavailable");
        verifyNoInteractions(auditEntryMapper);
    }
}
