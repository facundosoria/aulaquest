package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportTemplateDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.entities.ReportTemplate;
import ar.edu.utn.frc.tup.p4.reporting.mappers.ReportTemplateMapper;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ReportTemplateRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.CourseOrganizationRegistrar;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.access.impl.ReportScopeResolverImpl;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPeriodResolver;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The service keeps the templates private to their owner: every query filters
 * by the caller, a template of someone else answers 404 as if it did not
 * exist, and the course of a template is authorized before it is stored.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
class ReportTemplateServiceImplTest {

    private static final String OWNER = "usr-professor-1";
    private static final UUID ORGANIZATION = UUID.fromString("10000000-0000-4000-8000-000000000001");

    @Mock
    private ReportTemplateRepository reportTemplateRepository;

    @Mock
    private ReportTemplateCourseGuard courseGuard;

    @Mock
    private ReportPeriodResolver periodResolver;

    @Mock
    private ObjectProvider<ReportPeriodResolver> periodResolverProvider;

    private PlatformTransactionManager transactionManager;

    private ReportTemplateMapper mapper;

    private ReportTemplateServiceImpl service;

    @BeforeEach
    void setUp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
        mapper = new ReportTemplateMapper(objectMapper);
        lenient().when(periodResolverProvider.getIfAvailable()).thenReturn(periodResolver);
        transactionManager = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {
            }

            @Override
            protected void doCommit(DefaultTransactionStatus status) {
            }

            @Override
            protected void doRollback(DefaultTransactionStatus status) {
            }
        };
        service = new ReportTemplateServiceImpl(reportTemplateRepository, courseGuard, mapper,
                periodResolverProvider, transactionManager);
    }

    @AfterEach
    void cleanUpOrganizationContext() {
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
    }

    private static ReportTemplateDto request(String templateCourse, String configCourse) {
        ReportConfigDto config = ReportConfigDto.builder().courseId(configCourse)
                .metrics(List.of(ReportMetric.APPROVAL_RATE)).build();
        return ReportTemplateDto.builder().name("  Weekly approval ").courseId(templateCourse).config(config).build();
    }

    private void givenSaveAssignsId(long id) {
        when(reportTemplateRepository.save(any(ReportTemplate.class))).thenAnswer(invocation -> {
            ReportTemplate saved = invocation.getArgument(0);
            saved.setId(id);
            return saved;
        });
    }

    private ReportTemplate stored(long id, String ownerId, String courseId) {
        ReportTemplate entity = mapper.toEntity(ownerId, request(courseId, courseId));
        entity.setId(id);
        entity.setOrganizationId(ORGANIZATION);
        entity.setName("Weekly approval");
        return entity;
    }

    // ------------------------------------------------------------- create

    @Test
    @DisplayName("A template of an own course is authorized first and then saved for the caller")
    void create_ownCourse_authorizesBeforeSavingForTheCaller() {
        // GIVEN
        givenSaveAssignsId(7L);

        // WHEN
        ReportTemplateDto created = service.create(OWNER, request("C-1", "C-1"));

        // THEN
        InOrder order = inOrder(courseGuard, reportTemplateRepository);
        order.verify(courseGuard).authorize("C-1");
        ArgumentCaptor<ReportTemplate> saved = ArgumentCaptor.forClass(ReportTemplate.class);
        order.verify(reportTemplateRepository).save(saved.capture());
        assertEquals(OWNER, saved.getValue().getOwnerId());
        assertEquals("Weekly approval", saved.getValue().getName());
        assertEquals("C-1", saved.getValue().getCourseId());
        assertEquals(7L, created.getId());
        assertFalse(created.isFavorite());
    }

    @Test
    @DisplayName("Creating a template with a period shorter than SYS-05 min_days is rejected")
    void create_periodShorterThanMinDays_isRejectedAndSavesNothing() {
        // GIVEN
        LocalDate from = LocalDate.of(2026, 10, 10);
        LocalDate to = LocalDate.of(2026, 10, 12);
        ReportConfigDto config = ReportConfigDto.builder()
                .courseId("C-1")
                .metrics(List.of(ReportMetric.APPROVAL_RATE))
                .from(from)
                .to(to)
                .build();
        ReportTemplateDto request = ReportTemplateDto.builder()
                .name("Short window")
                .courseId("C-1")
                .config(config)
                .build();
        when(periodResolver.resolve(from, to)).thenThrow(new BusinessRuleViolationException(
                BackofficeErrorCode.BACKOFFICE_REPORT_PERIOD_INVALID,
                Map.of("days", 3L, "min", 7),
                "The period covers 3 days and the minimum is 7"));

        // WHEN
        Executable creating = () -> service.create(OWNER, request);

        // THEN
        assertThrows(BusinessRuleViolationException.class, creating);
        verify(reportTemplateRepository, never()).save(any());
    }

    @Test
    @DisplayName("Updating a template with a period longer than SYS-05 max_days is rejected")
    void update_periodLongerThanMaxDays_isRejectedAndSavesNothing() {
        // GIVEN
        ReportTemplate existing = stored(7L, OWNER, "C-1");
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER))
                .thenReturn(Optional.of(existing));
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 10, 1);
        ReportConfigDto config = ReportConfigDto.builder()
                .courseId("C-1")
                .metrics(List.of(ReportMetric.APPROVAL_RATE))
                .from(from)
                .to(to)
                .build();
        ReportTemplateDto replacement = ReportTemplateDto.builder()
                .name("Long window")
                .courseId("C-1")
                .config(config)
                .build();
        when(periodResolver.resolve(from, to)).thenThrow(new BusinessRuleViolationException(
                BackofficeErrorCode.BACKOFFICE_REPORT_PERIOD_TOO_LONG,
                Map.of("days", 274L, "max", 180),
                "The period covers 274 days and the maximum is 180"));

        // WHEN
        Executable updating = () -> service.update(OWNER, 7L, replacement);

        // THEN
        assertThrows(BusinessRuleViolationException.class, updating);
        verify(reportTemplateRepository, never()).save(any());
    }

    @Test
    @DisplayName("The id and the owner of the request are ignored: the server decides them")
    void create_requestWithIdAndFavorite_ignoresTheIdAndKeepsTheFavorite() {
        // GIVEN: the id the entity has at the moment it is saved, before the database assigns one
        AtomicReference<Long> idAtSave = new AtomicReference<>(-1L);
        when(reportTemplateRepository.save(any(ReportTemplate.class))).thenAnswer(invocation -> {
            ReportTemplate saved = invocation.getArgument(0);
            idAtSave.set(saved.getId());
            saved.setId(7L);
            return saved;
        });
        ReportTemplateDto request = request("C-1", "C-1");
        request.setId(99L);
        request.setFavorite(true);

        // WHEN
        ReportTemplateDto created = service.create(OWNER, request);

        // THEN
        assertNull(idAtSave.get());
        assertEquals(7L, created.getId());
        assertTrue(created.isFavorite());
    }

    @Test
    @DisplayName("A template of the platform, with no course, is authorized as the platform scope")
    void create_platformTemplate_authorizesTheNullCourse() {
        // GIVEN
        givenSaveAssignsId(8L);

        // WHEN
        ReportTemplateDto created = service.create(OWNER, request(null, null));

        // THEN
        verify(courseGuard).authorize(null);
        assertNull(created.getCourseId());
    }

    @Test
    @DisplayName("When only the configuration names the course, both end up with it")
    void create_courseOnlyInTheConfig_usesItForBoth() {
        // GIVEN
        givenSaveAssignsId(9L);

        // WHEN
        ReportTemplateDto created = service.create(OWNER, request(null, "C-1"));

        // THEN
        verify(courseGuard).authorize("C-1");
        assertEquals("C-1", created.getCourseId());
        assertEquals("C-1", created.getConfig().getCourseId());
    }

    @Test
    @DisplayName("When only the template names the course, the configuration gets it too")
    void create_courseOnlyInTheTemplate_copiesItToTheConfig() {
        // GIVEN
        givenSaveAssignsId(10L);

        // WHEN
        ReportTemplateDto created = service.create(OWNER, request("C-2", null));

        // THEN
        verify(courseGuard).authorize("C-2");
        assertEquals("C-2", created.getConfig().getCourseId());
    }

    @Test
    @DisplayName("A course the caller may not use is denied and nothing is saved")
    void create_foreignCourse_isDeniedAndNothingIsSaved() {
        // GIVEN
        doThrow(new AccessDeniedException("denied")).when(courseGuard).authorize("C-9");
        ReportTemplateDto request = request("C-9", "C-9");

        // WHEN
        Executable creating = () -> service.create(OWNER, request);

        // THEN
        assertThrows(AccessDeniedException.class, creating);
        verify(reportTemplateRepository, never()).save(any());
    }

    @Test
    @DisplayName("A template and a configuration that name different courses are rejected")
    void create_templateAndConfigWithDifferentCourses_isRejected() {
        // GIVEN
        ReportTemplateDto request = request("C-1", "C-2");

        // WHEN
        Executable creating = () -> service.create(OWNER, request);

        // THEN
        assertThrows(IllegalArgumentException.class, creating);
        verifyNoInteractions(courseGuard, reportTemplateRepository);
    }

    @Test
    @DisplayName("A blank course is rejected: the platform is null, never an empty text")
    void create_blankCourse_isRejected() {
        // GIVEN
        ReportTemplateDto request = request("   ", "   ");

        // WHEN
        Executable creating = () -> service.create(OWNER, request);

        // THEN
        assertThrows(IllegalArgumentException.class, creating);
        verifyNoInteractions(courseGuard, reportTemplateRepository);
    }

    @Test
    @DisplayName("Without an owner nothing is created")
    void create_blankOwner_isRejected() {
        // GIVEN
        ReportTemplateDto request = request("C-1", "C-1");

        // WHEN
        Executable creating = () -> service.create("  ", request);

        // THEN
        assertThrows(IllegalArgumentException.class, creating);
        verifyNoInteractions(courseGuard, reportTemplateRepository);
    }

    @Test
    @DisplayName("A missing request is rejected as a bad request, not as a NullPointerException")
    void create_nullRequest_isRejected() {
        // GIVEN
        ReportTemplateDto request = null;

        // WHEN
        Executable creating = () -> service.create(OWNER, request);

        // THEN
        assertThrows(IllegalArgumentException.class, creating);
        verifyNoInteractions(courseGuard, reportTemplateRepository);
    }

    @Test
    @DisplayName("A null owner is rejected before the request is even looked at")
    void create_nullOwner_isRejected() {
        // GIVEN
        ReportTemplateDto request = request("C-1", "C-1");

        // WHEN
        Executable creating = () -> service.create(null, request);

        // THEN
        assertThrows(IllegalArgumentException.class, creating);
        verifyNoInteractions(courseGuard, reportTemplateRepository);
    }

    @Test
    @DisplayName("A null template name is rejected")
    void create_nullName_isRejected() {
        // GIVEN
        ReportTemplateDto request = request("C-1", "C-1");
        request.setName(null);

        // WHEN
        Executable creating = () -> service.create(OWNER, request);

        // THEN
        assertThrows(IllegalArgumentException.class, creating);
        verifyNoInteractions(courseGuard, reportTemplateRepository);
    }

    @Test
    @DisplayName("A blank template name is rejected")
    void create_blankName_isRejected() {
        // GIVEN
        ReportTemplateDto request = request("C-1", "C-1");
        request.setName("   ");

        // WHEN
        Executable creating = () -> service.create(OWNER, request);

        // THEN
        assertThrows(IllegalArgumentException.class, creating);
        verifyNoInteractions(courseGuard, reportTemplateRepository);
    }

    @Test
    @DisplayName("A missing configuration is rejected")
    void create_nullConfig_isRejected() {
        // GIVEN
        ReportTemplateDto request = ReportTemplateDto.builder()
                .name("Weekly approval").courseId("C-1").config(null).build();

        // WHEN
        Executable creating = () -> service.create(OWNER, request);

        // THEN
        assertThrows(IllegalArgumentException.class, creating);
        verifyNoInteractions(courseGuard, reportTemplateRepository);
    }

    @Test
    @DisplayName("A configuration with null lists is stored with empty lists")
    void create_configWithNullLists_defaultsToEmpty() {
        // GIVEN
        givenSaveAssignsId(11L);
        ReportConfigDto config = ReportConfigDto.builder().courseId("C-1")
                .metrics(null).groupBy(null).riskLevels(null).build();
        ReportTemplateDto request = ReportTemplateDto.builder()
                .name("Weekly approval").courseId("C-1").config(config).build();

        // WHEN
        ReportTemplateDto created = service.create(OWNER, request);

        // THEN
        assertEquals(List.of(), created.getConfig().getMetrics());
        assertEquals(List.of(), created.getConfig().getGroupBy());
        assertEquals(List.of(), created.getConfig().getRiskLevels());
    }

    private TeacherMembershipPort useRealGestorCourseGuard(boolean managed) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                OWNER, null, List.of(new SimpleGrantedAuthority("ROLE_GESTOR"))));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION.toString());
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", "839ebd60-e192-525e-bbe0-246d3034e8c2");
        request.addHeader("X-User-Roles", "GESTOR");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        TeacherMembershipPort membership = mock(TeacherMembershipPort.class);
        CourseOrganizationRepository courses = mock(CourseOrganizationRepository.class);
        CourseOrganization association = new CourseOrganization();
        association.setCourseId("C-1");
        association.setOrganizationId(ORGANIZATION);
        lenient().when(courses.findById("C-1")).thenReturn(Optional.of(association));
        lenient().when(membership.isManager("C-1", OWNER, ORGANIZATION.toString())).thenReturn(managed);
        TenantContext tenantContext = mock(TenantContext.class);
        AuthzProperties properties = new AuthzProperties();
        properties.getHeaders().setPrincipalType("X-Principal-Type");
        properties.getHeaders().setUserId("X-User-Id");
        properties.getHeaders().setOrganizationId(OrganizationContext.ORGANIZATION_HEADER);
        properties.getHeaders().setRoles("X-User-Roles");
        ReportScopeResolverImpl resolver = new ReportScopeResolverImpl(membership, tenantContext, courses,
                mock(CourseOrganizationRegistrar.class), mock(PermissionEvaluator.class), properties);
        service = new ReportTemplateServiceImpl(reportTemplateRepository,
                new ReportTemplateCourseGuard(resolver, tenantContext), mapper, periodResolverProvider, transactionManager);
        return membership;
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "update"})
    @DisplayName("GESTOR can create or update templates when T02 confirms management")
    void save_gestorManagedCourse_savesTemplate(String operation) {
        // GIVEN
        TeacherMembershipPort membership = useRealGestorCourseGuard(true);
        givenSaveAssignsId(7L);
        if ("update".equals(operation)) {
            when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER))
                    .thenReturn(Optional.of(stored(7L, OWNER, "C-1")));
        }

        // WHEN
        ReportTemplateDto result = "create".equals(operation) ? service.create(OWNER, request("C-1", "C-1"))
                : service.update(OWNER, 7L, request("C-1", "C-1"));

        // THEN
        assertEquals("C-1", result.getCourseId());
        verify(membership).isManager("C-1", OWNER, ORGANIZATION.toString());
        verify(reportTemplateRepository).save(any(ReportTemplate.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "update"})
    @DisplayName("GESTOR cannot create or update templates without a T02 management assignment")
    void save_gestorUnmanagedCourse_deniesWithoutSaving(String operation) {
        // GIVEN
        TeacherMembershipPort membership = useRealGestorCourseGuard(false);
        if ("update".equals(operation)) {
            when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER))
                    .thenReturn(Optional.of(stored(7L, OWNER, "C-1")));
        }

        // WHEN
        AccessDeniedException denied = assertThrows(AccessDeniedException.class, () -> {
            if ("create".equals(operation)) {
                service.create(OWNER, request("C-1", "C-1"));
            } else {
                service.update(OWNER, 7L, request("C-1", "C-1"));
            }
        });

        // THEN
        assertEquals("The report is not available for this course", denied.getMessage());
        verify(membership).isManager("C-1", OWNER, ORGANIZATION.toString());
        verify(reportTemplateRepository, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"delete", "favorite"})
    @DisplayName("GESTOR can delete or favorite owned templates without rechecking course membership")
    void management_gestorOwnedTemplate_keepsOwnerOnlyContract(String operation) {
        // GIVEN
        TeacherMembershipPort membership = useRealGestorCourseGuard(false);
        ReportTemplate existing = stored(7L, OWNER, "C-1");
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER))
                .thenReturn(Optional.of(existing));
        if ("favorite".equals(operation)) {
            when(reportTemplateRepository.save(existing)).thenReturn(existing);
        }

        // WHEN
        if ("delete".equals(operation)) {
            service.delete(OWNER, 7L);
        } else {
            assertTrue(service.updateFavorite(OWNER, 7L, true).isFavorite());
        }

        // THEN
        verifyNoInteractions(membership);
        if ("delete".equals(operation)) {
            verify(reportTemplateRepository).delete(existing);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"delete", "favorite"})
    @DisplayName("GESTOR cannot delete or favorite another owner's template")
    void management_gestorForeignOwner_returnsNotFound(String operation) {
        // GIVEN
        TeacherMembershipPort membership = useRealGestorCourseGuard(true);
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER))
                .thenReturn(Optional.empty());

        // WHEN
        ResponseStatusException denied = assertThrows(ResponseStatusException.class, () -> {
            if ("delete".equals(operation)) {
                service.delete(OWNER, 7L);
            } else {
                service.updateFavorite(OWNER, 7L, true);
            }
        });

        // THEN
        assertEquals(HttpStatus.NOT_FOUND, denied.getStatusCode());
        verify(reportTemplateRepository, never()).save(any());
        verify(reportTemplateRepository, never()).delete(any());
        verifyNoInteractions(membership);
    }

    // --------------------------------------------------------------- list

    @Test
    @DisplayName("The list asks only for the templates of the caller")
    void list_caller_returnsOnlyTheirTemplates() {
        // GIVEN
        when(reportTemplateRepository.findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER))
                .thenReturn(List.of(stored(1L, OWNER, "C-1"), stored(2L, OWNER, null)));

        // WHEN
        List<ReportTemplateDto> templates = service.list(OWNER);

        // THEN
        assertEquals(List.of(1L, 2L), templates.stream().map(ReportTemplateDto::getId).toList());
        verify(courseGuard, times(2)).applyOrganizationScope();
        verify(courseGuard).authorizeUnapplied("C-1");
        verify(courseGuard).authorizeUnapplied(null);
    }

    @Test
    @DisplayName("A template with a metric that left the allow-list is left out, not the whole list")
    void list_templateWithARetiredMetric_isLeftOutAndTheRestIsReturned() {
        // GIVEN: a stale template must not hide a later valid template of the same course
        ReportTemplate retired = stored(2L, OWNER, "C-1");
        ((ArrayNode) retired.getConfig().get("metrics")).add("RETIRED_METRIC");
        when(reportTemplateRepository.findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER))
                .thenReturn(List.of(retired, stored(1L, OWNER, "C-1"), stored(3L, OWNER, null)));

        // WHEN
        List<ReportTemplateDto> templates = service.list(OWNER);

        // THEN
        assertEquals(List.of(1L, 3L), templates.stream().map(ReportTemplateDto::getId).toList());
    }

    @Test
    @DisplayName("Listing authorizes each distinct course once, including denied courses")
    void list_repeatedAllowedAndDeniedCourses_authorizesEachDistinctCourseOnce() {
        // GIVEN
        lenient().doThrow(new AccessDeniedException("denied")).when(courseGuard).authorizeUnapplied("C-9");
        when(reportTemplateRepository.findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER))
                .thenReturn(List.of(stored(1L, OWNER, "C-1"), stored(2L, OWNER, "C-1"),
                        stored(3L, OWNER, "C-2"), stored(4L, OWNER, "C-9"), stored(5L, OWNER, "C-9")));

        // WHEN
        List<ReportTemplateDto> templates = service.list(OWNER);

        // THEN
        assertEquals(List.of(1L, 2L, 3L), templates.stream().map(ReportTemplateDto::getId).toList());
        verify(courseGuard).authorizeUnapplied("C-1");
        verify(courseGuard).authorizeUnapplied("C-2");
        verify(courseGuard).authorizeUnapplied("C-9");
    }

    @Test
    @DisplayName("Authorization memoization is local to one list invocation and null courses retain their behavior")
    void list_separateInvocationsAndNullCourses_doesNotShareAuthorizationCache() {
        // GIVEN
        when(reportTemplateRepository.findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER))
                .thenReturn(List.of(stored(1L, OWNER, "C-1"), stored(2L, OWNER, "C-1"),
                        stored(3L, OWNER, null), stored(4L, OWNER, null)));

        // WHEN
        service.list(OWNER);
        service.list(OWNER);

        // THEN
        verify(courseGuard, times(2)).authorizeUnapplied("C-1");
        verify(courseGuard, times(4)).authorizeUnapplied(null);
    }

    @Test
    @DisplayName("List authorizes outside read-only transactions and re-queries with only prior decisions")
    void list_coursesChangeBetweenReads_excludesNewCoursesWithoutAuthorizingInTransaction()
            throws NoSuchMethodException {
        // GIVEN
        ReportTemplate allowed = stored(1L, OWNER, "C-1");
        when(reportTemplateRepository.findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER))
                .thenAnswer(invocation -> {
                    assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                    assertTrue(TransactionSynchronizationManager.isCurrentTransactionReadOnly());
                    return List.of(allowed, stored(2L, OWNER, "C-1"));
                }).thenAnswer(invocation -> {
                    assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                    assertTrue(TransactionSynchronizationManager.isCurrentTransactionReadOnly());
                    return List.of(allowed, stored(3L, OWNER, "C-9"), stored(4L, OWNER, null));
                });
        doAnswer(invocation -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            return null;
        }).when(courseGuard).authorizeUnapplied("C-1");

        // WHEN
        List<ReportTemplateDto> result = service.list(OWNER);

        // THEN
        assertEquals(Propagation.NOT_SUPPORTED,
                ReportTemplateServiceImpl.class.getMethod("list", String.class)
                        .getAnnotation(Transactional.class).propagation());
        assertEquals(List.of(1L), result.stream().map(ReportTemplateDto::getId).toList());
        InOrder order = inOrder(reportTemplateRepository, courseGuard);
        order.verify(courseGuard).applyOrganizationScope();
        order.verify(reportTemplateRepository)
                .findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER);
        order.verify(courseGuard).authorizeUnapplied("C-1");
        order.verify(courseGuard).applyOrganizationScope();
        order.verify(reportTemplateRepository)
                .findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER);
        verify(courseGuard, never()).authorizeUnapplied("C-9");
        verify(courseGuard, never()).authorizeUnapplied(null);
    }

    @Test
    @DisplayName("Denied platform templates are omitted while authorized course templates remain readable")
    void list_platformScopeDenied_returnsOnlyAuthorizedCourseTemplates() {
        // GIVEN
        when(reportTemplateRepository.findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER))
                .thenReturn(List.of(stored(1L, OWNER, null), stored(2L, OWNER, "C-1")));
        doThrow(new AccessDeniedException("denied")).when(courseGuard).authorizeUnapplied(null);

        // WHEN
        List<ReportTemplateDto> result = service.list(OWNER);

        // THEN
        assertEquals(List.of(2L), result.stream().map(ReportTemplateDto::getId).toList());
        verify(courseGuard).authorizeUnapplied(null);
        verify(courseGuard).authorizeUnapplied("C-1");
    }

    @Test
    @DisplayName("An authorization state failure logs a warning with the course and template identifiers")
    void list_authorizationStateFailure_warnsAndLeavesOutOnlyThatCourse() {
        // GIVEN
        when(reportTemplateRepository.findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER))
                .thenReturn(List.of(stored(1L, OWNER, "C-9"), stored(2L, OWNER, "C-9"),
                        stored(3L, OWNER, "C-1")));
        doThrow(new IllegalStateException("membership unavailable")).when(courseGuard).authorizeUnapplied("C-9");
        Logger logger = (Logger) LoggerFactory.getLogger(ReportTemplateServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            // WHEN
            List<ReportTemplateDto> result = service.list(OWNER);

            // THEN
            assertEquals(List.of(3L), result.stream().map(ReportTemplateDto::getId).toList());
            assertEquals(1, appender.list.size());
            assertEquals(Level.WARN, appender.list.getFirst().getLevel());
            assertEquals("Template 1 for course C-9 is left out of the list: membership unavailable",
                    appender.list.getFirst().getFormattedMessage());
            verify(courseGuard).authorizeUnapplied("C-9");
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    // ------------------------------------------------------------- update

    @Test
    @DisplayName("An own template is replaced after the new course is authorized")
    void update_ownTemplate_authorizesAndReplacesIt() {
        // GIVEN
        ReportTemplate existing = stored(7L, OWNER, "C-1");
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER)).thenReturn(Optional.of(existing));
        when(reportTemplateRepository.save(existing)).thenReturn(existing);
        ReportTemplateDto replacement = request("C-2", "C-2");
        replacement.setFavorite(true);

        // WHEN
        ReportTemplateDto updated = service.update(OWNER, 7L, replacement);

        // THEN
        InOrder order = inOrder(courseGuard, reportTemplateRepository);
        order.verify(courseGuard).authorize("C-2");
        order.verify(reportTemplateRepository).save(existing);
        assertEquals(7L, updated.getId());
        assertEquals("C-2", updated.getCourseId());
        assertTrue(updated.isFavorite());
        assertEquals(OWNER, existing.getOwnerId());
    }

    @Test
    @DisplayName("A missing replacement is rejected as a bad request and keeps the stored template")
    void update_nullRequest_isRejectedAndSavesNothing() {
        // GIVEN
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER))
                .thenReturn(Optional.of(stored(7L, OWNER, "C-1")));
        ReportTemplateDto replacement = null;

        // WHEN
        Executable updating = () -> service.update(OWNER, 7L, replacement);

        // THEN
        assertThrows(IllegalArgumentException.class, updating);
        verify(reportTemplateRepository, never()).save(any());
        verify(courseGuard).applyOrganizationScope();
    }

    @Test
    @DisplayName("A template of someone else answers 404, as if it did not exist, and nothing is saved")
    void update_otherOwnersTemplate_returns404AndSavesNothing() {
        // GIVEN: the query filters by owner, so the other owner's row is not found
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER)).thenReturn(Optional.empty());
        ReportTemplateDto replacement = request("C-1", "C-1");

        // WHEN
        Executable updating = () -> service.update(OWNER, 7L, replacement);

        // THEN
        ResponseStatusException error = assertThrows(ResponseStatusException.class, updating);
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        verify(reportTemplateRepository, never()).save(any());
        verify(courseGuard).applyOrganizationScope();
    }

    @Test
    @DisplayName("Moving an own template to a course the caller may not use is denied")
    void update_foreignNewCourse_isDeniedAndKeepsTheStoredTemplate() {
        // GIVEN
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER))
                .thenReturn(Optional.of(stored(7L, OWNER, "C-1")));
        doThrow(new AccessDeniedException("denied")).when(courseGuard).authorize("C-9");
        ReportTemplateDto replacement = request("C-9", "C-9");

        // WHEN
        Executable updating = () -> service.update(OWNER, 7L, replacement);

        // THEN
        assertThrows(AccessDeniedException.class, updating);
        verify(reportTemplateRepository, never()).save(any());
    }

    // ------------------------------------------------------------- delete

    @Test
    @DisplayName("An own template is deleted without asking for the course: the owner can clean up old ones")
    void delete_ownTemplate_deletesItWithoutCheckingTheCourse() {
        // GIVEN
        ReportTemplate existing = stored(7L, OWNER, "C-1");
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER)).thenReturn(Optional.of(existing));

        // WHEN
        service.delete(OWNER, 7L);

        // THEN
        verify(reportTemplateRepository).delete(existing);
        verify(courseGuard, never()).authorize(any());
        verify(courseGuard).applyOrganizationScope();
    }

    @Test
    @DisplayName("A template of someone else cannot be deleted and answers 404")
    void delete_otherOwnersTemplate_returns404AndDeletesNothing() {
        // GIVEN
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER)).thenReturn(Optional.empty());

        // WHEN
        Executable deleting = () -> service.delete(OWNER, 7L);

        // THEN
        ResponseStatusException error = assertThrows(ResponseStatusException.class, deleting);
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        verify(reportTemplateRepository, never()).delete(any());
    }

    // ----------------------------------------------------------- favorite

    @Test
    @DisplayName("Marking a favorite changes only the flag and never asks for the course")
    void setFavorite_ownTemplate_changesOnlyTheFlag() {
        // GIVEN
        ReportTemplate existing = stored(7L, OWNER, "C-1");
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER)).thenReturn(Optional.of(existing));
        when(reportTemplateRepository.save(existing)).thenReturn(existing);

        // WHEN
        ReportTemplateDto updated = service.updateFavorite(OWNER, 7L, true);

        // THEN
        assertTrue(updated.isFavorite());
        verify(courseGuard, never()).authorize(any());
        assertEquals("Weekly approval", updated.getName());
        verify(courseGuard).applyOrganizationScope();
    }

    @Test
    @DisplayName("A template of someone else cannot be marked as favorite and answers 404")
    void setFavorite_otherOwnersTemplate_returns404() {
        // GIVEN
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER)).thenReturn(Optional.empty());

        // WHEN
        Executable marking = () -> service.updateFavorite(OWNER, 7L, true);

        // THEN
        ResponseStatusException error = assertThrows(ResponseStatusException.class, marking);
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        verify(reportTemplateRepository, never()).save(any());
    }

    @Test
    @DisplayName("The list of an owner without templates is empty")
    void list_noTemplates_returnsEmptyList() {
        // GIVEN
        when(reportTemplateRepository.findByOrganizationIdAndOwnerIdOrderByFavoriteDescNameAscIdAsc(ORGANIZATION, OWNER))
                .thenReturn(List.of());

        // WHEN
        List<ReportTemplateDto> templates = service.list(OWNER);

        // THEN
        assertTrue(templates.isEmpty());
    }

    @Test
    @DisplayName("Marking a favorite as false clears the flag")
    void setFavorite_false_clearsTheFlag() {
        // GIVEN
        ReportTemplate existing = stored(7L, OWNER, "C-1");
        existing.setFavorite(true);
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(7L, ORGANIZATION, OWNER)).thenReturn(Optional.of(existing));
        when(reportTemplateRepository.save(existing)).thenReturn(existing);

        // WHEN
        ReportTemplateDto updated = service.updateFavorite(OWNER, 7L, false);

        // THEN
        assertFalse(updated.isFavorite());
    }

    @Test
    @DisplayName("A blank course only in the configuration is rejected")
    void create_blankConfigCourse_isRejected() {
        // GIVEN
        ReportTemplateDto request = request("C-1", "   ");

        // WHEN
        Executable creating = () -> service.create(OWNER, request);

        // THEN
        assertThrows(IllegalArgumentException.class, creating);
        verifyNoInteractions(courseGuard, reportTemplateRepository);
    }

    @Test
    @DisplayName("A template course with surrounding whitespace is trimmed")
    void create_templateCourseWithWhitespace_isTrimmed() {
        // GIVEN
        givenSaveAssignsId(12L);

        // WHEN
        ReportTemplateDto created = service.create(OWNER, request("  C-1  ", null));

        // THEN
        verify(courseGuard).authorize("C-1");
        assertEquals("C-1", created.getCourseId());
        assertEquals("C-1", created.getConfig().getCourseId());
    }
}
