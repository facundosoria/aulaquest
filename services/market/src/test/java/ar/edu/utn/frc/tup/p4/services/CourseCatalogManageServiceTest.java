package ar.edu.utn.frc.tup.p4.services;

import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import ar.edu.utn.frc.tup.p4.clients.LlmCreditMarketClient;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmPoolDto;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.OfferStockConflictException;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogManageDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.mappers.OfferConfigurationMapper;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.services.impl.AiCreditsPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.CourseCatalogManageServiceImpl;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ar.edu.utn.frc.tup.p4.controllers.CourseCatalogManageController;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import ar.edu.utn.frc.tup.p4.services.impl.CatalogOfferRules;
import ar.edu.utn.frc.tup.p4.services.impl.CohortCutoffResolver;
import ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationEditor;
import ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.TtlBoostPolicy;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.hamcrest.Matchers.endsWith;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseCatalogManageServiceTest {

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private BaseTemplateRepository templateRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private CourseMembershipService courseMembershipService;

    @Mock
    private OfferConfigurationMapper configurationMapper;

    @Mock
    private Clock clock;

    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;

    @Mock
    private CatalogOfferNoticeService offerNoticeService;

    @Mock
    private CohortCutoffResolver cutoffResolver;

    @Mock
    private LlmCreditMarketClient llmClient;

    private CourseCatalogManageServiceImpl catalogManageService;

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String PROFESSOR_ID = "201";
    private static final Set<UserRole> PROFESSOR_ROLES = Set.of(UserRole.PROFESSOR);
    private static final Instant FIXED_INSTANT = Instant.parse("2026-09-22T12:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDateTime FIXED_NOW = LocalDateTime.ofInstant(FIXED_INSTANT, UTC);
    private static final LocalDateTime CUTOFF = FIXED_NOW.plusDays(30);

    private static final String EXPIRED_DETAIL =
            "Una oferta vencida no puede reactivarse ni reiniciarse; publique una nueva oferta.";

    private CourseCatalogOfferEntity activeShield;
    private CourseCatalogOfferEntity inactiveShield;

    @BeforeEach
    void setUp() {
        catalogManageService = new CourseCatalogManageServiceImpl(offerRepository,
                new CatalogOfferRules(templateRepository, orderRepository),
                courseMembershipService, configurationMapper, clock, courseMarketAvailabilityService, offerNoticeService,
                new TtlBoostPolicy(false), editor(false), new AiCreditsPolicy(new AiCreditsProperties()), null,
                new TransactionTemplate(mock(PlatformTransactionManager.class)), null);
        lenient().when(clock.instant()).thenReturn(FIXED_INSTANT);
        lenient().when(clock.getZone()).thenReturn(UTC);
        lenient().when(cutoffResolver.currentCutoff(any())).thenReturn(CUTOFF);
        lenient().when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse(any()))
                .thenAnswer(invocation -> Optional.of(BaseTemplateEntity.builder().templateId(invocation.getArgument(0))
                        .itemType(ItemType.SHIELD).active(true).deleted(false).build()));
        LocalDateTime now = FIXED_NOW;

        activeShield = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(1L)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Rúnico")
                .customDescription("Absorbe fallos")
                .coinPrice(350)
                .totalStock(10)
                .availableStock(8)
                .active(true)
                .deleted(false)
                .charges(2)
                .createdAt(now)
                .updatedAt(now)
                .build();

        inactiveShield = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(2L)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo En Reparación")
                .customDescription("Oferta inactiva")
                .coinPrice(500)
                .totalStock(null)
                .availableStock(null)
                .active(false)
                .deleted(false)
                .charges(1)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    @Test
    @DisplayName("CA1 & CA2: El profesor ve todas las ofertas (activas e inactivas) con su stock y estado")
    void shouldReturnAllOffersIncludingInactiveForInstructor() {
        LocalDateTime expiredAt = LocalDateTime.now().minusDays(1);
        activeShield.setPublicationExpiresAt(expiredAt);
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(activeShield, inactiveShield)));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        List<CourseCatalogManageDto> result = catalogManageService.getCourseCatalogForManagement(
                TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), PROFESSOR_ID, PROFESSOR_ROLES
        ).content();

        assertNotNull(result);
        assertEquals(2, result.size());

        CourseCatalogManageDto dtoActive = result.get(0);
        assertTrue(dtoActive.isActive());
        assertTrue(dtoActive.isLimitedStock());
        assertEquals(8, dtoActive.getAvailableStock());
        assertEquals(10, dtoActive.getTotalStock());
        assertEquals(expiredAt, dtoActive.getPublicationExpiresAt());

        CourseCatalogManageDto dtoInactive = result.get(1);
        assertFalse(dtoInactive.isActive());
        assertFalse(dtoInactive.isLimitedStock());

        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.READ), any());
        verify(offerRepository).findAll(anySpec(), any(Pageable.class));
    }

    @Test
    @DisplayName("CA3: El profesor no ve el catálogo si no dicta el curso (403)")
    void shouldThrowExceptionWhenProfessorDoesNotTeachCourse() {
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.READ), any());

        ProfessorNotAssignedToCourseException ex = assertThrows(
                ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), PROFESSOR_ID, PROFESSOR_ROLES)
        );

        assertTrue(ex.getMessage().contains(COURSE_ID));
    }

    @Test
    @DisplayName("Validación de rol: Usuario sin ROLE_PROFESSOR es rechazado con 403")
    void shouldThrowExceptionWhenUserLacksProfessorRole() {
        ProfessorNotAssignedToCourseException ex = assertThrows(
                ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), PROFESSOR_ID, UserRole.fromHeader("ROLE_STUDENT"))
        );

        assertTrue(ex.getMessage().contains("rol de docente"));
    }

    @Test
    @DisplayName("Validación de rol: Acepta rol PROFESSOR sin prefijo ROLE_ (desde Gateway)")
    void shouldAcceptProfessorRoleWithoutPrefix() {
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(activeShield)));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        List<CourseCatalogManageDto> result = catalogManageService.getCourseCatalogForManagement(
                TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), PROFESSOR_ID, UserRole.fromHeader("PROFESSOR")
        ).content();

        assertNotNull(result);
        assertEquals(1, result.size());
    }

    @Test
    @DisplayName("Filtro por tipo: Consulta ofertas filtradas por itemType")
    void shouldFilterByItemTypeWhenProvided() {
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(activeShield)));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        List<CourseCatalogManageDto> result = catalogManageService.getCourseCatalogForManagement(
                TestOrganizations.ORG_A, COURSE_ID, new CatalogListQuery(ItemType.SHIELD, null, null, null, null, 0, 20), PROFESSOR_ID, PROFESSOR_ROLES
        ).content();

        assertEquals(1, result.size());
        assertEquals(ItemType.SHIELD, result.get(0).getItemType());
        verify(offerRepository).findAll(anySpec(), any(Pageable.class));
    }

    private CatalogOfferPublishDto.CatalogOfferPublishDtoBuilder validShieldPublishRequest() {
        return CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Nuevo")
                .coinPrice(300)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .applicableChallenges(ChallengeApplicability.ALL)
                        .build());
    }

    @Test
    @DisplayName("Publish: happy path — persiste nueva oferta con unitsSold=0 y availableStock=totalStock")
    void publishOfferShouldPersistOfferWithInitialStock() {
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        CatalogOfferPublishDto request = validShieldPublishRequest()
                .totalStock(15)
                .build();

        CourseCatalogManageDto result = catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertNotNull(result);
        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        CourseCatalogOfferEntity saved = captor.getValue();
        assertEquals(COURSE_ID, saved.getCourseId());
        assertEquals("tpl-shield-base", saved.getTemplateId());
        assertEquals(ItemType.SHIELD, saved.getItemType());
        assertEquals(15, saved.getTotalStock());
        assertEquals(15, saved.getAvailableStock());
        assertEquals(0, saved.getUnitsSold());
        verify(configurationMapper).applyConfiguration(any(CourseCatalogOfferEntity.class), eq(request.getConfiguration()));
    }

    @Test
    @DisplayName("Publish: a skin offer that loses the race with the auto-seed answers a validation error, not a 500")
    void publishSkinOfferShouldMapTheSeederRaceToAValidationError() {
        when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-skin-robot-red"))
                .thenReturn(Optional.of(BaseTemplateEntity.builder().templateId("tpl-skin-robot-red")
                        .itemType(ItemType.ROBOT_SKIN).defaultCoinPrice(150).active(true).deleted(false).build()));
        org.springframework.dao.DataIntegrityViolationException race =
                new org.springframework.dao.DataIntegrityViolationException("insert failed",
                        new org.hibernate.exception.ConstraintViolationException(
                        "violation", new java.sql.SQLException("unique violation"), "uk_offers_robot_skin_per_course"));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenThrow(race);
        CatalogOfferPublishDto request = CatalogOfferPublishDto.builder()
                .templateId("tpl-skin-robot-red")
                .itemType(ItemType.ROBOT_SKIN)
                .customName("Skin roja")
                .coinPrice(150)
                .build();

        ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException thrown =
                org.junit.jupiter.api.Assertions.assertThrows(
                        ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException.class,
                        () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request,
                                PROFESSOR_ID, PROFESSOR_ROLES));
        org.junit.jupiter.api.Assertions.assertSame(race, thrown.getCause());
        verify(offerRepository).save(any(CourseCatalogOfferEntity.class));
    }

    @Test
    @DisplayName("Publish: another violation of a skin offer is not hidden as 'the course already has this skin'")
    void publishSkinOfferShouldKeepOtherIntegrityViolations() {
        when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-skin-robot-red"))
                .thenReturn(Optional.of(BaseTemplateEntity.builder().templateId("tpl-skin-robot-red")
                        .itemType(ItemType.ROBOT_SKIN).defaultCoinPrice(150).active(true).deleted(false).build()));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("insert failed",
                        new org.hibernate.exception.ConstraintViolationException(
                        "violation", new java.sql.SQLException("unique violation"), "some_other_constraint")));
        CatalogOfferPublishDto request = CatalogOfferPublishDto.builder()
                .templateId("tpl-skin-robot-red")
                .itemType(ItemType.ROBOT_SKIN)
                .customName("Skin roja")
                .coinPrice(150)
                .build();

        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request, PROFESSOR_ID,
                        PROFESSOR_ROLES));
    }

    @Test
    @DisplayName("Publish: an integrity violation of any other offer is not hidden as a skin validation error")
    void publishOtherOfferShouldKeepTheIntegrityViolation() {
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("other"));

        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID,
                        validShieldPublishRequest().build(), PROFESSOR_ID, PROFESSOR_ROLES));
    }

    @Test
    @DisplayName("Publicar con duracion guarda y devuelve el vencimiento de la oferta")
    void publishOfferShouldCalculatePublicationExpiry() {
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CatalogOfferPublishDto request = validShieldPublishRequest().publicationDurationMinutes(60).build();
        CourseCatalogManageDto result = catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertNotNull(result.getPublicationExpiresAt());
        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        assertEquals(captor.getValue().getCreatedAt().plusMinutes(60), result.getPublicationExpiresAt());
        assertEquals(FIXED_NOW.plusMinutes(60), result.getPublicationExpiresAt());
    }

    @Test
    @DisplayName("Update: una oferta vencida no puede reactivarse")
    void updateOfferShouldRejectExpiredOfferReactivation() {
        inactiveShield.setPublicationExpiresAt(FIXED_NOW);
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 2L, COURSE_ID))
                .thenReturn(Optional.of(inactiveShield));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(true).build();

        OfferUpdateNotAllowedException exception = assertThrows(
                OfferUpdateNotAllowedException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 2L, request, PROFESSOR_ID, PROFESSOR_ROLES)
        );

        assertEquals("active", exception.getField());
        assertFalse(inactiveShield.getActive());
        verify(offerRepository, never()).save(any());
    }

    private OfferPublicationEditor editor(boolean ttlBoostEnabled) {
        return new OfferPublicationEditor(new OfferPublicationPolicy(clock), cutoffResolver,
                new TtlBoostPolicy(ttlBoostEnabled), clock);
    }

    private CatalogOfferPublishDto ttlBoostPublishRequest() {
        when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-boost-xp"))
                .thenReturn(Optional.of(BaseTemplateEntity.builder().templateId("tpl-boost-xp")
                        .itemType(ItemType.BOOST_XP).active(true).deleted(false).build()));
        return CatalogOfferPublishDto.builder()
                .templateId("tpl-boost-xp")
                .itemType(ItemType.BOOST_XP)
                .customName("Boost TTL")
                .coinPrice(300)
                .configuration(OfferConfigurationRequestDto.builder()
                        .boostMode(BoostMode.TTL)
                        .build())
                .build();
    }

    private CourseCatalogOfferEntity inactiveTtlBoost() {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(9L).courseId(COURSE_ID).templateId("tpl-boost-xp").itemType(ItemType.BOOST_XP)
                .boostMode(BoostMode.TTL).customName("Boost TTL").coinPrice(300)
                .active(false).deleted(false)
                .build();
    }

    @Test
    @DisplayName("Publish: flag off rejects AI credits with 400 on item_type, nothing saved")
    void publishOfferShouldRejectAiCreditsWhenFlagOff() {
        when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-ai-credits"))
                .thenReturn(Optional.of(BaseTemplateEntity.builder().templateId("tpl-ai-credits")
                        .itemType(ItemType.AI_CREDITS).active(true).deleted(false).build()));
        CatalogOfferPublishDto request = CatalogOfferPublishDto.builder()
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Créditos IA")
                .coinPrice(100)
                .configuration(OfferConfigurationRequestDto.builder().creditsQuantity(50).build())
                .build();

        CatalogValidationException exception = assertThrows(CatalogValidationException.class,
                () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request, PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals("item_type", exception.getField());
        assertEquals("Los créditos de IA todavía no están disponibles.", exception.getMessage());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Publish: flag off rejects a TTL boost with 400 on configuration.boost_mode, nothing saved")
    void publishOfferShouldRejectTtlBoostWhenFlagOff() {
        CatalogOfferPublishDto request = ttlBoostPublishRequest();

        CatalogValidationException exception = assertThrows(CatalogValidationException.class,
                () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request, PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals("configuration.boost_mode", exception.getField());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Publish: flag on accepts a TTL boost")
    void publishOfferShouldAcceptTtlBoostWhenFlagOn() {
        CourseCatalogManageServiceImpl enabledService = new CourseCatalogManageServiceImpl(offerRepository,
                new CatalogOfferRules(templateRepository, orderRepository),
                courseMembershipService, configurationMapper, clock, courseMarketAvailabilityService, offerNoticeService,
                new TtlBoostPolicy(true), editor(true), new AiCreditsPolicy(new AiCreditsProperties()), null,
                new TransactionTemplate(mock(PlatformTransactionManager.class)), null);
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        assertNotNull(enabledService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, ttlBoostPublishRequest(), PROFESSOR_ID, PROFESSOR_ROLES));
        verify(offerRepository).save(any(CourseCatalogOfferEntity.class));
    }

    @Test
    @DisplayName("Update: flag off rejects reactivating a TTL boost with 400 on configuration.boost_mode")
    void updateOfferShouldRejectTtlBoostReactivationWhenFlagOff() {
        CourseCatalogOfferEntity offer = inactiveTtlBoost();
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 9L, COURSE_ID)).thenReturn(Optional.of(offer));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(true).build();
        CatalogValidationException exception = assertThrows(CatalogValidationException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 9L, request, PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals("configuration.boost_mode", exception.getField());
        assertFalse(offer.getActive());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update: flag off does not reject re-sending active=true on an already active TTL boost")
    void updateOfferShouldNotRejectActiveTrueOnAlreadyActiveTtlBoostWhenFlagOff() {
        CourseCatalogOfferEntity offer = inactiveTtlBoost();
        offer.setActive(true);
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 9L, COURSE_ID)).thenReturn(Optional.of(offer));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 9L,
                CatalogOfferUpdateDto.builder().active(true).coinPrice(400).build(), PROFESSOR_ID, PROFESSOR_ROLES);

        assertTrue(offer.getActive());
        assertEquals(400, offer.getCoinPrice());
    }

    @Test
    @DisplayName("Update: flag off still lets a TTL boost be deactivated")
    void updateOfferShouldAllowDeactivatingTtlBoostWhenFlagOff() {
        CourseCatalogOfferEntity offer = inactiveTtlBoost();
        offer.setActive(true);
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 9L, COURSE_ID)).thenReturn(Optional.of(offer));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 9L,
                CatalogOfferUpdateDto.builder().active(false).build(), PROFESSOR_ID, PROFESSOR_ROLES);

        assertFalse(offer.getActive());
    }

    @Test
    @DisplayName("Publish: 403 cuando el usuario no tiene rol de docente")
    void publishOfferShouldThrowWhenUserLacksProfessorRole() {
        CatalogOfferPublishDto request = validShieldPublishRequest().build();

        assertThrows(ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request, PROFESSOR_ID, UserRole.fromHeader("ROLE_STUDENT")));

        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Publish: 403 cuando el docente no está asignado al curso")
    void publishOfferShouldThrowWhenProfessorNotAssigned() {
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.WRITE), any());

        CatalogOfferPublishDto request = validShieldPublishRequest().build();

        assertThrows(ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request, PROFESSOR_ID, PROFESSOR_ROLES));

        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update: actualización parcial — solo cambia el campo enviado")
    void updateOfferShouldChangeOnlyProvidedFields() {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID))
                .thenReturn(Optional.of(activeShield));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(false).build();

        CourseCatalogManageDto result = catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertNotNull(result);
        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        CourseCatalogOfferEntity saved = captor.getValue();
        assertFalse(saved.getActive());
        assertEquals("Escudo Rúnico", saved.getCustomName());
        assertEquals(350, saved.getCoinPrice());
        assertEquals(10, saved.getTotalStock());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Update: sin coin_price conserva un precio legado mayor a 999999")
    void updateOfferShouldKeepLegacyCoinPriceWhenPriceIsOmitted(boolean renameOnly) {
        activeShield.setCoinPrice(1_500_000);
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID))
                .thenReturn(Optional.of(activeShield));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        CatalogOfferUpdateDto request = renameOnly
                ? CatalogOfferUpdateDto.builder().customName("Escudo Renovado").build()
                : CatalogOfferUpdateDto.builder().active(false).build();

        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        assertEquals(1_500_000, captor.getValue().getCoinPrice());
    }

    @Test
    @DisplayName("Update: 403 cuando el docente no está asignado al curso")
    void updateOfferShouldThrowForbiddenWhenNotAssigned() {
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.WRITE), any());

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(false).build();

        assertThrows(ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, request, PROFESSOR_ID, PROFESSOR_ROLES));

        verify(offerRepository, never()).findForUpdate(any(), any(), any());
    }

    @Test
    @DisplayName("Update: 404 cuando el offerId no pertenece al curso o no existe")
    void updateOfferShouldThrowNotFoundForForeignCourseOffer() {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 99L, COURSE_ID)).thenReturn(Optional.empty());

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(false).build();

        assertThrows(CatalogOfferNotFoundException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 99L, request, PROFESSOR_ID, PROFESSOR_ROLES));

        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update: 400 cuando el nuevo totalStock es menor a unitsSold")
    void updateOfferShouldRejectStockBelowUnitsSold() {
        CourseCatalogOfferEntity offerWithSales = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(3L).courseId(COURSE_ID).templateId("tpl-shield-base").itemType(ItemType.SHIELD)
                .customName("Escudo Vendido").coinPrice(300)
                .totalStock(10).availableStock(5).unitsSold(5)
                .active(true).deleted(false).charges(2)
                .build();

        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 3L, COURSE_ID))
                .thenReturn(Optional.of(offerWithSales));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().totalStock(3).build();

        OfferUpdateNotAllowedException ex = assertThrows(OfferUpdateNotAllowedException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 3L, request, PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals("totalStock", ex.getField());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update: cambio de stock ilimitado a finito recalcula availableStock")
    void updateOfferShouldRecomputeAvailableStockFromUnlimitedToFinite() {
        CourseCatalogOfferEntity unlimitedOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(4L).courseId(COURSE_ID).templateId("tpl-life-potion").itemType(ItemType.LIFE)
                .customName("Poción").coinPrice(500)
                .totalStock(null).availableStock(null).unitsSold(2)
                .active(true).deleted(false).livesGranted(1)
                .build();

        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 4L, COURSE_ID)).thenReturn(Optional.of(unlimitedOffer));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().totalStock(10).build();

        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 4L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        assertEquals(10, captor.getValue().getTotalStock());
        assertEquals(8, captor.getValue().getAvailableStock());
    }

    @Test
    @DisplayName("Update: cambio de stock finito a ilimitado deja totalStock y availableStock en null")
    void updateOfferShouldRecomputeAvailableStockFromFiniteToUnlimited() {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(activeShield));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().unlimitedStock(true).build();

        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        assertNull(captor.getValue().getTotalStock());
        assertNull(captor.getValue().getAvailableStock());
    }

    @Test
    @DisplayName("Update: templateId, itemType y las 8 columnas de configuración permanecen inmutables")
    void updateOfferShouldNotMutateIdentityOrConfiguration() {
        CourseCatalogOfferEntity fullyConfigured = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(5L).courseId(COURSE_ID).templateId("tpl-boost-xp").itemType(ItemType.BOOST_XP)
                .customName("Elixir").coinPrice(400)
                .totalStock(10).availableStock(10).unitsSold(0)
                .active(true).deleted(false)
                .multiplier(new BigDecimal("1.50")).boostMode(BoostMode.PER_EXAM)
                .attempts(3).consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .build();

        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 5L, COURSE_ID)).thenReturn(Optional.of(fullyConfigured));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().customName("Elixir Renovado").build();

        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 5L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        CourseCatalogOfferEntity saved = captor.getValue();

        assertEquals("tpl-boost-xp", saved.getTemplateId());
        assertEquals(ItemType.BOOST_XP, saved.getItemType());
        assertNull(saved.getCharges());
        assertNull(saved.getApplicableChallenges());
        assertEquals(new BigDecimal("1.50"), saved.getMultiplier());
        assertEquals(BoostMode.PER_EXAM, saved.getBoostMode());
        assertNull(saved.getDurationMinutes());
        assertEquals(3, saved.getAttempts());
        assertEquals(ConsumptionRule.ALWAYS_CONSUME, saved.getConsumptionRule());
        assertNull(saved.getLivesGranted());
        verify(configurationMapper, never()).applyConfiguration(any(), any());
    }

    @Test
    @DisplayName("Update: itemType en el body es ignorado por la forma del DTO (sin efecto)")
    void updateOfferShouldIgnoreItemTypeInRequestBody() throws Exception {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID))
                .thenReturn(Optional.of(activeShield));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        // Mirrors Spring Boot's default Jackson auto-configuration (FAIL_ON_UNKNOWN_PROPERTIES=false),
        // which is what the real controller endpoint uses to deserialize the request body.
        ObjectMapper objectMapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        CatalogOfferUpdateDto request = objectMapper.readValue(
                "{\"itemType\":\"LIFE\",\"active\":false}", CatalogOfferUpdateDto.class);

        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        assertEquals(ItemType.SHIELD, captor.getValue().getItemType());
    }

    @Test
    @DisplayName("Update: reactivar una oferta vencida (active = true) lanza OfferUpdateNotAllowedException")
    void updateOfferShouldRejectReactivationWhenOfferIsExpired() {
        CourseCatalogOfferEntity expiredOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(6L).courseId(COURSE_ID).templateId("tpl-shield-base").itemType(ItemType.SHIELD)
                .customName("Escudo Vencido").coinPrice(300)
                .active(false).deleted(false).publicationExpiresAt(FIXED_NOW.minusSeconds(1))
                .build();

        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 6L, COURSE_ID)).thenReturn(Optional.of(expiredOffer));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(true).build();

        OfferUpdateNotAllowedException ex = assertThrows(OfferUpdateNotAllowedException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 6L, request, PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals("active", ex.getField());
        assertEquals(EXPIRED_DETAIL, ex.getMessage());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update: reactivar una oferta exactamente en su instante de vencimiento (now == expiresAt) lanza OfferUpdateNotAllowedException")
    void updateOfferShouldRejectReactivationAtExactExpirationBoundary() {
        CourseCatalogOfferEntity boundaryOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(6L).courseId(COURSE_ID).templateId("tpl-shield-base").itemType(ItemType.SHIELD)
                .customName("Escudo Vencido Boundary").coinPrice(300)
                .active(false).deleted(false).publicationExpiresAt(FIXED_NOW)
                .build();

        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 6L, COURSE_ID)).thenReturn(Optional.of(boundaryOffer));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(true).build();

        OfferUpdateNotAllowedException ex = assertThrows(OfferUpdateNotAllowedException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 6L, request, PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals("active", ex.getField());
        assertEquals(EXPIRED_DETAIL, ex.getMessage());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update: desactivar una oferta vencida (active = false) está permitido")
    void updateOfferShouldAllowDeactivatingExpiredOffer() {
        CourseCatalogOfferEntity expiredOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(7L).courseId(COURSE_ID).templateId("tpl-shield-base").itemType(ItemType.SHIELD)
                .customName("Escudo Vencido Activo").coinPrice(300)
                .active(true).deleted(false).publicationExpiresAt(FIXED_NOW.minusMinutes(10))
                .build();

        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 7L, COURSE_ID)).thenReturn(Optional.of(expiredOffer));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(false).build();

        CourseCatalogManageDto result = catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 7L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertNotNull(result);
        assertFalse(result.isActive());
        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        assertFalse(captor.getValue().getActive());
    }

    @Test
    @DisplayName("Update: reactivar una oferta vigente no vencida (active = true) está permitido")
    void updateOfferShouldAllowReactivatingUnexpiredOffer() {
        CourseCatalogOfferEntity unexpiredInactiveOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(8L).courseId(COURSE_ID).templateId("tpl-shield-base").itemType(ItemType.SHIELD)
                .customName("Escudo Vigente Inactivo").coinPrice(300)
                .active(false).deleted(false).publicationExpiresAt(FIXED_NOW.plusMinutes(60))
                .build();

        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 8L, COURSE_ID)).thenReturn(Optional.of(unexpiredInactiveOffer));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(true).build();

        CourseCatalogManageDto result = catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 8L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertNotNull(result);
        assertTrue(result.isActive());
        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        assertTrue(captor.getValue().getActive());
    }

    @Test
    @DisplayName("Update: reactivar una oferta sin TTL (active = true) está permitido")
    void updateOfferShouldAllowReactivatingOfferWithoutTtl() {
        CourseCatalogOfferEntity offerWithoutTtl = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(9L).courseId(COURSE_ID).templateId("tpl-shield-base").itemType(ItemType.SHIELD)
                .customName("Escudo Permanente Inactivo").coinPrice(300)
                .active(false).deleted(false).publicationExpiresAt(null)
                .build();

        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 9L, COURSE_ID)).thenReturn(Optional.of(offerWithoutTtl));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(true).build();

        CourseCatalogManageDto result = catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 9L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertNotNull(result);
        assertTrue(result.isActive());
        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        assertTrue(captor.getValue().getActive());
    }

    @Test
    @DisplayName("US-096: updateOffer - Docente asignado pausa la oferta en su curso con active=false")
    void shouldPauseOfferWhenAssignedProfessor() {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(activeShield));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        CourseCatalogManageDto result = catalogManageService.updateOffer(TestOrganizations.ORG_A,
                COURSE_ID, 1L, deactivation(), PROFESSOR_ID, PROFESSOR_ROLES
        );

        assertNotNull(result);
        assertFalse(result.isActive());
        assertEquals("INACTIVE", result.getStatus());
        verify(offerRepository).save(activeShield);
    }

    @Test
    @DisplayName("US-7362: publishOffer - Rechaza publicar en un mercado deshabilitado sin persistir nada")
    void publishOfferShouldThrowCourseMarketDisabledWhenMarketIsDisabled() {
        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, PROFESSOR_ID);

        assertThrows(CourseMarketDisabledException.class, () -> catalogManageService.publishOffer(TestOrganizations.ORG_A,
                COURSE_ID, validShieldPublishRequest().build(), PROFESSOR_ID, PROFESSOR_ROLES));

        verify(offerRepository, never()).save(any());
        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("US-7362: updateOffer - Rechaza editar precio o stock en un mercado deshabilitado sin persistir nada")
    void updateOfferShouldThrowCourseMarketDisabledWhenMarketIsDisabled() {
        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, PROFESSOR_ID);

        assertThrows(CourseMarketDisabledException.class, () -> catalogManageService.updateOffer(TestOrganizations.ORG_A,
                COURSE_ID, 1L, CatalogOfferUpdateDto.builder().coinPrice(10).build(), PROFESSOR_ID, PROFESSOR_ROLES));

        verify(offerRepository, never()).findForUpdate(any(), any(), any());
        verify(offerRepository, never()).save(any());
        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("US-7362: updateOffer - Rechaza pausar en un mercado deshabilitado, también a un admin")
    void updateOfferPauseShouldThrowCourseMarketDisabledWhenMarketIsDisabledForAdmin() {
        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, "admin-01");

        assertThrows(CourseMarketDisabledException.class, () -> catalogManageService.updateOffer(TestOrganizations.ORG_A,
                COURSE_ID, 1L, deactivation(), "admin-01", Set.of(UserRole.ADMIN)));

        verify(offerRepository, never()).findForUpdate(any(), any(), any());
        verify(offerRepository, never()).save(any());
        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("US-7362: updateOffer - Consulta Cursos antes de tomar el lock de la oferta al pausar")
    void updateOfferPauseShouldCheckTheMarketBeforeLockingTheOffer() {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(activeShield));
        stubSaveAndMapping();

        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, deactivation(), "admin-01",
                Set.of(UserRole.ADMIN));

        InOrder inOrder = inOrder(courseMarketAvailabilityService, offerRepository);
        inOrder.verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, "admin-01");
        inOrder.verify(offerRepository).findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID);
    }

    @Test
    @DisplayName("US-7362: getCourseCatalogForManagement - Rechaza listar si el mercado del curso está deshabilitado")
    void getCourseCatalogForManagementShouldThrowCourseMarketDisabledWhenDisabled() {
        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, PROFESSOR_ID);

        assertThrows(CourseMarketDisabledException.class,
                () -> catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), PROFESSOR_ID, PROFESSOR_ROLES));

        verifyNoInteractions(offerRepository);
        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("US-7362: 503 propaga cuando CourseMarketAvailabilityService lanza CourseServiceUnavailableException")
    void manageEndpoints_propagateCourseServiceUnavailable() {
        doThrow(new CourseServiceUnavailableException())
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, PROFESSOR_ID);

        assertThrows(CourseServiceUnavailableException.class,
                () -> catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), PROFESSOR_ID, PROFESSOR_ROLES));
        assertThrows(CourseServiceUnavailableException.class,
                () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, validShieldPublishRequest().build(), PROFESSOR_ID, PROFESSOR_ROLES));
        assertThrows(CourseServiceUnavailableException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, CatalogOfferUpdateDto.builder().build(), PROFESSOR_ID, PROFESSOR_ROLES));
        assertThrows(CourseServiceUnavailableException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, deactivation(), PROFESSOR_ID, PROFESSOR_ROLES));
    }

    @Test
    @DisplayName("US-7362: orden — mercado deshabilitado gana sobre no asignado o rol no docente")
    void manageEndpoints_disabledCoursePrecedesNotAssigned() {
        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, "unassigned-prof");

        assertThrows(CourseMarketDisabledException.class,
                () -> catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), "unassigned-prof", PROFESSOR_ROLES));
        assertThrows(CourseMarketDisabledException.class,
                () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, validShieldPublishRequest().build(), "unassigned-prof", PROFESSOR_ROLES));
        assertThrows(CourseMarketDisabledException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, CatalogOfferUpdateDto.builder().build(), "unassigned-prof", PROFESSOR_ROLES));
        assertThrows(CourseMarketDisabledException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, deactivation(), "unassigned-prof", PROFESSOR_ROLES));

        verifyNoInteractions(courseMembershipService);
        verify(offerRepository, never()).findForUpdate(any(), any(), any());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("US-096: updateOffer - Lanza ProfessorNotAssignedToCourseException si docente no asignado pausa la oferta")
    void shouldThrowWhenProfessorNotAssignedPausesOffer() {
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq("202"), eq(CourseAccessLevel.WRITE), any());

        assertThrows(
                ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, deactivation(), "202", Set.of(UserRole.PROFESSOR))
        );
    }

    @Test
    @DisplayName("US-5214 T02: un servicio con MS no pausa una oferta: updateOffer no lo trata como administrador ni docente")
    void updateOffer_serviceMsCannotPause() {
        assertThrows(ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, deactivation(), "svc-01", Set.of(UserRole.MS)));

        verifyNoInteractions(courseMembershipService);
        verify(offerRepository, never()).save(any(CourseCatalogOfferEntity.class));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", " , "})
    @DisplayName("US-5214 T02: una cabecera de roles vacía ya no saltea el chequeo de rol docente")
    void getCourseCatalogForManagement_shouldDenyBlankHeader(String rolesHeader) {
        lenient().when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        assertThrows(
                ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), PROFESSOR_ID, UserRole.fromHeader(rolesHeader))
        );

        verify(courseMembershipService, never()).requireCourseStaff(any(), any(), any(), any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    @DisplayName("US-5214 T02: publicar con la cabecera de roles vacía responde 403 y no guarda nada")
    void publishOffer_shouldDenyBlankHeader(String rolesHeader) {
        CatalogOfferPublishDto request = validShieldPublishRequest().build();

        assertThrows(ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request, PROFESSOR_ID, UserRole.fromHeader(rolesHeader)));

        verifyNoInteractions(courseMembershipService);
        verify(offerRepository, never()).save(any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    @DisplayName("US-5214 T02: editar con la cabecera de roles vacía responde 403 y no guarda nada")
    void updateOffer_shouldDenyBlankHeader(String rolesHeader) {
        lenient().when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID))
                .thenReturn(Optional.of(activeShield));
        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().active(false).build();

        assertThrows(ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, request, PROFESSOR_ID, UserRole.fromHeader(rolesHeader)));

        verifyNoInteractions(courseMembershipService);
        verify(offerRepository, never()).save(any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    @DisplayName("US-5214 T02: sin userId no se saltea el chequeo de asignación al listar")
    void getCourseCatalogForManagement_shouldDenyBlankUserId(String userId) {
        lenient().when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        assertThrows(
                ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), userId, PROFESSOR_ROLES)
        );

        verify(courseMembershipService, never()).requireCourseStaff(any(), any(), any(), any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    @DisplayName("US-5214 T02: sin userId no se publica")
    void publishOffer_shouldDenyBlankUserId(String userId) {
        CatalogOfferPublishDto request = validShieldPublishRequest().build();

        assertThrows(ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request, userId, PROFESSOR_ROLES));

        verify(offerRepository, never()).save(any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    @DisplayName("US-5214 T02: un docente sin userId no pausa una oferta del curso")
    void updateOffer_shouldDenyBlankUserIdForProfessor(String userId) {
        lenient().when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID))
                .thenReturn(Optional.of(activeShield));

        assertThrows(
                ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A,
                        COURSE_ID, 1L, deactivation(), userId, Set.of(UserRole.PROFESSOR))
        );

        verify(offerRepository, never()).save(any(CourseCatalogOfferEntity.class));
    }

    @Test
    @DisplayName("US-5214 T02: una cabecera con solo roles desconocidos se sigue denegando")
    void getCourseCatalogForManagement_shouldDenyUnknownRolesOnly() {
        assertThrows(
                ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), PROFESSOR_ID, UserRole.fromHeader("NOT_ADMIN"))
        );

        verify(courseMembershipService, never()).requireCourseStaff(any(), any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"NOT_ADMIN", "SYSTEMS", "GESTORA"})
    @DisplayName("US-5214 T01: updateOffer rechaza valores que solo contienen un rol administrativo")
    void updateOffer_shouldRejectSubstringAdmin(String rolesHeader) {
        assertThrows(
                ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, deactivation(), "user-01", UserRole.fromHeader(rolesHeader))
        );

        verify(offerRepository, never()).save(any(CourseCatalogOfferEntity.class));
    }

    @Test
    @DisplayName("US-5214 T01: PROFESSOR, SYSTEMS no saltea el chequeo de asignación del curso")
    void updateOffer_shouldRunInstructorCheckForSubstringMs() {
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq("202"), eq(CourseAccessLevel.WRITE), any());

        assertThrows(
                ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.updateOffer(TestOrganizations.ORG_A,
                        COURSE_ID, 1L, deactivation(), "202", UserRole.fromHeader("PROFESSOR, SYSTEMS"))
        );

        verify(offerRepository, never()).save(any(CourseCatalogOfferEntity.class));
    }

    @Test
    @DisplayName("US-5214 T01: NOT_PROFESSOR no es un rol docente")
    void validateProfessorAccess_shouldRejectSubstringProfessor() {
        lenient().when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        assertThrows(
                ProfessorNotAssignedToCourseException.class,
                () -> catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), PROFESSOR_ID, UserRole.fromHeader("NOT_PROFESSOR"))
        );
    }

    @Test
    @DisplayName("US-5214 T01: ROLE_ADMIN exacto sigue salteando el chequeo de asignación")
    void prefixedAdminStillSkipsInstructorCheck() {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(activeShield));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        catalogManageService.updateOffer(TestOrganizations.ORG_A,
                COURSE_ID, 1L, deactivation(), "admin-01", UserRole.fromHeader("ROLE_ADMIN"));

        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("US-5214 T05: un ADMIN no asignado lista, publica y edita sin el chequeo de asignación")
    void unassignedAdmin_managesCatalogWithoutAssignmentCheck() {
        Set<UserRole> admin = Set.of(UserRole.ADMIN);
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(activeShield));
        stubSaveAndMapping();

        catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), "admin-unassigned", admin);
        catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, validShieldPublishRequest().build(),
                "admin-unassigned", admin);
        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L,
                CatalogOfferUpdateDto.builder().coinPrice(400).build(), "admin-unassigned", admin);

        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("Un GESTOR de la cohorte lista la gestión con su propia membresía, sin saltear la asignación")
    void gestorOfTheCohort_listsTheCatalogThroughItsMembership() {
        Set<UserRole> gestor = Set.of(UserRole.GESTOR);
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), "gestor-01", gestor);

        verify(courseMembershipService).requireCourseStaff(COURSE_ID, "gestor-01", CourseAccessLevel.READ, gestor);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GESTOR", "PROFESSOR"})
    @DisplayName("US-5214 T05: GESTOR y PROFESSOR no asignados siguen sin poder gestionar")
    void unassignedGestorOrProfessor_isDenied(String role) {
        Set<UserRole> roles = Set.of(UserRole.valueOf(role));
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq("prof-unassigned"), any(CourseAccessLevel.class), any());
        CatalogOfferPublishDto request = validShieldPublishRequest().build();
        CatalogOfferUpdateDto edit = CatalogOfferUpdateDto.builder().coinPrice(400).build();

        assertThrows(ProfessorNotAssignedToCourseException.class, () ->
                catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), "prof-unassigned", roles));
        assertThrows(ProfessorNotAssignedToCourseException.class, () ->
                catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request, "prof-unassigned", roles));
        assertThrows(ProfessorNotAssignedToCourseException.class, () ->
                catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, edit, "prof-unassigned", roles));

        verify(offerRepository, never()).save(any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    @DisplayName("US-5214 T05: un ADMIN con id en blanco no se saltea la asignación")
    void adminWithBlankUserId_isDenied(String userId) {
        Set<UserRole> admin = Set.of(UserRole.ADMIN);

        assertThrows(ProfessorNotAssignedToCourseException.class, () ->
                catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), userId, admin));
        assertThrows(ProfessorNotAssignedToCourseException.class, () ->
                catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, validShieldPublishRequest().build(), userId, admin));

        verifyNoInteractions(courseMembershipService);
        verify(offerRepository, never()).save(any());
    }

    private enum WriteOperation { PAUSE, PUBLISH, UPDATE }

    private void perform(WriteOperation operation, String userId, Set<UserRole> roles) {
        switch (operation) {
            case PAUSE -> catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, deactivation(), userId, roles);
            case PUBLISH -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, validShieldPublishRequest().build(), userId, roles);
            case UPDATE -> catalogManageService.updateOffer(TestOrganizations.ORG_A,
                    COURSE_ID, 1L, CatalogOfferUpdateDto.builder().coinPrice(400).build(), userId, roles);
            default -> throw new IllegalArgumentException(operation.name());
        }
    }

    @ParameterizedTest
    @EnumSource(WriteOperation.class)
    @DisplayName("Un docente de solo lectura no puede cambiar estado, publicar ni editar y no se lo reporta como no asignado")
    void writeOperation_readOnlyProfessor_throwsProfessorReadOnly(WriteOperation operation) {
        doThrow(new ProfessorReadOnlyException("El docente tiene acceso de solo lectura al curso " + COURSE_ID))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.WRITE), any());

        ProfessorReadOnlyException ex = assertThrows(ProfessorReadOnlyException.class,
                () -> perform(operation, PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals("El docente tiene acceso de solo lectura al curso " + COURSE_ID, ex.getMessage());
        assertFalse(ProfessorNotAssignedToCourseException.class.isInstance(ex));
        verify(offerRepository, never()).save(any());
        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, PROFESSOR_ID);
    }

    @ParameterizedTest
    @EnumSource(WriteOperation.class)
    @DisplayName("Con Cursos caído al validar membresía del docente para escritura, propaga la indisponibilidad")
    void writeOperation_instructorLookupUnavailableAfterDeniedWrite_propagatesUnavailable(WriteOperation operation) {
        RuntimeException unavailable = new ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException();
        doThrow(unavailable).when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.WRITE), any());

        Throwable ex = assertThrows(ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException.class,
                () -> perform(operation, PROFESSOR_ID, PROFESSOR_ROLES));

        org.junit.jupiter.api.Assertions.assertSame(unavailable, ex);
        verify(offerRepository, never()).save(any());
        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, PROFESSOR_ID);
    }

    @ParameterizedTest
    @EnumSource(WriteOperation.class)
    @DisplayName("Un docente con escritura delega la validación de nivel WRITE a CourseMembershipService")
    void writeOperation_writeAllowed_doesNotAskForAssignment(WriteOperation operation) {
        lenient().when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID))
                .thenReturn(Optional.of(activeShield));
        stubSaveAndMapping();

        perform(operation, PROFESSOR_ID, PROFESSOR_ROLES);

        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.WRITE), any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    @DisplayName("Sin userId se deniega antes de consultar al cliente de instructor, al leer y al escribir")
    void blankUserId_isDeniedBeforeAnyInstructorClientCall(String userId) {
        Set<UserRole> professor = Set.of(UserRole.PROFESSOR);
        for (Set<UserRole> roles : List.of(professor, Set.of(UserRole.GESTOR), Set.of(UserRole.ADMIN))) {
            assertThrows(ProfessorNotAssignedToCourseException.class,
                    () -> catalogManageService.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), userId, roles),
                    "list " + roles);
            for (WriteOperation operation : List.of(WriteOperation.PUBLISH, WriteOperation.UPDATE)) {
                assertThrows(ProfessorNotAssignedToCourseException.class,
                    () -> perform(operation, userId, roles), operation + " " + roles);
            }
        }
        assertThrows(ProfessorNotAssignedToCourseException.class,
                () -> perform(WriteOperation.PAUSE, userId, professor), "pause " + professor);

        verifyNoInteractions(courseMembershipService);
        verifyNoInteractions(courseMarketAvailabilityService);
        verify(offerRepository, never()).save(any());
    }

    private static CatalogOfferUpdateDto deactivation() {
        return CatalogOfferUpdateDto.builder().active(false).build();
    }

    private void stubSaveAndMapping() {
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());
    }

    @Test
    @DisplayName("US-1052 T02: publishOffer pide el aviso de oferta nueva con la oferta guardada y los roles del docente")
    void publishOffer_shouldRequestPublishedNotice() {
        stubSaveAndMapping();

        catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, validShieldPublishRequest().build(), PROFESSOR_ID, PROFESSOR_ROLES);

        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        verify(offerNoticeService).noticePublished(captor.getValue(), Set.of(UserRole.PROFESSOR));
    }

    @Test
    @DisplayName("US-1052 T02: updateOffer pide el aviso de reactivación indicando que la oferta estaba pausada")
    void updateOffer_shouldRequestReactivatedNoticeWithPreviousState() {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 2L, COURSE_ID)).thenReturn(Optional.of(inactiveShield));
        stubSaveAndMapping();

        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 2L, CatalogOfferUpdateDto.builder().active(true).build(),
                PROFESSOR_ID, PROFESSOR_ROLES);

        verify(offerNoticeService).noticeReactivated(inactiveShield, false, Set.of(UserRole.PROFESSOR));
    }

    @Test
    @DisplayName("US-1052 T02: updateOffer de una oferta activa informa que ya estaba activa")
    void updateOffer_shouldReportWasActive_whenOfferWasActive() {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(activeShield));
        stubSaveAndMapping();

        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 1L, CatalogOfferUpdateDto.builder().coinPrice(400).build(),
                PROFESSOR_ID, PROFESSOR_ROLES);

        verify(offerNoticeService).noticeReactivated(activeShield, true, Set.of(UserRole.PROFESSOR));
    }

    @Test
    @DisplayName("US-1052 T02: updateOffer de un admin pide el aviso con el estado previo y los roles del principal")
    void updateOffer_shouldRequestReactivatedNoticeWithAdminRoles() {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 2L, COURSE_ID)).thenReturn(Optional.of(inactiveShield));
        stubSaveAndMapping();

        catalogManageService.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 2L,
                CatalogOfferUpdateDto.builder().active(true).build(), "admin-01", Set.of(UserRole.ADMIN));

        verify(offerNoticeService).noticeReactivated(inactiveShield, false, Set.of(UserRole.ADMIN));
    }

    @Test
    @DisplayName("US-1052 T02: sin acceso o con el mercado deshabilitado no se pide ningún aviso")
    void shouldNotRequestNotice_whenChangeIsRejected() {
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID), eq(CourseAccessLevel.WRITE), any());
        assertThrows(ProfessorNotAssignedToCourseException.class, () -> catalogManageService.publishOffer(TestOrganizations.ORG_A,
                COURSE_ID, validShieldPublishRequest().build(), PROFESSOR_ID, PROFESSOR_ROLES));

        doThrow(new CourseMarketDisabledException(COURSE_ID)).when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, "admin-01");
        assertThrows(CourseMarketDisabledException.class, () -> catalogManageService.updateOffer(TestOrganizations.ORG_A,
                COURSE_ID, 2L, CatalogOfferUpdateDto.builder().active(true).build(), "admin-01", Set.of(UserRole.ADMIN)));

        verify(offerNoticeService, never()).noticePublished(any(), any());
        verify(offerNoticeService, never()).noticeReactivated(any(), anyBoolean(), any());
    }

    @Test
    void updateWithoutStockPreservesLegacyStockAboveMaximum() throws Exception {
        activeShield.setTotalStock(600);
        activeShield.setAvailableStock(598);
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(activeShield));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        MockMvc mvc = MockMvcBuilders
                .standaloneSetup(new CourseCatalogManageController(catalogManageService))
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .setValidator(new LocalValidatorFactoryBean()).build();
        mvc.perform(MockMvcRequestBuilders
                        .patch("/api/market/courses/{courseId}/catalog/manage/{offerId}", COURSE_ID, 1L)
                        .header("X-User-Id", PROFESSOR_ID)
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .principal(UsernamePasswordAuthenticationToken.authenticated(
                                PROFESSOR_ID, null, List.of(new SimpleGrantedAuthority(
                                        "ROLE_PROFESSOR"))))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false,\"custom_name\":\"Nuevo nombre\"}"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.total_stock").value(600))
                .andExpect(MockMvcResultMatchers.jsonPath("$.available_stock").value(598));
        assertFalse(activeShield.getActive());
        assertEquals("Nuevo nombre", activeShield.getCustomName());
        verify(offerRepository).save(activeShield);
        verifyNoInteractions(orderRepository);
    }

    private MockMvc manageMvc() {
        return MockMvcBuilders
                .standaloneSetup(new CourseCatalogManageController(catalogManageService))
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .setValidator(new LocalValidatorFactoryBean()).build();
    }

    private MockHttpServletRequestBuilder patchOffer(String body) {
        return MockMvcRequestBuilders
                .patch("/api/market/courses/{courseId}/catalog/manage/{offerId}", COURSE_ID, 1L)
                .header("X-User-Id", PROFESSOR_ID)
                .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                .principal(UsernamePasswordAuthenticationToken.authenticated(
                        PROFESSOR_ID, null, List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    @Test
    @DisplayName("Icono: publicar sin forma ni color guarda y devuelve 1 y default (US-13382 T02)")
    void publishOfferWithoutIconShouldStoreTheDefaults() {
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CourseCatalogManageDto result = catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID,
                validShieldPublishRequest().build(), PROFESSOR_ID, PROFESSOR_ROLES);

        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository).save(captor.capture());
        assertEquals(1, captor.getValue().getIconShape());
        assertEquals("default", captor.getValue().getIconVariant());
        assertEquals(1, result.getIconShape());
        assertEquals("default", result.getIconVariant());
    }

    @Test
    @DisplayName("Icono: publicar guarda la forma y el color elegidos")
    void publishOfferShouldStoreTheChosenIcon() {
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CourseCatalogManageDto result = catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID,
                validShieldPublishRequest().iconShape(4).iconVariant("emerald").build(), PROFESSOR_ID,
                PROFESSOR_ROLES);

        assertEquals(4, result.getIconShape());
        assertEquals("emerald", result.getIconVariant());
    }

    @Test
    @DisplayName("Icono: publicar con forma fuera del rango del tipo responde 400 sin guardar")
    void publishOfferShouldRejectShapeOutsideTheTypeRange() {
        CatalogOfferPublishDto request = validShieldPublishRequest().iconShape(5).build();

        CatalogValidationException ex = assertThrows(CatalogValidationException.class,
                () -> catalogManageService.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request,
                        PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals("icon_shape", ex.getField());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Icono: editar con ventas cambia solo el campo enviado y conserva el otro")
    void updateOfferShouldChangeOnlyTheSentIconField_evenWithSales() throws Exception {
        activeShield.setUnitsSold(3);
        activeShield.setIconShape(3);
        activeShield.setIconVariant("amber");
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID))
                .thenReturn(Optional.of(activeShield));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        manageMvc().perform(patchOffer("{\"icon_variant\":\"emerald\"}"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.icon_shape").value(3))
                .andExpect(MockMvcResultMatchers.jsonPath("$.icon_variant").value("emerald"));
    }

    @Test
    @DisplayName("Icono: editar valida la forma contra el tipo guardado y nombra el campo en el 400")
    void updateOfferShouldValidateTheShapeAgainstTheStoredType() throws Exception {
        activeShield.setItemType(ItemType.LIFE);
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID))
                .thenReturn(Optional.of(activeShield));

        manageMvc().perform(patchOffer("{\"icon_shape\":4}"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.type").value(endsWith("validation-error")))
                .andExpect(MockMvcResultMatchers.jsonPath("$.errors[0].field").value("icon_shape"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.errors[0].params.min").value(1))
                .andExpect(MockMvcResultMatchers.jsonPath("$.errors[0].params.max").value(3));
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Icono: editar con un color desconocido responde 400 con los admitidos")
    void updateOfferShouldRejectAnUnknownVariant() throws Exception {
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 1L, COURSE_ID))
                .thenReturn(Optional.of(activeShield));

        manageMvc().perform(patchOffer("{\"icon_variant\":\"gold\"}"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.errors[0].field").value("icon_variant"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.errors[0].params.allowed.length()").value(6));
        verify(offerRepository, never()).save(any());
    }

    /** Last offer saved by an AI credits publish test, returned by the lock. */
    private CourseCatalogOfferEntity lastSaved;

    private CourseCatalogManageServiceImpl aiCreditsService(LlmCreditMarketClient client) {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.setEnabled(true);
        return new CourseCatalogManageServiceImpl(
                offerRepository,
                new CatalogOfferRules(templateRepository, orderRepository),
                courseMembershipService,
                configurationMapper,
                clock,
                courseMarketAvailabilityService,
                offerNoticeService,
                new TtlBoostPolicy(false),
                editor(false),
                new AiCreditsPolicy(properties),
                client,
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                null
        );
    }

    @Test
    @DisplayName("AI_CREDITS: Publicar oferta vincula cupo en LLM exitosamente")
    void publishOfferShouldLinkPoolSuccessfullyForAiCredits() {
        UUID poolId = UUID.randomUUID();
        when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-ai-credits"))
                .thenReturn(Optional.of(BaseTemplateEntity.builder().templateId("tpl-ai-credits")
                        .itemType(ItemType.AI_CREDITS).active(true).deleted(false).build()));

        CatalogOfferPublishDto request = CatalogOfferPublishDto.builder()
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Pack Créditos IA")
                .coinPrice(150)
                .configuration(OfferConfigurationRequestDto.builder().creditsQuantity(200).build())
                .build();

        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> {
                    CourseCatalogOfferEntity entity = invocation.getArgument(0);
                    if (entity.getId() == null) {
                        entity.setId(10L);
                    }
                    lastSaved = entity;
                    return entity;
                });
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 10L, COURSE_ID))
                .thenAnswer(invocation -> Optional.of(lastSaved));

        when(llmClient.linkPool(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("10"), eq(200)))
                .thenReturn(new LlmPoolDto("b8-candidate-1", poolId, "OPEN", 1L, "CREDITS_V1", 1000L, 500L, 0L, 0L, 0L, 10, 50, null, null));

        doAnswer(invocation -> {
            CourseCatalogOfferEntity e = invocation.getArgument(0);
            OfferConfigurationRequestDto req = invocation.getArgument(1);
            if (req != null) {
                e.setCreditsQuantity(req.getCreditsQuantity());
            }
            return null;
        }).when(configurationMapper).applyConfiguration(any(), any());

        CourseCatalogManageServiceImpl service = aiCreditsService(llmClient);
        CourseCatalogManageDto result = service.publishOffer(TestOrganizations.ORG_A, COURSE_ID, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertNotNull(result);
        assertEquals(200, result.getCreditsQuantity());
        assertEquals(50, result.getPackagesAvailable());
        verify(llmClient).linkPool(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("10"), eq(200));
    }

    @Test
    @DisplayName("AI_CREDITS: Publicar con cupo inexistente devuelve la oferta pausada, sin cupo")
    void publishOfferShouldReturnPausedOfferWhenPoolNotFound() {
        when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-ai-credits"))
                .thenReturn(Optional.of(BaseTemplateEntity.builder().templateId("tpl-ai-credits")
                        .itemType(ItemType.AI_CREDITS).active(true).deleted(false).build()));

        CatalogOfferPublishDto request = CatalogOfferPublishDto.builder()
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Pack Créditos IA")
                .coinPrice(150)
                .configuration(OfferConfigurationRequestDto.builder().creditsQuantity(200).build())
                .build();

        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> {
                    CourseCatalogOfferEntity entity = invocation.getArgument(0);
                    if (entity.getId() == null) {
                        entity.setId(11L);
                    }
                    lastSaved = entity;
                    return entity;
                });
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 11L, COURSE_ID))
                .thenAnswer(invocation -> Optional.of(lastSaved));

        when(llmClient.linkPool(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq("11"), eq(200)))
                .thenThrow(new LlmCreditMarketException("Pool not found", "capacity_pool_not_found", 404, false, false));

        doAnswer(invocation -> {
            CourseCatalogOfferEntity e = invocation.getArgument(0);
            OfferConfigurationRequestDto req = invocation.getArgument(1);
            if (req != null) {
                e.setCreditsQuantity(req.getCreditsQuantity());
            }
            return null;
        }).when(configurationMapper).applyConfiguration(any(), any());

        CourseCatalogManageServiceImpl service = aiCreditsService(llmClient);
        CourseCatalogManageDto result = service.publishOffer(
                TestOrganizations.ORG_A, COURSE_ID, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertEquals(11L, result.getId());
        assertFalse(result.isActive());
        assertNull(result.getPackagesAvailable());

        ArgumentCaptor<CourseCatalogOfferEntity> captor = ArgumentCaptor.forClass(CourseCatalogOfferEntity.class);
        verify(offerRepository, org.mockito.Mockito.atLeast(1)).save(captor.capture());
        CourseCatalogOfferEntity finalSaved = captor.getValue();
        assertFalse(finalSaved.getActive());
        assertNull(finalSaved.getCapacityPoolId());
        verify(offerNoticeService, never()).noticePublished(any(), any());
    }

    @Test
    @DisplayName("AI_CREDITS: Vista de gestión expone packages_available de LLM")
    void manageCatalogShouldExposePackagesAvailableFromLlm() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity aiOffer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(20L)
                .courseId(COURSE_ID)
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Créditos IA")
                .coinPrice(100)
                .creditsQuantity(300)
                .capacityPoolId(poolId)
                .active(true)
                .deleted(false)
                .createdAt(FIXED_NOW)
                .updatedAt(FIXED_NOW)
                .build();

        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(aiOffer)));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().build());
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId))
                .thenReturn(new LlmPoolDto("b8-candidate-1", poolId, "OPEN", 1L, "CREDITS_V1", 1000L, 500L, 0L, 0L, 0L, 10, 12, null, null));

        CourseCatalogManageServiceImpl service = aiCreditsService(llmClient);
        List<CourseCatalogManageDto> content = service.getCourseCatalogForManagement(
                TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), PROFESSOR_ID, PROFESSOR_ROLES
        ).content();

        assertNotNull(content);
        assertEquals(1, content.size());
        assertEquals(300, content.get(0).getCreditsQuantity());
        assertEquals(12, content.get(0).getPackagesAvailable());
    }

    @Test
    @DisplayName("AI_CREDITS: Vista de gestión no falla si LLM está caído y retorna packages_available null")
    void manageCatalogShouldHandleLlmDownGracefully() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity aiOffer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(21L)
                .courseId(COURSE_ID)
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Créditos IA Caído")
                .coinPrice(100)
                .creditsQuantity(300)
                .capacityPoolId(poolId)
                .active(true)
                .deleted(false)
                .createdAt(FIXED_NOW)
                .updatedAt(FIXED_NOW)
                .build();

        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(aiOffer)));
        when(configurationMapper.toDto(any(CourseCatalogOfferEntity.class)))
                .thenReturn(OfferConfigurationDto.builder().build());
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId))
                .thenThrow(new LlmCreditMarketException("Service down", "llm_down", 503, true, false));

        CourseCatalogManageServiceImpl service = aiCreditsService(llmClient);
        List<CourseCatalogManageDto> content = service.getCourseCatalogForManagement(
                TestOrganizations.ORG_A, COURSE_ID, CatalogListQuery.firstPage(), PROFESSOR_ID, PROFESSOR_ROLES
        ).content();

        assertNotNull(content);
        assertEquals(1, content.size());
        assertEquals(300, content.get(0).getCreditsQuantity());
        assertNull(content.get(0).getPackagesAvailable());
    }

    @Test
    @DisplayName("AI_CREDITS: Desactivar una oferta no cierra su cupo, porque el cierre en LLM es definitivo")
    void updateOfferDeactivatingShouldNotCloseThePool() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity aiOffer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(32L)
                .courseId(COURSE_ID)
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Créditos IA a desactivar")
                .capacityPoolId(poolId)
                .active(true)
                .deleted(false)
                .build();

        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 32L, COURSE_ID))
                .thenReturn(Optional.of(aiOffer));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CatalogOfferUpdateDto updateDto = CatalogOfferUpdateDto.builder()
                .active(false)
                .build();

        CourseCatalogManageServiceImpl service = aiCreditsService(llmClient);
        service.updateOffer(TestOrganizations.ORG_A, COURSE_ID, 32L, updateDto, PROFESSOR_ID, PROFESSOR_ROLES);

        verify(llmClient, never()).requestClosure(any(), any(), any());
        assertFalse(aiOffer.getActive());
        assertEquals(poolId, aiOffer.getCapacityPoolId());
    }

    @Test
    @DisplayName("AI_CREDITS: Editar una oferta sin cupo lo vincula después de guardar la edición")
    void updateOfferWithoutPoolShouldLinkItAfterTheEdit() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity aiOffer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(33L)
                .courseId(COURSE_ID)
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Créditos IA sin cupo")
                .creditsQuantity(100)
                .active(false)
                .deleted(false)
                .build();
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 33L, COURSE_ID))
                .thenReturn(Optional.of(aiOffer));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(llmClient.linkPool(TestOrganizations.ORG_A, COURSE_ID, "33", 100))
                .thenReturn(new LlmPoolDto("b8-candidate-1", poolId, "OPEN", 1L, "CREDITS_V1", 1000L, 500L, 0L, 0L,
                        0L, 100, 5, null, null));

        CourseCatalogManageDto result = aiCreditsService(llmClient).updateOffer(TestOrganizations.ORG_A, COURSE_ID,
                33L, CatalogOfferUpdateDto.builder().customName("Pack renombrado").build(), PROFESSOR_ID,
                PROFESSOR_ROLES);

        assertEquals(poolId, aiOffer.getCapacityPoolId());
        assertEquals("Pack renombrado", aiOffer.getCustomName());
        assertEquals(5, result.getPackagesAvailable());
    }

    @Test
    @DisplayName("AI_CREDITS: Editar una oferta sin cupo en LLM sigue respondiendo 409")
    void updateOfferWithoutPoolInLlmShouldStillThrow409() {
        CourseCatalogOfferEntity aiOffer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(34L)
                .courseId(COURSE_ID)
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Créditos IA sin cupo")
                .creditsQuantity(100)
                .active(false)
                .deleted(false)
                .build();
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, 34L, COURSE_ID))
                .thenReturn(Optional.of(aiOffer));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(llmClient.linkPool(TestOrganizations.ORG_A, COURSE_ID, "34", 100))
                .thenThrow(new LlmCreditMarketException("Pool not found", "capacity_pool_not_found", 404, false, false));

        CourseCatalogManageServiceImpl service = aiCreditsService(llmClient);
        CatalogOfferUpdateDto update = CatalogOfferUpdateDto.builder().active(true).build();

        assertThrows(CatalogOfferInactiveException.class, () -> service.updateOffer(
                TestOrganizations.ORG_A, COURSE_ID, 34L, update, PROFESSOR_ID, PROFESSOR_ROLES));
        assertFalse(aiOffer.getActive());
        assertNull(aiOffer.getCapacityPoolId());
    }

    @Test
    @DisplayName("AI_CREDITS: Si LLM no responde al publicar, la oferta queda inactiva y la excepción sube")
    void publishOfferShouldLeaveTheOfferInactiveWhenLlmFails() {
        when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-ai-credits"))
                .thenReturn(Optional.of(BaseTemplateEntity.builder().templateId("tpl-ai-credits")
                        .itemType(ItemType.AI_CREDITS).active(true).deleted(false).build()));
        CourseCatalogOfferEntity[] stored = new CourseCatalogOfferEntity[1];
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> {
            CourseCatalogOfferEntity entity = invocation.getArgument(0);
            entity.setId(12L);
            stored[0] = entity;
            return entity;
        });
        when(llmClient.linkPool(any(), any(), any(), anyInt()))
                .thenThrow(new LlmCreditMarketException("down", "llm_unavailable", 503, true, false));
        CatalogOfferPublishDto request = CatalogOfferPublishDto.builder()
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Pack Créditos IA")
                .coinPrice(150)
                .configuration(OfferConfigurationRequestDto.builder().creditsQuantity(200).build())
                .build();

        CourseCatalogManageServiceImpl service = aiCreditsService(llmClient);
        assertThrows(LlmCreditMarketException.class, () -> service.publishOffer(TestOrganizations.ORG_A, COURSE_ID,
                request, PROFESSOR_ID, PROFESSOR_ROLES));

        assertFalse(stored[0].isEffectivelyActive());
        verify(offerNoticeService, never()).noticePublished(any(), any());
    }

    @Test
    @DisplayName("#353: el detalle de gestión devuelve la oferta como su fila del listado, sin pedir el corte a Cursos")
    void getOfferForManagementShouldMapTheOfferLikeTheListing() {
        activeShield.setUnitsSold(2);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 1L, COURSE_ID))
                .thenReturn(Optional.of(activeShield));
        when(configurationMapper.toDto(activeShield))
                .thenReturn(OfferConfigurationDto.builder().effectSummary("Efecto").build());

        CourseCatalogManageDto result = catalogManageService.getOfferForManagement(
                TestOrganizations.ORG_A, COURSE_ID, 1L, PROFESSOR_ID, PROFESSOR_ROLES);

        assertEquals(1L, result.getId());
        assertEquals(2, result.getUnitsSold());
        assertEquals(8, result.getAvailableStock());
        assertTrue(result.isActive());
        assertEquals("Efecto", result.getConfiguration().getEffectSummary());
        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, PROFESSOR_ID);
        verify(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID),
                eq(CourseAccessLevel.READ), any());
        verify(cutoffResolver, never()).currentCutoff(any());
        verify(offerRepository, never()).findForUpdate(any(), any(), any());
    }

    @Test
    @DisplayName("#353: una oferta pausada trae su duración propia y los minutos que le quedaban al pausarla")
    void getOfferForManagementShouldReturnPausedPublicationBalance() {
        inactiveShield.setPublicationDurationMinutes(60);
        inactiveShield.setPublicationRemainingSeconds(1_800L);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 2L, COURSE_ID))
                .thenReturn(Optional.of(inactiveShield));

        CourseCatalogManageDto result = catalogManageService.getOfferForManagement(
                TestOrganizations.ORG_A, COURSE_ID, 2L, PROFESSOR_ID, PROFESSOR_ROLES);

        assertFalse(result.isActive());
        assertEquals(60, result.getPublicationDurationMinutes());
        assertEquals(30L, result.getPublicationRemainingMinutes());
        assertNull(result.getPublicationExpiresAt());
        assertNull(result.getPublicationExpiredAt());
    }

    @Test
    @DisplayName("#353: una oferta legacy borrada se puede leer, como en el listado (editarla sigue dando 409)")
    void getOfferForManagementShouldReturnLegacyDeletedOffer() {
        inactiveShield.setDeleted(true);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 2L, COURSE_ID))
                .thenReturn(Optional.of(inactiveShield));

        CourseCatalogManageDto result = catalogManageService.getOfferForManagement(
                TestOrganizations.ORG_A, COURSE_ID, 2L, PROFESSOR_ID, PROFESSOR_ROLES);

        assertEquals(2L, result.getId());
        assertFalse(result.isActive());
        assertEquals("INACTIVE", result.getStatus());
    }

    @Test
    @DisplayName("#353: una oferta de otro curso o inexistente responde 404")
    void getOfferForManagementShouldThrowNotFoundOutsideTheCourse() {
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 99L, COURSE_ID))
                .thenReturn(Optional.empty());

        CatalogOfferNotFoundException ex = assertThrows(CatalogOfferNotFoundException.class,
                () -> catalogManageService.getOfferForManagement(
                        TestOrganizations.ORG_A, COURSE_ID, 99L, PROFESSOR_ID, PROFESSOR_ROLES));

        assertTrue(ex.getMessage().contains("99"));
        verifyNoInteractions(configurationMapper);
    }

    @Test
    @DisplayName("#353: con el Mercado del curso deshabilitado no se lee la oferta")
    void getOfferForManagementShouldStopWhenTheMarketIsDisabled() {
        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, PROFESSOR_ID);

        assertThrows(CourseMarketDisabledException.class, () -> catalogManageService.getOfferForManagement(
                TestOrganizations.ORG_A, COURSE_ID, 1L, PROFESSOR_ID, PROFESSOR_ROLES));

        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("#353: un docente no asignado al curso no ve el detalle (403)")
    void getOfferForManagementShouldRejectAnUnassignedProfessor() {
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID))
                .when(courseMembershipService).requireCourseStaff(eq(COURSE_ID), eq(PROFESSOR_ID),
                        eq(CourseAccessLevel.READ), any());

        assertThrows(ProfessorNotAssignedToCourseException.class, () -> catalogManageService.getOfferForManagement(
                TestOrganizations.ORG_A, COURSE_ID, 1L, PROFESSOR_ID, PROFESSOR_ROLES));

        verifyNoInteractions(offerRepository);
    }

    /** Sold-out AI credits offer linked to a pool: 10 of 10 packages sold. */
    private CourseCatalogOfferEntity soldOutAiOffer(UUID poolId) {
        return CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(40L)
                .courseId(COURSE_ID)
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Créditos IA agotados")
                .coinPrice(100)
                .creditsQuantity(20_000)
                .capacityPoolId(poolId)
                .totalStock(10)
                .availableStock(0)
                .unitsSold(10)
                .active(true)
                .deleted(false)
                .build();
    }

    private LlmPoolDto poolWithPackages(UUID poolId, int packagesAvailable) {
        return new LlmPoolDto("b8-candidate-1", poolId, "OPEN", 1L, "CREDITS_V1", 200_000L,
                packagesAvailable * 20_000L, 0L, 0L, 200_000L, 20_000, packagesAvailable, null, null);
    }

    private void stubAiOfferLookups(CourseCatalogOfferEntity offer) {
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, offer.getId(), COURSE_ID))
                .thenReturn(Optional.of(offer));
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, offer.getId(), COURSE_ID))
                .thenReturn(Optional.of(offer));
    }

    @Test
    @DisplayName("AI_CREDITS: PATCH rechaza subir stock por encima de los paquetes libres del cupo en LLM")
    void updateOfferShouldRejectAiCreditsStockAbovePoolPackages() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = soldOutAiOffer(poolId);
        stubAiOfferLookups(offer);
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId)).thenReturn(poolWithPackages(poolId, 0));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().totalStock(20).build();
        OfferStockConflictException ex = assertThrows(OfferStockConflictException.class,
                () -> aiCreditsService(llmClient).updateOffer(
                        TestOrganizations.ORG_A, COURSE_ID, 40L, request, PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals(MarketErrorCode.MARKET_STOCK_UNBACKED, ex.getCode());
        assertEquals("totalStock", ex.getField());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("AI_CREDITS: PATCH acepta subir stock mientras el cupo en LLM tenga paquetes libres")
    void updateOfferShouldAcceptAiCreditsStockBackedByPool() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = soldOutAiOffer(poolId);
        stubAiOfferLookups(offer);
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId)).thenReturn(poolWithPackages(poolId, 10));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().totalStock(20).build();
        aiCreditsService(llmClient).updateOffer(
                TestOrganizations.ORG_A, COURSE_ID, 40L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertEquals(20, offer.getTotalStock());
        assertEquals(10, offer.getAvailableStock());
    }

    @Test
    @DisplayName("AI_CREDITS: PATCH rechaza pasar a stock ilimitado una oferta con cupo finito")
    void updateOfferShouldRejectUnlimitedStockForPooledAiCredits() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = soldOutAiOffer(poolId);
        stubAiOfferLookups(offer);
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId)).thenReturn(poolWithPackages(poolId, 50));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().unlimitedStock(true).build();
        OfferStockConflictException ex = assertThrows(OfferStockConflictException.class,
                () -> aiCreditsService(llmClient).updateOffer(
                        TestOrganizations.ORG_A, COURSE_ID, 40L, request, PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals(MarketErrorCode.MARKET_STOCK_UNBACKED, ex.getCode());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("AI_CREDITS: PATCH rechaza subir stock si LLM no responde (falla cerrado propagando la excepción)")
    void updateOfferShouldRejectAiCreditsStockIncreaseWhenLlmIsDown() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = soldOutAiOffer(poolId);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, offer.getId(), COURSE_ID))
                .thenReturn(Optional.of(offer));
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId))
                .thenThrow(new LlmCreditMarketException("Service down", "llm_down", 503, true, false));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().totalStock(12).build();
        LlmCreditMarketException ex = assertThrows(LlmCreditMarketException.class,
                () -> aiCreditsService(llmClient).updateOffer(
                        TestOrganizations.ORG_A, COURSE_ID, 40L, request, PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals("llm_down", ex.getCode());
        assertEquals(503, ex.getHttpStatus());
        verify(offerRepository, never()).findForUpdate(any(), any(), any());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("AI_CREDITS: PATCH permite bajar stock aunque LLM esté caído")
    void updateOfferShouldAllowStockDecreaseWhenLlmIsDown() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(41L)
                .courseId(COURSE_ID)
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Créditos IA con stock")
                .coinPrice(100)
                .creditsQuantity(20_000)
                .capacityPoolId(poolId)
                .totalStock(20)
                .availableStock(10)
                .unitsSold(10)
                .active(true)
                .deleted(false)
                .build();
        stubAiOfferLookups(offer);
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId))
                .thenThrow(new LlmCreditMarketException("Service down", "llm_down", 503, true, false));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().totalStock(15).build();
        CourseCatalogManageDto result = aiCreditsService(llmClient).updateOffer(
                TestOrganizations.ORG_A, COURSE_ID, 41L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertEquals(15, offer.getTotalStock());
        assertEquals(5, offer.getAvailableStock());
        assertNotNull(result);
        if (result.getConfiguration() != null) {
            assertNull(result.getConfiguration().getPackagesAvailable());
        }
    }

    @Test
    @DisplayName("AI_CREDITS: PATCH acepta subir stock cuando el nuevo availableStock es exactamente igual a los paquetes libres")
    void updateOfferShouldAcceptStockEqualExactPoolPackages() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = soldOutAiOffer(poolId);
        stubAiOfferLookups(offer);
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId)).thenReturn(poolWithPackages(poolId, 5));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().totalStock(15).build();
        aiCreditsService(llmClient).updateOffer(
                TestOrganizations.ORG_A, COURSE_ID, 40L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertEquals(15, offer.getTotalStock());
        assertEquals(5, offer.getAvailableStock());
        verify(llmClient).getPool(TestOrganizations.ORG_A, COURSE_ID, poolId);
    }

    @Test
    @DisplayName("AI_CREDITS: PATCH de ilimitado a finito consulta el cupo y acepta si alcanza")
    void updateOfferShouldCheckPoolWhenSwitchingUnlimitedToFinite() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = soldOutAiOffer(poolId);
        offer.setTotalStock(null);
        offer.setAvailableStock(null);
        stubAiOfferLookups(offer);
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId)).thenReturn(poolWithPackages(poolId, 5));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        aiCreditsService(llmClient).updateOffer(TestOrganizations.ORG_A, COURSE_ID, 40L,
                CatalogOfferUpdateDto.builder().totalStock(15).build(), PROFESSOR_ID, PROFESSOR_ROLES);

        assertEquals(15, offer.getTotalStock());
        assertEquals(5, offer.getAvailableStock());
    }

    @Test
    @DisplayName("AI_CREDITS: PATCH de ilimitado a finito rechaza si supera el cupo")
    void updateOfferShouldRejectUnlimitedToFiniteAbovePool() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = soldOutAiOffer(poolId);
        offer.setTotalStock(null);
        offer.setAvailableStock(null);
        stubAiOfferLookups(offer);
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId)).thenReturn(poolWithPackages(poolId, 4));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().totalStock(15).build();
        OfferStockConflictException ex = assertThrows(OfferStockConflictException.class,
                () -> aiCreditsService(llmClient).updateOffer(
                        TestOrganizations.ORG_A, COURSE_ID, 40L, request, PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals(MarketErrorCode.MARKET_STOCK_UNBACKED, ex.getCode());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("AI_CREDITS: no consulta a LLM cuando la oferta no es de créditos o no tiene pool")
    void updateOfferShouldNeverCallLlmForNonAiCreditsOrOffersWithoutPool() {
        CourseCatalogOfferEntity nonAiOffer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(42L)
                .courseId(COURSE_ID)
                .templateId("tpl-shield")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(50)
                .totalStock(10)
                .availableStock(5)
                .unitsSold(5)
                .active(true)
                .deleted(false)
                .build();
        stubAiOfferLookups(nonAiOffer);
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CatalogOfferUpdateDto request = CatalogOfferUpdateDto.builder().totalStock(20).build();
        aiCreditsService(llmClient).updateOffer(
                TestOrganizations.ORG_A, COURSE_ID, 42L, request, PROFESSOR_ID, PROFESSOR_ROLES);

        assertEquals(20, nonAiOffer.getTotalStock());
        verify(llmClient, never()).getPool(any(), any(), any());
    }

    @SuppressWarnings("unchecked")
    private static Specification<CourseCatalogOfferEntity> anySpec() {
        return org.mockito.ArgumentMatchers.any(Specification.class);
    }

    private CourseCatalogManageServiceImpl lifeCapService(GatewayCourseLifeParametersClient lives) {
        return new CourseCatalogManageServiceImpl(offerRepository,
                new CatalogOfferRules(templateRepository, orderRepository),
                courseMembershipService, configurationMapper, clock, courseMarketAvailabilityService, offerNoticeService,
                new TtlBoostPolicy(false), editor(false), new AiCreditsPolicy(new AiCreditsProperties()), null,
                new TransactionTemplate(mock(PlatformTransactionManager.class)), lives);
    }

    private CatalogOfferPublishDto lifePublishRequest(int lives) {
        lenient().when(templateRepository.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-life"))
                .thenReturn(Optional.of(BaseTemplateEntity.builder().templateId("tpl-life")
                        .itemType(ItemType.LIFE).active(true).deleted(false).build()));
        return CatalogOfferPublishDto.builder().templateId("tpl-life").itemType(ItemType.LIFE)
                .customName("Vida").coinPrice(100)
                .configuration(OfferConfigurationRequestDto.builder().livesGranted(lives).build()).build();
    }

    @Test
    @DisplayName("Publish: a life offer above the course life cap is rejected, nothing saved (tpi-market#450)")
    void publishOfferShouldRejectLivesAboveTheCourseCap() {
        GatewayCourseLifeParametersClient lives = mock(GatewayCourseLifeParametersClient.class);
        when(lives.getMaxLives(COURSE_ID)).thenReturn(3);

        InvalidRequestException exception = assertThrows(InvalidRequestException.class,
                () -> lifeCapService(lives).publishOffer(TestOrganizations.ORG_A, COURSE_ID, lifePublishRequest(4),
                        PROFESSOR_ID, PROFESSOR_ROLES));

        assertEquals("configuration.lives_granted", exception.getField());
        assertEquals(MarketErrorCode.VALIDATION_OUT_OF_RANGE, exception.getFieldCode());
        verify(offerRepository, never()).save(any(CourseCatalogOfferEntity.class));
    }

    @Test
    @DisplayName("Publish: a life offer at the course life cap is saved (tpi-market#450)")
    void publishOfferShouldAcceptLivesAtTheCourseCap() {
        GatewayCourseLifeParametersClient lives = mock(GatewayCourseLifeParametersClient.class);
        when(lives.getMaxLives(COURSE_ID)).thenReturn(3);
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        lifeCapService(lives).publishOffer(TestOrganizations.ORG_A, COURSE_ID, lifePublishRequest(3),
                PROFESSOR_ID, PROFESSOR_ROLES);

        verify(offerRepository).save(any(CourseCatalogOfferEntity.class));
    }

    @Test
    @DisplayName("Publish: when Courses cannot tell the life cap, the offer is saved with the fixed limit only")
    void publishOfferShouldNotFailWhenTheCourseLifeCapIsUnknown() {
        GatewayCourseLifeParametersClient lives = mock(GatewayCourseLifeParametersClient.class);
        when(lives.getMaxLives(COURSE_ID)).thenThrow(new CourseServiceUnavailableException("down"));
        when(offerRepository.save(any(CourseCatalogOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        lifeCapService(lives).publishOffer(TestOrganizations.ORG_A, COURSE_ID, lifePublishRequest(4),
                PROFESSOR_ID, PROFESSOR_ROLES);

        verify(offerRepository).save(any(CourseCatalogOfferEntity.class));
    }
}
