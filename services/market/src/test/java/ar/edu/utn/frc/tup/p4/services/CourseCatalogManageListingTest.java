package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogManageDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.mappers.OfferConfigurationMapper;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.CatalogOfferRules;
import ar.edu.utn.frc.tup.p4.services.impl.CohortCutoffResolver;
import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.services.impl.AiCreditsPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.CourseCatalogManageServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationEditor;
import ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.TtlBoostPolicy;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Database filtering, ordering and paging of the staff management listing,
 * run against the real repository on H2.
 */
@DataJpaTest
@ExtendWith(MockitoExtension.class)
class CourseCatalogManageListingTest {

    /** Own course: the H2 database is shared with tests that commit offers. */
    private static final String COURSE_ID = "COURSE_MANAGE_LISTING";
    private static final String PROFESSOR_ID = "201";
    private static final Set<UserRole> PROFESSOR_ROLES = Set.of(UserRole.PROFESSOR);
    private static final Instant FIXED_INSTANT = Instant.parse("2026-09-22T12:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDateTime FIXED_NOW = LocalDateTime.ofInstant(FIXED_INSTANT, UTC);

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    /** Database id to the id the scenario names. */
    private final Map<Long, Long> scenarioIds = new HashMap<>();
    @Mock
    private BaseTemplateRepository templateRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private CourseMembershipService courseMembershipService;
    @Mock
    private Clock clock;
    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;
    @Mock
    private CatalogOfferNoticeService offerNoticeService;
    @Mock
    private CohortCutoffResolver cutoffResolver;

    private CourseCatalogManageServiceImpl service;

    @BeforeEach
    void setUp() {
        lenient().when(clock.instant()).thenReturn(FIXED_INSTANT);
        lenient().when(clock.getZone()).thenReturn(UTC);
        service = new CourseCatalogManageServiceImpl(offerRepository,
                new CatalogOfferRules(templateRepository, orderRepository), courseMembershipService,
                new OfferConfigurationMapper(), clock, courseMarketAvailabilityService, offerNoticeService,
                new TtlBoostPolicy(false),
                new OfferPublicationEditor(new OfferPublicationPolicy(clock), cutoffResolver,
                        new TtlBoostPolicy(false), clock),
                new AiCreditsPolicy(new AiCreditsProperties()), null,
                new TransactionTemplate(mock(PlatformTransactionManager.class)), null);

        CourseCatalogOfferEntity active = offer("Escudo Rúnico", "Absorbe fallos", ItemType.SHIELD, 350, 5);
        CourseCatalogOfferEntity xp = offer("Elixir de XP", "Multiplica XP", ItemType.BOOST_XP, 400, 9);
        CourseCatalogOfferEntity paused = offer("Árbol de Vida", "Una vida más", ItemType.LIFE, 100, 1);
        paused.setActive(false);
        CourseCatalogOfferEntity markedExpired = offer("Álamo", "Escudo pequeño", ItemType.SHIELD, 100, 0);
        markedExpired.setPublicationExpiredAt(FIXED_NOW.minusDays(1));
        CourseCatalogOfferEntity pastDeadline = offer("Escudo temporal", "Dura poco", ItemType.SHIELD, 200, null);
        pastDeadline.setPublicationExpiresAt(FIXED_NOW.minusMinutes(1));
        save(1L, active);
        save(2L, xp);
        save(3L, paused);
        save(4L, markedExpired);
        save(5L, pastDeadline);
    }

    @Test
    void legacyListingDoesNotTruncateBeyondThePageCap() {
        java.util.stream.IntStream.rangeClosed(1, 125).forEach(index ->
                offerRepository.save(offer("Shield", "Description", ItemType.SHIELD, 100, 0)));
        assertEquals(130, list(CatalogListQuery.firstPage().legacy(null)).content().size());
        assertEquals(100, list(new CatalogListQuery(null, null, null, null, null, 0, 1000)).content().size());
    }

    @Test
    @DisplayName("#353: el detalle de cada oferta es igual a su fila del listado, también pausada, vencida o legacy")
    void detailEqualsTheListingRow() {
        CourseCatalogOfferEntity legacy = offer("Escudo legacy", "Borrado", ItemType.SHIELD, 150, 3);
        legacy.setActive(false);
        legacy.setDeleted(true);
        save(6L, legacy);

        List<CourseCatalogManageDto> rows = list(CatalogListQuery.firstPage().legacy(null)).content();

        assertEquals(6, rows.size());
        for (CourseCatalogManageDto row : rows) {
            assertEquals(row, service.getOfferForManagement(TestOrganizations.ORG_A, COURSE_ID, row.getId(),
                    PROFESSOR_ID, PROFESSOR_ROLES), "offer " + scenarioIds.get(row.getId()));
        }
        verifyNoInteractions(cutoffResolver);
    }

    @Test
    @DisplayName("#353: el detalle no encuentra una oferta de otro curso")
    void detailOfAnotherCourseIsNotFound() {
        CourseCatalogOfferEntity foreign = offer("Escudo ajeno", "Otro curso", ItemType.SHIELD, 100, 0);
        foreign.setCourseId("COURSE_MANAGE_OTHER");
        Long foreignId = offerRepository.save(foreign).getId();

        assertThrows(CatalogOfferNotFoundException.class, () -> service.getOfferForManagement(
                TestOrganizations.ORG_A, COURSE_ID, foreignId, PROFESSOR_ID, PROFESSOR_ROLES));
    }

    private CatalogListQuery query(String status, String search, String sort, int page, int size) {
        return new CatalogListQuery(null, search, sort, status, null, page, size);
    }

    private PageResponseDto<CourseCatalogManageDto> list(CatalogListQuery query) {
        return service.getCourseCatalogForManagement(TestOrganizations.ORG_A, COURSE_ID, query, PROFESSOR_ID, PROFESSOR_ROLES);
    }

    private List<Long> ids(PageResponseDto<CourseCatalogManageDto> page) {
        return page.content().stream().map(offer -> scenarioIds.get(offer.getId())).toList();
    }

    private void save(Long scenarioId, CourseCatalogOfferEntity offer) {
        scenarioIds.put(offerRepository.save(offer).getId(), scenarioId);
    }

    private static CourseCatalogOfferEntity offer(String name, String description, ItemType type,
                                                  int price, Integer unitsSold) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).courseId(COURSE_ID)
                .templateId("tpl-" + name)
                .itemType(type).customName(name).customDescription(description).coinPrice(price)
                .unitsSold(unitsSold).active(true).deleted(false)
                .createdAt(FIXED_NOW).updatedAt(FIXED_NOW).build();
    }

    @Test
    @DisplayName("Sin parámetros lista primero activas, luego pausadas y luego vencidas")
    void defaultListingOrdersByPublicationStateActiveThenPausedThenExpired() {
        PageResponseDto<CourseCatalogManageDto> page = list(CatalogListQuery.firstPage());

        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), ids(page));
        assertEquals(5, page.page().totalElements());
        assertEquals(1, page.page().totalPages());
        assertEquals(20, page.page().size());
    }

    @Test
    @DisplayName("status filtra por estado de publicación: vencida por marca o por fecha límite, pausada o activa")
    void statusFiltersByPublicationState() {
        assertEquals(List.of(1L, 2L), ids(list(query("ACTIVE", null, null, 0, 20))));
        assertEquals(List.of(3L), ids(list(query("INACTIVE", null, null, 0, 20))));
        assertEquals(List.of(4L, 5L), ids(list(query("EXPIRED", null, null, 0, 20))));
        assertEquals(5, list(query("ALL", null, null, 0, 20)).page().totalElements());
        assertEquals(5, list(query(null, null, null, 0, 20)).page().totalElements());
    }

    @Test
    @DisplayName("sort: recent, sold, price_asc, price_desc y name se ordenan por estado y luego por el criterio")
    void sorts() {
        assertEquals(List.of(2L, 1L, 3L, 5L, 4L), ids(list(query(null, null, "recent", 0, 20))));
        // A never-sold offer stores 0 units: 4 and 5 tie and go newest first.
        assertEquals(List.of(2L, 1L, 3L, 5L, 4L), ids(list(query(null, null, "sold", 0, 20))));
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), ids(list(query(null, null, "price_asc", 0, 20))));
        assertEquals(List.of(2L, 1L, 3L, 5L, 4L), ids(list(query(null, null, "price_desc", 0, 20))));
        assertEquals(List.of(2L, 1L, 3L, 4L, 5L), ids(list(query(null, null, "name", 0, 20))));
    }

    @Test
    @DisplayName("q ignora mayúsculas y acentos y mira nombre y descripción")
    void searchIgnoresCaseAndAccents() {
        assertEquals(List.of(1L, 5L, 4L), ids(list(query(null, "ESCUDO", "recent", 0, 20))));
        assertEquals(List.of(3L), ids(list(query(null, "arbol de vida", null, 0, 20))));
        assertEquals(List.of(), ids(list(query(null, "nada", null, 0, 20))));
    }

    @Test
    @DisplayName("item_type, status y q se combinan y los totales cuentan lo filtrado")
    void filtersCombineAndTotalsFollowThem() {
        CatalogListQuery shieldsExpiredEscudo =
                new CatalogListQuery(ItemType.SHIELD, "escudo", "price_asc", "EXPIRED", null, 0, 1);

        PageResponseDto<CourseCatalogManageDto> page = list(shieldsExpiredEscudo);

        assertEquals(List.of(4L), ids(page));
        assertEquals(2, page.page().totalElements());
        assertEquals(2, page.page().totalPages());
    }

    @Test
    @DisplayName("Paginación: segunda página, página más allá de la última y tope de size")
    void paging() {
        PageResponseDto<CourseCatalogManageDto> second = list(query(null, null, "recent", 1, 2));
        assertEquals(List.of(3L, 5L), ids(second));
        assertEquals(1, second.page().number());
        assertEquals(5, second.page().totalElements());
        assertEquals(3, second.page().totalPages());

        PageResponseDto<CourseCatalogManageDto> beyond = list(query(null, null, "recent", 7, 2));
        assertEquals(List.of(), ids(beyond));
        assertEquals(5, beyond.page().totalElements());

        assertEquals(100, list(query(null, null, null, 0, 1000)).page().size());
    }

    @Test
    @DisplayName("Ofertas en estados mezclados a través de dos páginas prueban el orden ACTIVE -> PAUSED -> EXPIRED con orden secundario")
    void mixedStatesAcrossPagesOrderActiveThenPausedThenExpiredWithSecondarySort() {
        CourseCatalogOfferEntity active1 = offer("Active Expensive", "Desc", ItemType.SHIELD, 200, 0);
        CourseCatalogOfferEntity active2 = offer("Active Cheap", "Desc", ItemType.SHIELD, 100, 0);
        CourseCatalogOfferEntity paused1 = offer("Paused Expensive", "Desc", ItemType.SHIELD, 300, 0);
        paused1.setActive(false);
        CourseCatalogOfferEntity paused2 = offer("Paused Cheap", "Desc", ItemType.SHIELD, 150, 0);
        paused2.setActive(false);
        CourseCatalogOfferEntity expired1 = offer("Expired Expensive", "Desc", ItemType.SHIELD, 500, 0);
        expired1.setPublicationExpiredAt(FIXED_NOW.minusDays(1));
        CourseCatalogOfferEntity expired2 = offer("Expired Cheap", "Desc", ItemType.SHIELD, 250, 0);
        expired2.setPublicationExpiredAt(FIXED_NOW.minusDays(1));

        offerRepository.deleteAllById(scenarioIds.keySet());
        scenarioIds.clear();
        save(50L, expired1);
        save(30L, paused1);
        save(10L, active1);
        save(60L, expired2);
        save(40L, paused2);
        save(20L, active2);

        CatalogListQuery page0Query = query(null, null, "price_asc", 0, 3);
        CatalogListQuery page1Query = query(null, null, "price_asc", 1, 3);

        PageResponseDto<CourseCatalogManageDto> page0 = list(page0Query);
        PageResponseDto<CourseCatalogManageDto> page1 = list(page1Query);

        assertEquals(List.of(20L, 10L, 40L), ids(page0));
        assertEquals(List.of(30L, 60L, 50L), ids(page1));
        assertEquals(6, page0.page().totalElements());
        assertEquals(2, page0.page().totalPages());
        assertEquals(0, page0.page().number());
        assertEquals(1, page1.page().number());
    }

    @ParameterizedTest
    @ValueSource(strings = {"BOGUS", "active", "PAUSED"})
    @DisplayName("Un status desconocido responde 400")
    void unknownStatusIsRejected(String status) {
        assertEquals("status", assertThrows(InvalidRequestException.class,
                () -> list(query(status, null, null, 0, 20))).getField());
    }

    @ParameterizedTest
    @ValueSource(strings = {"bogus", "priceAsc", "PRICE_ASC"})
    @DisplayName("Un sort desconocido responde 400")
    void unknownSortIsRejected(String sort) {
        assertEquals("sort", assertThrows(InvalidRequestException.class,
                () -> list(query(null, null, sort, 0, 20))).getField());
    }

    @Test
    @DisplayName("page negativo y size menor a 1 responden 400")
    void invalidPagingIsRejected() {
        assertEquals("page", assertThrows(InvalidRequestException.class,
                () -> list(query(null, null, null, -1, 20))).getField());
        assertEquals("size", assertThrows(InvalidRequestException.class,
                () -> list(query(null, null, null, 0, 0))).getField());
    }

    @Test
    @DisplayName("Forma serializada: content y page con total_elements y total_pages")
    void serializedShape() {
        PageResponseDto<CourseCatalogManageDto> page = list(query("ACTIVE", "escudo", "price_desc", 0, 12));

        String json = JsonMapper.builder().build().writeValueAsString(page);

        assertEquals(List.of(1L), ids(page));
        assertTrue(json.startsWith("{\"content\":[{"), json);
        assertTrue(json.contains("\"id\":" + page.content().get(0).getId() + ","), json);
        assertTrue(json.endsWith("\"page\":{\"size\":12,\"number\":0,\"total_elements\":1,\"total_pages\":1}}"), json);
    }
}
