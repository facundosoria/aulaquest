package ar.edu.utn.frc.tup.p4.services;

import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import ar.edu.utn.frc.tup.p4.clients.LlmCreditMarketClient;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import org.junit.jupiter.params.provider.CsvSource;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmPoolDto;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import ar.edu.utn.frc.tup.p4.dtos.storefront.StorefrontOfferDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferExpiredException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferNotAvailableException;
import ar.edu.utn.frc.tup.p4.exceptions.OfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.impl.CohortCutoffResolver;
import ar.edu.utn.frc.tup.p4.services.impl.StorefrontCatalogServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import ar.edu.utn.frc.tup.p4.mappers.OfferConfigurationMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StorefrontCatalogServiceTest {

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;

    @Mock
    private CourseMembershipService courseMembershipService;

    @Spy
    private OfferConfigurationMapper configurationMapper = new OfferConfigurationMapper();

    @Mock
    private Clock clock;

    @Mock
    private CohortCutoffResolver cohortCutoffResolver;

    @Mock
    private LlmCreditMarketClient llmClient;

    @Mock
    private GatewayCourseLifeParametersClient courseLifeClient;

    @Mock
    private ar.edu.utn.frc.tup.p4.services.impl.RobotSkinOfferSeeder robotSkinOfferSeeder;

    @InjectMocks
    private StorefrontCatalogServiceImpl storefrontCatalogService;

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final Set<UserRole> STUDENT_ROLES = Set.of(UserRole.STUDENT);
    private static final Instant FIXED_INSTANT = Instant.parse("2026-09-22T12:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDateTime FIXED_NOW = LocalDateTime.ofInstant(FIXED_INSTANT, UTC);
    private static final LocalDateTime FAR_CUTOFF = LocalDateTime.of(2100, 1, 1, 3, 0);

    private CourseCatalogOfferEntity shieldOffer;
    private CourseCatalogOfferEntity xpBoostOffer;

    @ParameterizedTest
    @ValueSource(strings = {"ROLE_ADMIN", "ROLE_GESTOR", "ROLE_MS", "ROLE_PROFESSOR"})
    void legacyDeletedOfferIsInactiveInBothPrivilegedDetailPaths(String role) {
        shieldOffer.setDeleted(true);
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(shieldOffer));
        StorefrontOfferDto global = storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, UserRole.fromHeader(role));
        StorefrontOfferDto scoped = storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A, COURSE_ID, 1L, STUDENT_ID, UserRole.fromHeader(role));
        assertFalse(global.getActive());
        assertEquals("INACTIVE", global.getStatus());
        assertFalse(scoped.getActive());
        assertEquals("INACTIVE", scoped.getStatus());
    }

    @Test
    void nullActiveFlagIsConservativelyInactiveAndUnavailableToStudents() {
        shieldOffer.setActive(null);
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));
        assertThrows(OfferNotAvailableException.class,
                () -> storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, Set.of(UserRole.STUDENT)));
        StorefrontOfferDto result = storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, Set.of(UserRole.ADMIN));
        assertFalse(result.getActive());
        assertEquals("INACTIVE", result.getStatus());
    }

    @Test
    void legacyDeletedOfferIsUnavailableToStudentsInBothDetailPaths() {
        shieldOffer.setDeleted(true);
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(shieldOffer));
        assertThrows(OfferNotAvailableException.class,
                () -> storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, Set.of(UserRole.STUDENT)));
        assertThrows(OfferNotAvailableException.class,
                () -> storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A, COURSE_ID, 1L, STUDENT_ID, Set.of(UserRole.STUDENT)));
    }

    @BeforeEach
    void setUp() {
        lenient().when(clock.instant()).thenReturn(FIXED_INSTANT);
        lenient().when(clock.getZone()).thenReturn(UTC);
        lenient().when(cohortCutoffResolver.currentCutoff(any())).thenReturn(FAR_CUTOFF);
        LocalDateTime now = FIXED_NOW;

        shieldOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(1L)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Rúnico")
                .customDescription("Absorbe fallos prácticos")
                .coinPrice(350)
                .totalStock(10)
                .availableStock(7)
                .active(true)
                .deleted(false)
                .charges(2)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .iconShape(2)
                .iconVariant("azure")
                .createdAt(now)
                .updatedAt(now)
                .build();

        xpBoostOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(2L)
                .courseId(COURSE_ID)
                .templateId("tpl-boost-xp")
                .itemType(ItemType.BOOST_XP)
                .customName("Elixir de XP")
                .customDescription("Multiplica XP")
                .coinPrice(400)
                .totalStock(null)
                .availableStock(null)
                .active(true)
                .deleted(false)
                .multiplier(new BigDecimal("1.50"))
                .boostMode(BoostMode.TTL)
                .durationMinutes(120)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    @Test
    @DisplayName("CA1: Un alumno matriculado ve las ofertas activas con configuración y stock")
    void getCourseCatalogSuccess() {
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(shieldOffer, xpBoostOffer)));

        List<StorefrontOfferDto> result = storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, CatalogListQuery.firstPage(), STUDENT_ROLES).content();

        assertNotNull(result);
        assertEquals(2, result.size());

        StorefrontOfferDto shieldDto = result.get(0);
        assertEquals("Escudo Rúnico", shieldDto.getName());
        assertEquals(ItemType.SHIELD, shieldDto.getItemType());
        assertEquals(350, shieldDto.getCoinPrice());
        assertEquals(10, shieldDto.getTotalStock());
        assertEquals(7, shieldDto.getAvailableStock());
        assertTrue(shieldDto.getLimitedStock());
        assertEquals("shield-rune", shieldDto.getIcon());
        assertEquals(2, shieldDto.getIconShape());
        assertEquals("azure", shieldDto.getIconVariant());
        assertEquals("Escudo", shieldDto.getBadgeLabel());
        assertNotNull(shieldDto.getConfiguration());
        assertEquals(2, shieldDto.getConfiguration().getCharges());
        assertEquals("Absorbe hasta 2 fallos (Solo ejercicios prácticos)", shieldDto.getConfiguration().getEffectSummary());
        // Task #9331: no active offer outlives the cohort, so the effective deadline is the cutoff.
        assertEquals(FAR_CUTOFF, shieldDto.getPublicationExpiresAt());

        StorefrontOfferDto xpDto = result.get(1);
        assertEquals("Elixir de XP", xpDto.getName());
        assertNull(xpDto.getTotalStock());
        assertNull(xpDto.getAvailableStock());
        assertFalse(xpDto.getLimitedStock());
        assertEquals("potion-violet", xpDto.getIcon());
        assertEquals("Multiplica XP x1,5 (Duración: 120 min)", xpDto.getConfiguration().getEffectSummary());
        assertEquals(FAR_CUTOFF, xpDto.getPublicationExpiresAt());

        verify(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);
        verify(offerRepository).findAll(anySpec(), any(Pageable.class));
    }

    @Test
    @DisplayName("Robot skins: the listing creates the course skin offers first, and a skin offer carries its skin id and icon")
    void getCourseCatalogSeedsAndMapsRobotSkins() {
        CourseCatalogOfferEntity skinOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(77L).courseId(COURSE_ID).templateId("tpl-skin-robot-gold").itemType(ItemType.ROBOT_SKIN)
                .customName("Skin de robot: Dorado").coinPrice(900).active(true).deleted(false)
                .iconShape(1).iconVariant("default").build();
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(skinOffer)));

        StorefrontOfferDto dto = storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID,
                STUDENT_ID, CatalogListQuery.firstPage(), STUDENT_ROLES).content().get(0);

        verify(robotSkinOfferSeeder).ensureOffers(TestOrganizations.ORG_A, COURSE_ID);
        assertEquals("ROBOT_SKIN_GOLD", dto.getRobotSkinId());
        assertEquals("robot-gold", dto.getIcon());
        assertEquals("Skin de robot", dto.getBadgeLabel());
        assertFalse(dto.getLimitedStock());
    }

    @Test
    @DisplayName("Robot skins: an offer of any other type has no skin id")
    void otherOffersHaveNoRobotSkinId() {
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(shieldOffer)));

        StorefrontOfferDto dto = storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID,
                STUDENT_ID, CatalogListQuery.firstPage(), STUDENT_ROLES).content().get(0);

        assertNull(dto.getRobotSkinId());
    }

    @Test
    @DisplayName("CA3: Filtrar ofertas por tipo de ítem")
    void getCourseCatalogFilteredByType() {
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(shieldOffer)));

        List<StorefrontOfferDto> result = storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, new CatalogListQuery(ItemType.SHIELD, null, null, null, null, 0, 20), STUDENT_ROLES).content();

        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals(ItemType.SHIELD, result.get(0).getItemType());

        verify(offerRepository).findAll(anySpec(), any(Pageable.class));
    }

    @Test
    @DisplayName("Las ofertas vencidas no aparecen y las ofertas sin TTL siguen visibles")
    void getCourseCatalogOmitsExpiredPublications() {
        shieldOffer.setPublicationExpiresAt(FIXED_NOW.minusMinutes(1));
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(xpBoostOffer)));

        List<StorefrontOfferDto> result = storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, CatalogListQuery.firstPage(), STUDENT_ROLES).content();

        assertEquals(1, result.size());
        assertEquals(xpBoostOffer.getId(), result.get(0).getId());
        assertTrue(shieldOffer.getActive());
    }

    @Test
    @DisplayName("La oferta deja de estar publicada exactamente al vencer")
    void publicationExpiryBoundary() {
        LocalDateTime expiry = FIXED_NOW;
        shieldOffer.setPublicationExpiresAt(expiry);

        assertTrue(shieldOffer.isPublishedAt(expiry.minusNanos(1)));
        assertFalse(shieldOffer.isPublishedAt(expiry));
        assertFalse(shieldOffer.isPublishedAt(expiry.plusNanos(1)));
    }

    @Test
    @DisplayName("CA2: Alumno no matriculado recibe StudentNotEnrolledException")
    void getCourseCatalogUnenrolledStudent() {
        doThrow(new StudentNotEnrolledException("unauthorized-student", COURSE_ID))
                .when(courseMembershipService).requireStudent(COURSE_ID, "unauthorized-student");

        assertThrows(StudentNotEnrolledException.class, () ->
                storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, "unauthorized-student", CatalogListQuery.firstPage(), STUDENT_ROLES));

        verify(courseMembershipService).requireStudent(COURSE_ID, "unauthorized-student");
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("La vitrina mapea publicationExpiresAt cuando la oferta tiene TTL")
    void getCourseCatalogMapsPublicationExpiresAtWhenPresent() {
        LocalDateTime futureExpiry = FIXED_NOW.plusHours(2);
        shieldOffer.setPublicationExpiresAt(futureExpiry);
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(shieldOffer)));

        List<StorefrontOfferDto> result = storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, CatalogListQuery.firstPage(), STUDENT_ROLES).content();

        assertEquals(1, result.size());
        assertEquals(futureExpiry, result.get(0).getPublicationExpiresAt());
    }

    @Test
    @DisplayName("US-098 CA1: Alumno matriculado consulta detalle de item activo exitosamente")
    void getOfferDetailSuccessAsStudent() {
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        StorefrontOfferDto result = storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, UserRole.fromHeader("ROLE_STUDENT"));

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals("Escudo Rúnico", result.getName());
        assertEquals(ItemType.SHIELD, result.getItemType());
        assertEquals(350, result.getCoinPrice());
        assertTrue(result.getActive());
        assertEquals("ACTIVE", result.getStatus());
        assertEquals(2, result.getIconShape());
        assertEquals("azure", result.getIconVariant());
        assertNotNull(result.getConfiguration());

        verify(offerRepository).findIncludingLegacyById(TestOrganizations.ORG_A, 1L);
        verify(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);
    }

    @Test
    @DisplayName("US-098 CA2: Item inexistente lanza ItemNotFoundException")
    void getOfferDetailNotFound() {
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 99L)).thenReturn(Optional.empty());

        assertThrows(OfferNotFoundException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 99L, STUDENT_ID, UserRole.fromHeader("ROLE_STUDENT")));

        verify(offerRepository).findIncludingLegacyById(TestOrganizations.ORG_A, 99L);
        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("US-098: Alumno no matriculado recibe StudentNotEnrolledException al consultar detalle")
    void getOfferDetailUnenrolledStudent() {
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));
        doThrow(new StudentNotEnrolledException("unauthorized-student", COURSE_ID))
                .when(courseMembershipService).requireStudent(COURSE_ID, "unauthorized-student");

        assertThrows(StudentNotEnrolledException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, "unauthorized-student", UserRole.fromHeader("ROLE_STUDENT")));

        verify(courseMembershipService).requireStudent(COURSE_ID, "unauthorized-student");
    }

    @Test
    @DisplayName("US-098 CA3: Alumno consultando item inactivo recibe ItemNotAvailableException")
    void getOfferDetailInactiveItemAsStudent() {
        CourseCatalogOfferEntity inactiveOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(3L)
                .courseId(COURSE_ID)
                .itemType(ItemType.SHIELD)
                .customName("Escudo Desactivado")
                .coinPrice(100)
                .active(false)
                .deleted(false)
                .build();

        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 3L)).thenReturn(Optional.of(inactiveOffer));

        assertThrows(OfferNotAvailableException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 3L, STUDENT_ID, UserRole.fromHeader("ROLE_STUDENT")));
    }

    @Test
    @DisplayName("Admin puede consultar detalle incluso si item está inactivo")
    void getOfferDetailInactiveItemAsAdmin() {
        CourseCatalogOfferEntity inactiveOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(3L)
                .courseId(COURSE_ID)
                .itemType(ItemType.SHIELD)
                .customName("Escudo Desactivado")
                .coinPrice(100)
                .active(false)
                .deleted(false)
                .build();

        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 3L)).thenReturn(Optional.of(inactiveOffer));

        StorefrontOfferDto result = storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 3L, "admin-1", UserRole.fromHeader("ROLE_ADMIN"));

        assertNotNull(result);
        assertEquals(3L, result.getId());
        assertFalse(result.getActive());
        assertEquals("INACTIVE", result.getStatus());
        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("Profesor no asignado al curso recibe ProfessorNotAssignedToCourseException")
    void getOfferDetailProfessorNotAssigned() {
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE_ID))
                .when(courseMembershipService).requireProfessor(COURSE_ID, "prof-unassigned", CourseAccessLevel.READ);

        assertThrows(ProfessorNotAssignedToCourseException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, "prof-unassigned", UserRole.fromHeader("ROLE_PROFESSOR")));
    }

    @Test
    @DisplayName("Consulta de detalle por curso exitosa")
    void getOfferDetailForCourseSuccess() {
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(shieldOffer));

        StorefrontOfferDto result = storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A, COURSE_ID, 1L, STUDENT_ID, UserRole.fromHeader("ROLE_STUDENT"));

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals("Escudo Rúnico", result.getName());
    }

    @Test
    @DisplayName("Consulta de detalle por curso inexistente lanza ItemNotFoundException")
    void getOfferDetailForCourseNotFound() {
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 99L, COURSE_ID)).thenReturn(Optional.empty());

        assertThrows(OfferNotFoundException.class, () ->
                storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A, COURSE_ID, 99L, STUDENT_ID, UserRole.fromHeader("ROLE_STUDENT")));
    }

    @Test
    @DisplayName("US-5214 T01: ADMINISTRATIVE no recibe la vista de administrador del detalle")
    void shouldNotTreatSubstringAsAdmin() {
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));
        doThrow(new StudentNotEnrolledException("unauthorized-student", COURSE_ID))
                .when(courseMembershipService).requireStudent(COURSE_ID, "unauthorized-student");

        assertThrows(StudentNotEnrolledException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, "unauthorized-student", UserRole.fromHeader("ADMINISTRATIVE")));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("US-5214 T03: sin id de usuario el detalle no se saltea la matrícula y falla cerrado")
    void getOfferDetail_blankStudentId_isDeniedWithoutQueryingEnrollment(String userId) {
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        assertThrows(StudentNotEnrolledException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, userId, Set.of()));

        verifyNoInteractions(courseMembershipService);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("US-5214 T03: sin id de usuario el detalle por curso no se saltea la matrícula")
    void getOfferDetailForCourse_blankStudentId_isDeniedWithoutQueryingEnrollment(String userId) {
        assertThrows(StudentNotEnrolledException.class, () ->
                storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A, COURSE_ID, 1L, userId, UserRole.fromHeader("STUDENT")));

        verifyNoInteractions(courseMembershipService, courseMarketAvailabilityService,
                offerRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "MS"})
    @DisplayName("US-5214 T05: ADMIN y MS ven el listado de la vitrina sin el chequeo de matrícula")
    void getCourseCatalog_bypassRole_skipsEnrollment(String role) {
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(shieldOffer)));

        List<StorefrontOfferDto> result = storefrontCatalogService.getCourseCatalog(
                TestOrganizations.ORG_A, COURSE_ID, "student-not-enrolled", CatalogListQuery.firstPage(), Set.of(UserRole.valueOf(role))).content();

        assertEquals(1, result.size());
        verifyNoInteractions(courseMembershipService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GESTOR", "STUDENT"})
    @DisplayName("US-5214 T05: GESTOR (hasta Q-024) y STUDENT siguen pasando por el chequeo de matrícula del listado")
    void getCourseCatalog_otherRoles_checkEnrollment(String role) {
        doThrow(new StudentNotEnrolledException("student-not-enrolled", COURSE_ID))
                .when(courseMembershipService).requireStudent(COURSE_ID, "student-not-enrolled");

        assertThrows(StudentNotEnrolledException.class, () -> storefrontCatalogService.getCourseCatalog(
                TestOrganizations.ORG_A, COURSE_ID, "student-not-enrolled", CatalogListQuery.firstPage(), Set.of(UserRole.valueOf(role))));

        verifyNoInteractions(offerRepository);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("US-5214 T05: con un rol que saltea la matrícula, un id en blanco igual se rechaza en el listado")
    void getCourseCatalog_bypassRoleWithBlankId_isDenied(String userId) {
        assertThrows(StudentNotEnrolledException.class, () ->
                storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, userId, CatalogListQuery.firstPage(), Set.of(UserRole.MS)));

        verifyNoInteractions(courseMembershipService, offerRepository);
    }

    @Test
    @DisplayName("US-5214 T05: un servicio MS ve el detalle sin el chequeo de matrícula de X-User-Id")
    void getOfferDetail_msService_skipsEnrollment() {
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(shieldOffer));

        StorefrontOfferDto result = storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A, 
                COURSE_ID, 1L, "student-not-enrolled", Set.of(UserRole.MS));

        assertEquals(1L, result.getId());
        verifyNoInteractions(courseMembershipService);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("US-5214 T05: con un rol que saltea la matrícula, un id en blanco igual se rechaza en el detalle")
    void getOfferDetail_bypassRoleWithBlankId_isDenied(String userId) {
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        assertThrows(StudentNotEnrolledException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, userId, Set.of(UserRole.MS)));

        verifyNoInteractions(courseMembershipService);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("US-5214 T03: un profesor sin id no se saltea el chequeo de asignación")
    void getOfferDetail_blankProfessorId_isDeniedWithoutQueryingAssignment(String userId) {
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        assertThrows(ProfessorNotAssignedToCourseException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, userId, UserRole.fromHeader("ROLE_PROFESSOR")));

        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("US-5219 T04: un alumno recibe catalog-offer-expired en el detalle por curso de una oferta vencida")
    void getOfferDetailForCourse_shouldThrowCatalogOfferExpired_whenStudentAndOfferExpired() {
        shieldOffer.setPublicationExpiresAt(FIXED_NOW.minusMinutes(1));
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(shieldOffer));

        assertThrows(CatalogOfferExpiredException.class, () ->
                storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A, COURSE_ID, 1L, STUDENT_ID, STUDENT_ROLES));

        assertTrue(shieldOffer.getActive());
        verify(offerRepository, never()).save(any());
    }

    @Test
    @DisplayName("US-5219 T04: un alumno recibe catalog-offer-expired en el detalle de una oferta vencida")
    void getOfferDetail_shouldThrowCatalogOfferExpired_whenStudentAndOfferExpired() {
        shieldOffer.setPublicationExpiresAt(FIXED_NOW.minusMinutes(1));
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        assertThrows(CatalogOfferExpiredException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, STUDENT_ROLES));
    }

    @Test
    @DisplayName("US-5219 T04: la oferta ya está vencida en el instante exacto de publicationExpiresAt")
    void getOfferDetail_shouldThrowCatalogOfferExpired_whenStudentAndOfferExpiresNow() {
        shieldOffer.setPublicationExpiresAt(FIXED_NOW);
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        assertThrows(CatalogOfferExpiredException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, STUDENT_ROLES));
    }

    @Test
    @DisplayName("US-5219 T04: una oferta que todavía no venció se sigue mostrando al alumno")
    void getOfferDetail_shouldReturnOffer_whenStudentAndOfferNotYetExpired() {
        LocalDateTime expiry = FIXED_NOW.plusNanos(1);
        shieldOffer.setPublicationExpiresAt(expiry);
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        StorefrontOfferDto result = storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, STUDENT_ROLES);

        assertEquals(1L, result.getId());
        assertEquals(expiry, result.getPublicationExpiresAt());
    }

    @Test
    @DisplayName("US-5219 T04: una oferta inactiva y vencida responde como inactiva, igual que la compra")
    void getOfferDetail_shouldThrowOfferNotAvailable_whenStudentAndOfferInactiveAndExpired() {
        shieldOffer.setActive(false);
        shieldOffer.setPublicationExpiresAt(FIXED_NOW.minusMinutes(1));
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        assertThrows(OfferNotAvailableException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, STUDENT_ROLES));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR", "MS"})
    @DisplayName("US-5219 T04: ADMIN, GESTOR y MS siguen viendo el detalle de una oferta vencida")
    void getOfferDetail_shouldReturnOffer_whenBypassRoleAndOfferExpired(String role) {
        shieldOffer.setPublicationExpiresAt(FIXED_NOW.minusMinutes(1));
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        StorefrontOfferDto result = storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, "admin-1", Set.of(UserRole.valueOf(role)));

        assertEquals(1L, result.getId());
        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("US-5219 T04: con STUDENT y PROFESSOR a la vez, el profesor asignado sigue viendo la oferta vencida")
    void getOfferDetail_shouldReturnOffer_whenStudentAndAssignedProfessorAndOfferExpired() {
        shieldOffer.setPublicationExpiresAt(FIXED_NOW.minusMinutes(1));
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        StorefrontOfferDto result = storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 
                1L, "prof-1", Set.of(UserRole.STUDENT, UserRole.PROFESSOR));

        assertEquals(1L, result.getId());
        verify(courseMembershipService).requireProfessor(COURSE_ID, "prof-1", CourseAccessLevel.READ);
        verify(courseMembershipService, never()).requireStudent(any(), any());
    }

    @Test
    @DisplayName("US-5219 T04: el profesor asignado sigue viendo el detalle de una oferta vencida")
    void getOfferDetail_shouldReturnOffer_whenAssignedProfessorAndOfferExpired() {
        shieldOffer.setPublicationExpiresAt(FIXED_NOW.minusMinutes(1));
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        StorefrontOfferDto result = storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, "prof-1", Set.of(UserRole.PROFESSOR));

        assertEquals(1L, result.getId());
        verify(courseMembershipService).requireProfessor(COURSE_ID, "prof-1", CourseAccessLevel.READ);
        verify(courseMembershipService, never()).requireStudent(any(), any());
    }

    @Test
    @DisplayName("US-7362 T03: vitrina de curso con mercado deshabilitado rechaza con 403 CourseMarketDisabledException")
    void getCourseCatalog_whenMarketDisabled_throwsCourseMarketDisabledException() {
        when(courseMarketAvailabilityService.requireEnabled(COURSE_ID, STUDENT_ID))
                .thenThrow(new CourseMarketDisabledException(COURSE_ID));

        assertThrows(CourseMarketDisabledException.class, () ->
                storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, CatalogListQuery.firstPage(), STUDENT_ROLES));

        verifyNoInteractions(courseMembershipService, offerRepository);
    }

    @Test
    @DisplayName("US-7362 T03: vitrina de curso propaga 503 CourseServiceUnavailableException")
    void getCourseCatalog_whenCursosUnavailable_propagatesException() {
        when(courseMarketAvailabilityService.requireEnabled(COURSE_ID, STUDENT_ID))
                .thenThrow(new CourseServiceUnavailableException());

        assertThrows(CourseServiceUnavailableException.class, () ->
                storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, CatalogListQuery.firstPage(), STUDENT_ROLES));

        verifyNoInteractions(courseMembershipService, offerRepository);
    }

    @Test
    @DisplayName("US-7362 T03: detalle por curso con mercado deshabilitado rechaza antes del lookup en BD")
    void getOfferDetailForCourse_whenMarketDisabled_throwsBeforeDatabaseLookup() {
        when(courseMarketAvailabilityService.requireEnabled(COURSE_ID, STUDENT_ID))
                .thenThrow(new CourseMarketDisabledException(COURSE_ID));

        assertThrows(CourseMarketDisabledException.class, () ->
                storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A, COURSE_ID, 1L, STUDENT_ID, STUDENT_ROLES));

        verifyNoInteractions(courseMembershipService, offerRepository);
    }

    @Test
    @DisplayName("US-7362 T03: detalle por curso propaga 503 CourseServiceUnavailableException")
    void getOfferDetailForCourse_whenCursosUnavailable_propagatesException() {
        when(courseMarketAvailabilityService.requireEnabled(COURSE_ID, STUDENT_ID))
                .thenThrow(new CourseServiceUnavailableException());

        assertThrows(CourseServiceUnavailableException.class, () ->
                storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A, COURSE_ID, 1L, STUDENT_ID, STUDENT_ROLES));

        verifyNoInteractions(courseMembershipService, offerRepository);
    }

    @Test
    @DisplayName("US-7362 T03: detalle legacy con mercado deshabilitado rechaza después del lookup en BD")
    void getOfferDetail_whenMarketDisabled_throwsAfterDatabaseLookup() {
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));
        when(courseMarketAvailabilityService.requireEnabled(COURSE_ID, STUDENT_ID))
                .thenThrow(new CourseMarketDisabledException(COURSE_ID));

        assertThrows(CourseMarketDisabledException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, STUDENT_ROLES));

        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("US-7362 T03: detalle legacy propaga 503 CourseServiceUnavailableException")
    void getOfferDetail_whenCursosUnavailable_propagatesException() {
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));
        when(courseMarketAvailabilityService.requireEnabled(COURSE_ID, STUDENT_ID))
                .thenThrow(new CourseServiceUnavailableException());

        assertThrows(CourseServiceUnavailableException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, STUDENT_ROLES));

        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("US-7373 T04: caída de Cursos en requireProfessor propaga 503 en detalle legacy para profesor")
    void getOfferDetail_whenCursosUnavailableForProfessor_propagatesException() {
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));
        doThrow(new CourseServiceUnavailableException())
                .when(courseMembershipService).requireProfessor(COURSE_ID, "prof-1", CourseAccessLevel.READ);

        assertThrows(CourseServiceUnavailableException.class, () ->
                storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, "prof-1", Set.of(UserRole.PROFESSOR)));

        verify(courseMembershipService).requireProfessor(COURSE_ID, "prof-1", CourseAccessLevel.READ);
    }

    @Test
    @DisplayName("US-7373 T04: detalle por curso valida lectura de profesor mediante requireProfessor")
    void getOfferDetailForCourse_whenAssignedProfessor_validatesWithRequireProfessor() {
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(shieldOffer));

        StorefrontOfferDto result = storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A, 
                COURSE_ID, 1L, "prof-1", Set.of(UserRole.PROFESSOR));

        assertNotNull(result);
        assertEquals(1L, result.getId());
        verify(courseMembershipService).requireProfessor(COURSE_ID, "prof-1", CourseAccessLevel.READ);
    }

    @Test
    @DisplayName("US-7373 T04: caída de Cursos en requireProfessor propaga 503 en detalle por curso para profesor")
    void getOfferDetailForCourse_whenCursosUnavailableForProfessor_propagatesException() {
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 1L, COURSE_ID)).thenReturn(Optional.of(shieldOffer));
        doThrow(new CourseServiceUnavailableException())
                .when(courseMembershipService).requireProfessor(COURSE_ID, "prof-1", CourseAccessLevel.READ);

        assertThrows(CourseServiceUnavailableException.class, () ->
                storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A, COURSE_ID, 1L, "prof-1", Set.of(UserRole.PROFESSOR)));

        verify(courseMembershipService).requireProfessor(COURSE_ID, "prof-1", CourseAccessLevel.READ);
    }

    @Test
    @DisplayName("Task #9331: at or after the current cohort cutoff the listing is empty")
    void getCourseCatalog_whenCurrentCutoffReached_returnsNothing() {
        shieldOffer.setPublicationExpiresAt(null);
        when(cohortCutoffResolver.currentCutoff(COURSE_ID)).thenReturn(FIXED_NOW);

        List<StorefrontOfferDto> result =
                storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, CatalogListQuery.firstPage(), STUDENT_ROLES).content();

        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("Task #9331: the listing shows the effective deadline, capped by the current cohort cutoff")
    void getCourseCatalog_showsDeadlineCappedByTheCurrentCutoff() {
        shieldOffer.setPublicationExpiresAt(FIXED_NOW.plusDays(3));
        when(cohortCutoffResolver.currentCutoff(COURSE_ID)).thenReturn(FIXED_NOW.plusHours(2));
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(shieldOffer)));

        List<StorefrontOfferDto> result =
                storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, CatalogListQuery.firstPage(), STUDENT_ROLES).content();

        assertEquals(FIXED_NOW.plusHours(2), result.get(0).getPublicationExpiresAt());
    }

    @Test
    @DisplayName("Task #9331: a student detail past the current cohort cutoff answers catalog-offer-expired")
    void getOfferDetail_whenCurrentCutoffReached_throwsExpiredForStudents() {
        shieldOffer.setPublicationExpiresAt(FIXED_NOW.plusDays(3));
        when(cohortCutoffResolver.currentCutoff(COURSE_ID)).thenReturn(FIXED_NOW.minusMinutes(1));
        when(offerRepository.findIncludingLegacyById(TestOrganizations.ORG_A, 1L)).thenReturn(Optional.of(shieldOffer));

        assertThrows(CatalogOfferExpiredException.class,
                () -> storefrontCatalogService.getOfferDetail(TestOrganizations.ORG_A, 1L, STUDENT_ID, STUDENT_ROLES));
    }

    @Test
    @DisplayName("Task #9331: Cursos unavailable for the end date propagates 503 on the listing")
    void getCourseCatalog_whenCutoffUnavailable_propagatesException() {
        when(cohortCutoffResolver.currentCutoff(COURSE_ID)).thenThrow(new CourseServiceUnavailableException());

        assertThrows(CourseServiceUnavailableException.class,
                () -> storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, CatalogListQuery.firstPage(), STUDENT_ROLES));

        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("AI_CREDITS: Storefront expone packages_available obtenido de LLM")
    void storefrontShouldExposePackagesAvailableForAiCredits() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity aiOffer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(100L)
                .courseId(COURSE_ID)
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Créditos IA Pack")
                .coinPrice(150)
                .creditsQuantity(500)
                .capacityPoolId(poolId)
                .active(true)
                .deleted(false)
                .availableStock(10)
                .totalStock(10)
                .createdAt(FIXED_NOW)
                .updatedAt(FIXED_NOW)
                .build();

        when(cohortCutoffResolver.currentCutoff(COURSE_ID)).thenReturn(FAR_CUTOFF);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 100L, COURSE_ID))
                .thenReturn(Optional.of(aiOffer));
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId))
                .thenReturn(new LlmPoolDto("b8-candidate-1", poolId, "OPEN", 1L, "CREDITS_V1", 1000L, 500L, 0L, 0L, 0L, 10, 25, null, null));

        StorefrontOfferDto dto = storefrontCatalogService.getOfferDetailForCourse(
                TestOrganizations.ORG_A, COURSE_ID, 100L, STUDENT_ID, STUDENT_ROLES
        );

        assertNotNull(dto);
        assertEquals(500, dto.getCreditsQuantity());
        assertEquals(25, dto.getPackagesAvailable());
        assertNotNull(dto.getConfiguration());
        assertEquals(25, dto.getConfiguration().getPackagesAvailable());
        verify(llmClient).getPool(TestOrganizations.ORG_A, COURSE_ID, poolId);
    }

    @Test
    @DisplayName("AI_CREDITS: Storefront tolera falla de LLM y expone packages_available como null")
    void storefrontShouldHandleLlmFailureGracefullyWithoutBreakingView() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity aiOffer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(101L)
                .courseId(COURSE_ID)
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Créditos IA Pack Caído")
                .coinPrice(150)
                .creditsQuantity(500)
                .capacityPoolId(poolId)
                .active(true)
                .deleted(false)
                .availableStock(10)
                .totalStock(10)
                .createdAt(FIXED_NOW)
                .updatedAt(FIXED_NOW)
                .build();

        when(cohortCutoffResolver.currentCutoff(COURSE_ID)).thenReturn(FAR_CUTOFF);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 101L, COURSE_ID))
                .thenReturn(Optional.of(aiOffer));
        when(llmClient.getPool(TestOrganizations.ORG_A, COURSE_ID, poolId))
                .thenThrow(new LlmCreditMarketException("service down", "llm_unavailable", 503, true, false));

        StorefrontOfferDto dto = storefrontCatalogService.getOfferDetailForCourse(
                TestOrganizations.ORG_A, COURSE_ID, 101L, STUDENT_ID, STUDENT_ROLES
        );

        assertNotNull(dto);
        assertEquals(500, dto.getCreditsQuantity());
        assertNull(dto.getPackagesAvailable());
        assertNotNull(dto.getConfiguration());
        assertNull(dto.getConfiguration().getPackagesAvailable());
        verify(llmClient).getPool(TestOrganizations.ORG_A, COURSE_ID, poolId);
    }

    private CourseCatalogOfferEntity lifeOffer(long id, Integer livesGranted) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).id(id).courseId(COURSE_ID)
                .templateId("tpl-life").itemType(ItemType.LIFE).customName("Vida " + id).coinPrice(100)
                .livesGranted(livesGranted).active(true).deleted(false).createdAt(FIXED_NOW).updatedAt(FIXED_NOW).build();
    }

    private List<StorefrontOfferDto> listing(CourseCatalogOfferEntity... offers) {
        when(offerRepository.findAll(anySpec(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(offers)));
        return storefrontCatalogService.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID,
                CatalogListQuery.firstPage(), STUDENT_ROLES).content();
    }

    @Test
    @DisplayName("Life packs above the course maximum are flagged, the rest are not; the maximum is read once")
    void listingFlagsLifePacksAboveTheCap() {
        when(courseLifeClient.getMaxLives(COURSE_ID)).thenReturn(3);

        List<StorefrontOfferDto> result = listing(lifeOffer(10L, 1), lifeOffer(11L, 3), lifeOffer(12L, 5), shieldOffer);

        assertEquals(Boolean.FALSE, result.get(0).getExceedsLifeCap());
        assertEquals(Boolean.FALSE, result.get(1).getExceedsLifeCap());
        assertEquals(Boolean.TRUE, result.get(2).getExceedsLifeCap());
        assertNull(result.get(3).getExceedsLifeCap());
        verify(courseLifeClient, times(1)).getMaxLives(COURSE_ID);
    }

    @ParameterizedTest(name = "lives_granted={0}, max_lives={1} -> exceeds={2}")
    @CsvSource(value = {"null,1,false", "0,0,true", "3,3,false", "4,3,true"}, nullValues = "null")
    @DisplayName("A missing or non-positive lives_granted counts as one life, like the purchase does")
    void flagUsesThePurchaseLifeNormalisation(Integer livesGranted, int maxLives, boolean expected) {
        when(courseLifeClient.getMaxLives(COURSE_ID)).thenReturn(maxLives);

        assertEquals(expected, listing(lifeOffer(10L, livesGranted)).get(0).getExceedsLifeCap());
    }

    @Test
    @DisplayName("Without life offers the course maximum is never read and the flag is null")
    void listingWithoutLifeOffersDoesNotCallCourses() {
        List<StorefrontOfferDto> result = listing(shieldOffer, xpBoostOffer);

        assertNull(result.get(0).getExceedsLifeCap());
        assertNull(result.get(1).getExceedsLifeCap());
        verifyNoInteractions(courseLifeClient);
    }

    @Test
    @DisplayName("When Courses cannot be read the flag is null, the listing still works and Courses is asked once")
    void listingSurvivesAnUnreadableCap() {
        when(courseLifeClient.getMaxLives(COURSE_ID)).thenThrow(new CourseServiceUnavailableException());

        List<StorefrontOfferDto> result = listing(lifeOffer(10L, 1), lifeOffer(11L, 5));

        assertEquals(2, result.size());
        assertNull(result.get(0).getExceedsLifeCap());
        assertNull(result.get(1).getExceedsLifeCap());
        verify(courseLifeClient, times(1)).getMaxLives(COURSE_ID);
    }

    @Test
    @DisplayName("The offer detail flags a life pack above the cap and leaves other types null without calling Courses")
    void detailFlagsLifePacksAboveTheCap() {
        CourseCatalogOfferEntity life = lifeOffer(10L, 5);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 10L, COURSE_ID))
                .thenReturn(Optional.of(life));
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 1L, COURSE_ID))
                .thenReturn(Optional.of(shieldOffer));
        when(courseLifeClient.getMaxLives(COURSE_ID)).thenReturn(3);

        StorefrontOfferDto lifeDto = storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A,
                COURSE_ID, 10L, STUDENT_ID, STUDENT_ROLES);
        StorefrontOfferDto shieldDto = storefrontCatalogService.getOfferDetailForCourse(TestOrganizations.ORG_A,
                COURSE_ID, 1L, STUDENT_ID, STUDENT_ROLES);

        assertEquals(Boolean.TRUE, lifeDto.getExceedsLifeCap());
        assertNull(shieldDto.getExceedsLifeCap());
        verify(courseLifeClient, times(1)).getMaxLives(COURSE_ID);
    }

    @SuppressWarnings("unchecked")
    private static Specification<CourseCatalogOfferEntity> anySpec() {
        return org.mockito.ArgumentMatchers.any(Specification.class);
    }
}
