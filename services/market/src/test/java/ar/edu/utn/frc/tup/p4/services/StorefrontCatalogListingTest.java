package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.storefront.StorefrontOfferDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.mappers.OfferConfigurationMapper;
import ar.edu.utn.frc.tup.p4.models.CatalogListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.impl.CohortCutoffResolver;
import ar.edu.utn.frc.tup.p4.services.impl.StorefrontCatalogServiceImpl;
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
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Database filtering, ordering and paging of the student storefront listing,
 * run against the real repository on H2.
 */
@DataJpaTest
@ExtendWith(MockitoExtension.class)
class StorefrontCatalogListingTest {

    /** Own course: the H2 database is shared with tests that commit offers. */
    private static final String COURSE_ID = "COURSE_STOREFRONT_LISTING";
    private static final String STUDENT_ID = "usr-student-001";
    private static final Set<UserRole> STUDENT_ROLES = Set.of(UserRole.STUDENT);
    private static final Instant FIXED_INSTANT = Instant.parse("2026-09-22T12:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDateTime FIXED_NOW = LocalDateTime.ofInstant(FIXED_INSTANT, UTC);

    @Autowired
    private CourseCatalogOfferRepository offerRepository;
    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;
    @Mock
    private CourseMembershipService courseMembershipService;
    @Mock
    private Clock clock;
    @Mock
    private CohortCutoffResolver cohortCutoffResolver;
    @Mock
    private GatewayCourseLifeParametersClient courseLifeParametersClient;
    @Mock
    private ar.edu.utn.frc.tup.p4.services.impl.RobotSkinOfferSeeder robotSkinOfferSeeder;

    private StorefrontCatalogServiceImpl service;

    /** Database id to the id the scenario names. */
    private final Map<Long, Long> scenarioIds = new HashMap<>();

    /**
     * Ids 1..4 are on sale (sold 5, 0, 9 and 5 units), 5 is past its
     * deadline, 6 is paused, 7 belongs to another course.
     */
    @BeforeEach
    void setUp() {
        service = new StorefrontCatalogServiceImpl(offerRepository, courseMarketAvailabilityService,
                courseMembershipService, new OfferConfigurationMapper(), clock, cohortCutoffResolver, null, courseLifeParametersClient,
                robotSkinOfferSeeder);
        lenient().when(clock.instant()).thenReturn(FIXED_INSTANT);
        lenient().when(clock.getZone()).thenReturn(UTC);
        lenient().when(cohortCutoffResolver.currentCutoff(any())).thenReturn(LocalDateTime.of(2100, 1, 1, 3, 0));

        save(1L, offer("Escudo Rúnico", "Absorbe fallos", ItemType.SHIELD, 350, 10, 7, 5));
        save(2L, offer("Elixir de XP", "Multiplica XP", ItemType.BOOST_XP, 400, null, null, 0));
        save(3L, offer("Árbol de Vida", "Una vida más", ItemType.LIFE, 100, 3, 0, 9));
        save(4L, offer("Álamo", "Escudo pequeño", ItemType.SHIELD, 100, null, null, 5));
        CourseCatalogOfferEntity expired = offer("Escudo vencido", "Ya pasó", ItemType.SHIELD, 10, 5, 5, 50);
        expired.setPublicationExpiresAt(FIXED_NOW.minusMinutes(1));
        save(5L, expired);
        CourseCatalogOfferEntity paused = offer("Escudo pausado", "Pausado", ItemType.SHIELD, 20, 5, 5, 50);
        paused.setActive(false);
        save(6L, paused);
        CourseCatalogOfferEntity otherCourse = offer("Escudo ajeno", "Otro curso", ItemType.SHIELD, 20, null, null, 50);
        otherCourse.setCourseId("OTHER_COURSE");
        save(7L, otherCourse);
    }

    @Test
    void legacyListingDoesNotTruncateBeyondThePageCap() {
        IntStream.rangeClosed(1, 125).forEach(index ->
                offerRepository.save(offer("Shield", "Description", ItemType.SHIELD, 100, null, null, 0)));
        assertEquals(129, list(CatalogListQuery.firstPage().legacy(null)).content().size());
        assertEquals(100, list(new CatalogListQuery(null, null, null, null, null, 0, 1000)).content().size());
    }

    @Test
    @DisplayName("Los totales cuentan solo ofertas publicadas: vencidas y pausadas se descartan antes de paginar")
    void totalsCountOnlyPublishedOffers() {
        PageResponseDto<StorefrontOfferDto> page = list(query(null, null, null, 0, 3));

        assertEquals(List.of(3L, 1L, 4L), ids(page));
        assertEquals(3, page.page().size());
        assertEquals(0, page.page().number());
        assertEquals(4, page.page().totalElements());
        assertEquals(2, page.page().totalPages());
        assertEquals(List.of(2L), ids(list(query(null, null, null, 1, 3))));
    }

    @Test
    @DisplayName("Destacados (sort=featured) es el orden por defecto: más comprados primero, empates por id")
    void featuredIsTheDefaultAndPutsTheMostPurchasedFirst() {
        assertEquals(List.of(3L, 1L, 4L, 2L), ids(list(CatalogListQuery.firstPage())));
        assertEquals(List.of(3L, 1L, 4L, 2L), ids(list(query(null, "featured", null, 0, 20))));
    }

    @Test
    @DisplayName("sort=price_asc, price_desc y name ordenan; los empates quedan por id")
    void sortsByPriceAndName() {
        assertEquals(List.of(3L, 4L, 1L, 2L), ids(list(query(null, "price_asc", null, 0, 20))));
        assertEquals(List.of(2L, 1L, 3L, 4L), ids(list(query(null, "price_desc", null, 0, 20))));
        // Accents are folded: "Álamo" sorts with the A's, "Árbol" next, not after "Z".
        assertEquals(List.of(4L, 3L, 2L, 1L), ids(list(query(null, "name", null, 0, 20))));
    }

    @Test
    @DisplayName("q ignora mayúsculas y acentos y mira nombre y descripción")
    void searchIgnoresCaseAndAccentsOverNameAndDescription() {
        assertEquals(List.of(1L), ids(list(query("RUNICO", null, null, 0, 20))));
        assertEquals(List.of(4L), ids(list(query("alamo", null, null, 0, 20))));
        // Description: "Escudo pequeño" (id 4) and name "Escudo Rúnico" (id 1).
        assertEquals(List.of(1L, 4L), ids(list(query("  escudo ", null, null, 0, 20))));
        assertEquals(List.of(), ids(list(query("no existe", null, null, 0, 20))));
        assertEquals(0, list(query("no existe", null, null, 0, 20)).page().totalElements());
    }

    @Test
    @DisplayName("Una búsqueda en blanco no filtra")
    void blankSearchDoesNotFilter() {
        assertEquals(4, list(query("   ", null, null, 0, 20)).page().totalElements());
    }

    @Test
    @DisplayName("affordable_up_to deja ofertas de hasta ese precio que se pueden comprar: sin stock agotado")
    void affordableUpToKeepsBuyableOffersAtMostThatPrice() {
        // Offer 3 costs 100 but is sold out; offer 4 costs 100 with unlimited stock.
        assertEquals(List.of(4L), ids(list(query(null, null, 100, 0, 20))));
        assertEquals(List.of(1L, 4L), ids(list(query(null, null, 350, 0, 20))));
        assertEquals(List.of(1L, 4L, 2L), ids(list(query(null, null, 1000, 0, 20))));
        assertEquals(List.of(), ids(list(query(null, null, 0, 0, 20))));
    }

    @Test
    @DisplayName("Los filtros se combinan: tipo, búsqueda, presupuesto y orden")
    void filtersCombine() {
        PageResponseDto<StorefrontOfferDto> page = list(
                new CatalogListQuery(ItemType.SHIELD, "escudo", "price_asc", null, 350, 0, 20));

        assertEquals(List.of(4L, 1L), ids(page));
    }

    @Test
    @DisplayName("Si el corte de la cohorte ya pasó, la tienda viene vacía")
    void reachedCohortCutoffListsNothing() {
        when(cohortCutoffResolver.currentCutoff(COURSE_ID)).thenReturn(FIXED_NOW);

        PageResponseDto<StorefrontOfferDto> page = list(query(null, null, null, 0, 20));

        assertEquals(List.of(), ids(page));
        assertEquals(0, page.page().totalElements());
    }

    @Test
    @DisplayName("Una página más allá de la última viene vacía y conserva los totales")
    void pageBeyondTheLastIsEmptyButKeepsTotals() {
        PageResponseDto<StorefrontOfferDto> page = list(query(null, null, null, 9, 3));

        assertEquals(List.of(), ids(page));
        assertEquals(9, page.page().number());
        assertEquals(4, page.page().totalElements());
        assertEquals(2, page.page().totalPages());
    }

    @Test
    @DisplayName("size se acota a 100")
    void sizeIsCappedAtOneHundred() {
        PageResponseDto<StorefrontOfferDto> page = list(query(null, null, null, 0, 5000));

        assertEquals(100, page.page().size());
        assertEquals(4, page.content().size());
    }

    @Test
    @DisplayName("sort=recent pone primero las más nuevas y sort=sold ordena como destacados, como en gestión")
    void recentAndSoldOrderLikeTheManagementCatalog() {
        assertEquals(List.of(4L, 3L, 2L, 1L), ids(list(query(null, "recent", null, 0, 20))));
        assertEquals(List.of(3L, 1L, 4L, 2L), ids(list(query(null, "sold", null, 0, 20))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PRICE_ASC", "price", "FEATURED", "RECENT", ""})
    @DisplayName("Un orden desconocido responde 400")
    void unknownSortIsRejected(String sort) {
        InvalidRequestException error = assertThrows(InvalidRequestException.class,
                () -> list(query(null, sort, null, 0, 20)));
        assertEquals("sort", error.getField());
    }

    @Test
    @DisplayName("page negativo, size menor a 1 y presupuesto negativo responden 400")
    void invalidPagingAndBudgetAreRejected() {
        assertEquals("page", assertThrows(InvalidRequestException.class,
                () -> list(query(null, null, null, -1, 20))).getField());
        assertEquals("size", assertThrows(InvalidRequestException.class,
                () -> list(query(null, null, null, 0, 0))).getField());
        assertEquals("affordable_up_to", assertThrows(InvalidRequestException.class,
                () -> list(query(null, null, -1, 0, 20))).getField());
    }

    @Test
    @DisplayName("Un alumno no matriculado sigue recibiendo 403 antes de validar los parámetros")
    void enrollmentIsCheckedBeforeTheQuery() {
        doThrow(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID))
                .when(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);

        assertThrows(StudentNotEnrolledException.class, () -> list(query(null, "bogus", null, -1, 0)));
    }

    @Test
    @DisplayName("Forma serializada: content y page con total_elements y total_pages")
    void serializedShape() {
        PageResponseDto<StorefrontOfferDto> page = list(query("runico", "price_asc", 400, 0, 12));

        String json = JsonMapper.builder().build().writeValueAsString(page);

        assertEquals(List.of(1L), ids(page));
        assertTrue(json.startsWith("{\"content\":[{"), json);
        assertTrue(json.contains("\"id\":" + page.content().get(0).getId() + ","), json);
        assertTrue(
                json.endsWith("\"page\":{\"size\":12,\"number\":0,\"total_elements\":1,\"total_pages\":1}}"), json);
    }

    private CatalogListQuery query(String search, String sort, Integer budget, int page, int size) {
        return new CatalogListQuery(null, search, sort, null, budget, page, size);
    }

    private PageResponseDto<StorefrontOfferDto> list(CatalogListQuery query) {
        return service.getCourseCatalog(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, query, STUDENT_ROLES);
    }

    private List<Long> ids(PageResponseDto<StorefrontOfferDto> page) {
        return page.content().stream().map(offer -> scenarioIds.get(offer.getId())).toList();
    }

    private void save(Long scenarioId, CourseCatalogOfferEntity offer) {
        scenarioIds.put(offerRepository.save(offer).getId(), scenarioId);
    }

    private static CourseCatalogOfferEntity offer(String name, String description, ItemType type, int price,
                                                  Integer total, Integer available, Integer unitsSold) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).courseId(COURSE_ID)
                .templateId("tpl-" + name).itemType(type).customName(name).customDescription(description)
                .coinPrice(price).totalStock(total).availableStock(available).unitsSold(unitsSold)
                .active(true).deleted(false).createdAt(FIXED_NOW).updatedAt(FIXED_NOW).build();
    }
}
