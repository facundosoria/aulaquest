package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestUsers;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.services.impl.ChestLimitPeriodResolver;
import ar.edu.utn.frc.tup.p4.services.impl.ChestStudentQueryServiceImpl;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end acceptance of the student chest view (US-12003 T04, Taiga #12015):
 * criteria CA1 to CA4 and BDD 1 and 2 over real HTTP on
 * {@code GET /api/market/courses/{courseId}/catalog/chests} and {@code /{chestId}},
 * through the gateway identity filter, {@code @PreAuthorize}, the access gate, the
 * services, the application {@code JsonMapper} and the database. Chests are created
 * and published through the professor's endpoints; only the broken ones are changed
 * through the repositories afterwards. BDD 3 (one purchase leaves one of two) saves
 * chest orders through the repository, because the purchase over HTTP arrives with
 * #12019 (US-12004 T03 / Task #12018).
 * Probabilities are read from the raw JSON text, because a tree loses their scale.
 * {@link ChestStudentAcceptancePostgresTest} runs the same scenarios on PostgreSQL.
 */
@DisplayName("US-12003 T04: vista de cofres del alumno de punta a punta")
class ChestStudentAcceptanceTest extends ChestAcceptanceSupport {

    /** Student of every active course of the stub (the id contains "student"). */
    private static final String STUDENT = "student-chest-viewer";

    private static final String UNENROLLED = CourseCohortClientStub.UNENROLLED_STUDENT_ID;

    private static final String STUDENT_NOT_ENROLLED = "student-not-enrolled";

    private static final String SERVICE_ID = "svc-chest-viewer";

    private static final int[] DEFAULT_WEIGHTS = {60, 25, 12, 3};

    private static final Pattern PROBABILITY = Pattern.compile("\"probability\"\\s*:\\s*([^,}\\s]+)");

    private static final Pattern TWO_DECIMALS = Pattern.compile("\\d+\\.\\d{2}");

    private static final String CHEST_START = "{\"chest_id\":";

    @Autowired
    private ChestLimitPeriodResolver periodResolver;

    // ------------------------------------------------------------------ CA1

    @Test
    @DisplayName("CA1: el listado muestra solo el cofre publicado del curso")
    void listing_should_showOnlyThePublishedChestOfTheCourse() {
        String course = course("ca1-list");
        Hidden hidden = hiddenChests(course);

        JsonNode listing = body(send(HttpMethod.GET, studentChests(course), null, student()));

        assertThat(chestIds(listing)).containsExactly(hidden.published());
    }

    @Test
    @DisplayName("CA1: el detalle de un borrador, un desactivado, un descartado, uno de otro curso o uno inexistente da 404")
    void detailOfAHiddenChest_should_beNotFound() {
        String course = course("ca1-detail");
        Hidden hidden = hiddenChests(course);

        assertThat(body(send(HttpMethod.GET, studentChest(course, hidden.published()), null, student()))
                .path("chest_id").asLong()).isEqualTo(hidden.published());
        for (long chestId : List.of(hidden.draft(), hidden.deactivated(), hidden.discarded(), hidden.foreign(),
                Long.MAX_VALUE)) {
            assertProblem(send(HttpMethod.GET, studentChest(course, chestId), null, student()), 404, CHEST_NOT_FOUND);
        }
    }

    // ------------------------------------------------------------------ CA2 / BDD 1

    @ParameterizedTest(name = "{0}")
    @MethodSource("examples")
    @DisplayName("CA2 / BDD 1: cada premio trae su rareza y su probabilidad con 2 decimales, y el cofre suma 100.00")
    void switchOn_should_showEachPrizeWithItsRarityAndProbability_addingUpTo100(Example example) {
        String course = course("ca2-" + example.name());
        long chestId = publishedChest(course, example.body(this, course));

        ResponseEntity<String> detail = send(HttpMethod.GET, studentChest(course, chestId), null, student());

        JsonNode chest = body(detail);
        assertThat(chest.path("show_probabilities").asBoolean()).isTrue();
        assertThat(probabilities(detail.getBody())).as("raw probabilities").containsExactly(example.expected());
        assertThat(sum(probabilities(detail.getBody()))).isEqualByComparingTo("100.00")
                .hasToString("100.00");
        List<String> rarities = new ArrayList<>();
        chest.path("prizes").forEach(prize -> rarities.add(prize.path("rarity").asText()));
        assertThat(rarities).containsExactlyElementsOf(example.shownRarities());
    }

    static Stream<Example> examples() {
        return Stream.of(
                new Example("A", new int[] {60, 25, 12, 3}, List.of("COMMON", "RARE", "EPIC", "LEGENDARY"),
                        "60.00", "25.00", "12.00", "3.00"),
                new Example("B", new int[] {60, 25, 12, 3}, List.of("COMMON", "RARE", "LEGENDARY"),
                        "68.18", "28.41", "3.41"),
                new Example("C", new int[] {60, 25, 12, 3},
                        List.of("COMMON", "COMMON", "COMMON", "RARE", "RARE", "EPIC", "LEGENDARY"),
                        "20.00", "20.00", "20.00", "12.50", "12.50", "12.00", "3.00"),
                new Example("G", new int[] {60, 25, 12, 3}, rarities("COMMON", 7, "RARE", "EPIC", "LEGENDARY"),
                        "8.58", "8.57", "8.57", "8.57", "8.57", "8.57", "8.57", "25.00", "12.00", "3.00"),
                new Example("E", new int[] {1000, 1000, 1000, 1},
                        List.of("COMMON", "RARE", "EPIC", "LEGENDARY", "LEGENDARY", "LEGENDARY"),
                        "33.33", "33.32", "33.32", "0.01", "0.01", "0.01"),
                new Example("H", new int[] {60, 25, 0, 3}, List.of("COMMON", "RARE", "EPIC", "LEGENDARY"),
                        "68.18", "28.41", "3.41"),
                new Example("F", new int[] {1000, 0, 0, 1}, floorPrizes(), floorExpected()));
    }

    @Test
    @DisplayName("CA2 / BDD 1: el listado muestra las mismas probabilidades que el detalle de cada cofre")
    void listing_should_showTheSameProbabilitiesAsEachDetail() {
        String course = course("ca2-listing");
        long first = publishedChest(course, examples().filter(e -> "B".equals(e.name())).findFirst().orElseThrow()
                .body(this, course));
        long second = publishedChest(course, examples().filter(e -> "G".equals(e.name())).findFirst().orElseThrow()
                .body(this, course));

        Map<Long, String> listed = chestChunks(send(HttpMethod.GET, studentChests(course), null, student()).getBody());

        assertThat(listed.keySet()).containsExactly(first, second);
        for (long chestId : List.of(first, second)) {
            String detail = send(HttpMethod.GET, studentChest(course, chestId), null, student()).getBody();
            assertThat(probabilities(listed.get(chestId))).as("chest %s", chestId)
                    .isNotEmpty().containsExactlyElementsOf(probabilities(detail));
        }
    }

    // ------------------------------------------------------------------ CA2 / BDD 2

    @Test
    @DisplayName("CA2 / BDD 2: con el interruptor apagado se ven los premios y su rareza, sin probabilidades")
    void switchOff_should_showPrizesAndRarities_withoutProbabilities() {
        String course = course("ca2-off");
        long chestId = publishedChest(course, studentChestBody("Cofre oculto", false, DEFAULT_WEIGHTS, null,
                rarePrize(shield(course, 10), "COMMON"), rarePrize(shield(course, 20), "RARE")));

        ResponseEntity<String> listing = send(HttpMethod.GET, studentChests(course), null, student());
        ResponseEntity<String> detail = send(HttpMethod.GET, studentChest(course, chestId), null, student());

        assertThat(listing.getBody()).doesNotContain("\"probability\"");
        assertThat(detail.getBody()).doesNotContain("\"probability\"");
        for (JsonNode chest : List.of(body(listing).path(0), body(detail))) {
            assertThat(chest.path("show_probabilities").asBoolean()).isFalse();
            assertThat(chest.path("prizes")).hasSize(2);
            List<String> rarities = new ArrayList<>();
            for (JsonNode prize : chest.path("prizes")) {
                rarities.add(prize.path("rarity").asText());
                assertThat(prize.path("name").asText()).startsWith("Escudo ");
                assertThat(prize.path("item_type").asText()).isEqualTo("SHIELD");
                assertThat(prize.path("configuration").isObject()).as("configuration of %s", prize).isTrue();
                assertThat(prize.path("configuration").size()).isPositive();
            }
            assertThat(rarities).containsExactly("COMMON", "RARE");
        }
    }

    // ------------------------------------------------------------------ what the professor published

    @Test
    @DisplayName("El alumno ve el nombre, el precio y la descripción del cofre, y lo copiado de cada premio")
    void view_should_showWhatTheProfessorPublished() {
        String course = course("published");
        long chestId = publishedChest(course, studentChestBody("Cofre de plata", "Puede tocar un escudo", 250, true,
                DEFAULT_WEIGHTS, null, rarePrize(describedShield(course), "COMMON")));

        JsonNode listed = body(send(HttpMethod.GET, studentChests(course), null, student())).path(0);
        JsonNode detail = body(send(HttpMethod.GET, studentChest(course, chestId), null, student()));

        for (JsonNode chest : List.of(listed, detail)) {
            assertThat(chest.path("name").asText()).isEqualTo("Cofre de plata");
            assertThat(chest.path("description").asText()).isEqualTo("Puede tocar un escudo");
            assertThat(chest.path("coin_price").asInt()).isEqualTo(250);
            assertCopiedShield(chest.path("prizes").path(0));
        }
    }

    @Test
    @DisplayName("El alumno ve el ícono que eligió el profesor; un cofre sin elegir muestra el clásico")
    void view_should_showTheIconTheProfessorPicked() {
        String course = course("icon");
        String prize = rarePrize(shield(course, 10), "COMMON");
        String classic = studentChestBody("Cofre clásico", true, DEFAULT_WEIGHTS, null, prize);
        long classicId = publishedChest(course, classic);
        long pickedId = publishedChest(course, withIcon(classic, 4, "emerald"));

        JsonNode classicView = body(send(HttpMethod.GET, studentChest(course, classicId), null, student()));
        JsonNode pickedView = body(send(HttpMethod.GET, studentChest(course, pickedId), null, student()));

        assertThat(classicView.path("icon_shape").asInt()).isEqualTo(1);
        assertThat(classicView.path("icon_variant").asText()).isEqualTo("default");
        assertThat(pickedView.path("icon_shape").asInt()).isEqualTo(4);
        assertThat(pickedView.path("icon_variant").asText()).isEqualTo("emerald");
    }

    @Test
    @DisplayName("La copia del premio no cambia aunque la oferta se edite, se desactive y se borre")
    void prizeCopy_should_stayFrozen_whenTheOfferChanges() {
        String course = course("frozen");
        Long offerId = describedShield(course);
        long chestId = publishedChest(course, studentChestBody("Cofre", true, DEFAULT_WEIGHTS, null,
                rarePrize(offerId, "COMMON")));

        changeOffer(offerId, offer -> {
            offer.setCustomName("Escudo editado");
            offer.setCustomDescription("Otra descripción");
            offer.setCharges(5);
            offer.setCoinPrice(90);
        });
        assertCopiedShield(body(send(HttpMethod.GET, studentChest(course, chestId), null, student())).path("prizes").path(0));
        changeOffer(offerId, offer -> offer.setActive(false));
        assertCopiedShield(body(send(HttpMethod.GET, studentChest(course, chestId), null, student())).path("prizes").path(0));
        changeOffer(offerId, offer -> offer.setDeleted(true));
        assertCopiedShield(body(send(HttpMethod.GET, studentChest(course, chestId), null, student())).path("prizes").path(0));
    }

    // ------------------------------------------------------------------ CA3

    @Test
    @DisplayName("CA3: un alumno no inscripto recibe 403 en el listado y en el detalle, aunque el cofre no exista")
    void unenrolledStudent_should_beForbidden_beforeTheChestIsLookedUp() {
        String course = course("ca3-unenrolled");
        long chestId = publishedChest(course, simpleChest(course));
        Consumer<HttpHeaders> unenrolled = as("STUDENT", UNENROLLED);

        assertProblem(send(HttpMethod.GET, studentChests(course), null, unenrolled), 403, STUDENT_NOT_ENROLLED);
        assertProblem(send(HttpMethod.GET, studentChest(course, chestId), null, unenrolled), 403,
                STUDENT_NOT_ENROLLED);
        assertProblem(send(HttpMethod.GET, studentChest(course, Long.MAX_VALUE), null, unenrolled), 403,
                STUDENT_NOT_ENROLLED);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("callers")
    @DisplayName("CA3: cada rol recibe lo mismo en el listado y en el detalle")
    void caller_should_getTheSameAnswerOnListingAndDetail(String name, Consumer<HttpHeaders> caller, int status,
                                                          String type) {
        String course = course("ca3-role");
        long chestId = publishedChest(course, simpleChest(course));

        for (String path : List.of(studentChests(course), studentChest(course, chestId))) {
            ResponseEntity<String> response = send(HttpMethod.GET, path, null, caller);
            if (type == null) {
                assertThat(response.getStatusCode().value()).as("%s (body %s)", path, response.getBody())
                        .isEqualTo(status);
            } else {
                assertProblem(response, status, type);
            }
        }
    }

    static Stream<Arguments> callers() {
        return Stream.of(
                Arguments.of("PROFESSOR → 403 access-denied", as(PROFESSOR_ROLE, "prof-chest-viewer"), 403,
                        "access-denied"),
                Arguments.of("GESTOR sin matrícula de alumno → 403", as("GESTOR", "gestor-chest-viewer"), 403,
                        STUDENT_NOT_ENROLLED),
                Arguments.of("GESTOR con matrícula de alumno → 200 (DEC-021)",
                        as("GESTOR", "gestor-student-chest-viewer"), 200, null),
                Arguments.of("ADMIN no inscripto → 200", as("ADMIN", UNENROLLED), 200, null),
                Arguments.of("servicio MS con el usuario → 200", service(STUDENT), 200, null),
                Arguments.of("servicio MS con X-User-Id vacío → 403", service(""), 403, STUDENT_NOT_ENROLLED),
                Arguments.of("servicio MS con X-User-Id en blanco → 403", service("  "), 403, STUDENT_NOT_ENROLLED));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {CourseCohortClientStub.DISABLED_COURSE_ID, CourseCohortClientStub.DRAFT_COURSE_ID,
        CourseCohortClientStub.ARCHIVED_COURSE_ID})
    @DisplayName("CA3: con el mercado deshabilitado los cofres dan el mismo error que la tienda")
    void marketDisabled_should_answerLikeTheStore(String course) {
        ResponseEntity<String> store = send(HttpMethod.GET, "/api/market/courses/" + course + "/catalog", null,
                student());

        assertThat(store.getStatusCode().value()).as("store (body %s)", store.getBody()).isEqualTo(403);
        for (String path : List.of(studentChests(course), studentChest(course, 1))) {
            ResponseEntity<String> response = send(HttpMethod.GET, path, null, student());
            assertThat(response.getStatusCode().value()).as("%s (body %s)", path, response.getBody()).isEqualTo(403);
            assertThat(read(response).path("type").asText()).isEqualTo(read(store).path("type").asText());
        }
    }

    @Test
    @DisplayName("CA3: con Cursos caído los cofres responden 503")
    void coursesDown_should_beServiceUnavailable() {
        String course = course("ca3-down");
        Map<String, Consumer<HttpHeaders>> cases = new LinkedHashMap<>();
        cases.put(CourseCohortClientStub.TIMEOUT_COURSE_ID, student());
        cases.put(course, as("STUDENT", CourseCohortClientStub.TIMEOUT_STUDENT_ID));

        cases.forEach((courseId, caller) -> {
            for (String path : List.of(studentChests(courseId), studentChest(courseId, 1))) {
                assertProblem(send(HttpMethod.GET, path, null, caller), 503, "course-service-unavailable");
            }
        });
    }

    // ------------------------------------------------------------------ CA4

    @Test
    @DisplayName("CA4: el JSON del alumno usa solo claves snake_case")
    void studentJson_should_useSnakeCaseKeysOnly() {
        String course = course("ca4");
        long chestId = publishedChest(course, studentChestBody("Cofre con límite", true, DEFAULT_WEIGHTS,
                "{\"max_per_student\": 2, \"period\": \"WEEK\"}", rarePrize(shield(course, 10), "COMMON")));

        String detail = send(HttpMethod.GET, studentChest(course, chestId), null, student()).getBody();

        for (String key : List.of("chest_id", "course_id", "coin_price", "show_probabilities", "purchase_limit",
                "max_per_student", "remaining_in_period", "prize_id", "reward_kind", "item_type")) {
            assertThat(detail).as("key %s", key).contains("\"" + key + "\":");
        }
        for (String key : List.of("chestId", "courseId", "coinPrice", "showProbabilities", "purchaseLimit",
                "maxPerStudent", "remainingInPeriod", "prizeId", "rewardKind", "itemType")) {
            assertThat(detail).as("key %s", key).doesNotContain("\"" + key + "\"");
        }
    }

    @Test
    @DisplayName("CA4: las dos rutas del alumno están documentadas en OpenAPI")
    void openApi_should_documentBothStudentRoutes() {
        JsonNode paths = body(send(HttpMethod.GET, "/api/market/v3/api-docs", null, student())).path("paths");

        assertThat(paths.path("/api/market/courses/{courseId}/catalog/chests").has("get")).isTrue();
        assertThat(paths.path("/api/market/courses/{courseId}/catalog/chests/{chestId}").has("get")).isTrue();
    }

    // ------------------------------------------------------------------ quota of today

    @Test
    @DisplayName("Cupo: con límite de 2 por semana y sin compras le quedan 2")
    void limitWithoutPurchases_should_leaveTheWholeQuota() {
        String course = course("quota");
        long chestId = publishedChest(course, studentChestBody("Cofre con límite", true, DEFAULT_WEIGHTS,
                "{\"max_per_student\": 2, \"period\": \"WEEK\"}", rarePrize(shield(course, 10), "COMMON")));

        String detail = send(HttpMethod.GET, studentChest(course, chestId), null, student()).getBody();

        assertThat(detail).contains(
                "\"purchase_limit\":{\"max_per_student\":2,\"period\":\"WEEK\",\"remaining_in_period\":2}");
    }

    @Test
    @DisplayName("BDD 3: con límite de 2 por semana y una compra esta semana le queda 1, en el detalle y en la lista")
    void onePurchaseThisWeek_should_leaveOne() {
        String course = course("bdd3");
        long chestId = publishedChest(course, studentChestBody("Cofre semanal", true, DEFAULT_WEIGHTS,
                "{\"max_per_student\": 2, \"period\": \"WEEK\"}", rarePrize(shield(course, 10), "COMMON")));
        saveChestOrder(course, chestId, STUDENT, OrderStatus.CONFIRMED,
                periodResolver.periodStart(ChestLimitPeriod.WEEK));

        assertThat(body(send(HttpMethod.GET, studentChest(course, chestId), null, student()))
                .path("purchase_limit").path("remaining_in_period").asInt()).isEqualTo(1);
        assertThat(body(send(HttpMethod.GET, studentChests(course), null, student())).path(0)
                .path("purchase_limit").path("remaining_in_period").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("BDD 3: una compra cancelada, una de otro alumno y una de antes del lunes no gastan el cupo")
    void purchasesThatDoNotCount_should_leaveTheWholeQuota() {
        String course = course("bdd3-not-counted");
        long chestId = publishedChest(course, studentChestBody("Cofre semanal", true, DEFAULT_WEIGHTS,
                "{\"max_per_student\": 2, \"period\": \"WEEK\"}", rarePrize(shield(course, 10), "COMMON")));
        LocalDateTime monday = periodResolver.periodStart(ChestLimitPeriod.WEEK);
        saveChestOrder(course, chestId, STUDENT, OrderStatus.CANCELLED, monday.plusMinutes(1));
        saveChestOrder(course, chestId, "student-other-buyer", OrderStatus.CONFIRMED, monday.plusMinutes(1));
        saveChestOrder(course, chestId, STUDENT, OrderStatus.CONFIRMED, monday.minusSeconds(1));

        assertThat(body(send(HttpMethod.GET, studentChest(course, chestId), null, student()))
                .path("purchase_limit").path("remaining_in_period").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("Cupo: un cofre sin límite manda purchase_limit en null")
    void noLimit_should_sendANullPurchaseLimit() {
        String course = course("no-limit");
        long chestId = publishedChest(course, simpleChest(course));

        String detail = send(HttpMethod.GET, studentChest(course, chestId), null, student()).getBody();

        assertThat(detail).contains("\"purchase_limit\":null");
    }

    // ------------------------------------------------------------------ broken chests

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"premios borrados", "pesos en 0"})
    @DisplayName("Un cofre publicado que no se puede sortear se saltea con WARN y su detalle da 404")
    void brokenPublishedChest_should_beSkippedWithAWarning(String breakage) {
        String course = course("broken");
        long sound = publishedChest(course, simpleChest(course));
        long broken = publishedChest(course, simpleChest(course));
        if ("premios borrados".equals(breakage)) {
            List<ChestRewardEntity> prizes = prizesOf(broken);
            prizes.forEach(prize -> prize.setDeleted(true));
            rewardRepository.saveAll(prizes);
        } else {
            ChestEntity chest = chestRepository.findById(broken).orElseThrow();
            chest.setWeightCommon(0);
            chestRepository.save(chest);
        }

        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        Logger logger = (Logger) LoggerFactory.getLogger(ChestStudentQueryServiceImpl.class);
        logs.start();
        logger.addAppender(logs);
        try {
            JsonNode listing = body(send(HttpMethod.GET, studentChests(course), null, student()));

            assertThat(chestIds(listing)).containsExactly(sound);
            assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .anySatisfy(message -> assertThat(message).contains("chest " + broken + " "));
        } finally {
            logger.detachAppender(logs);
        }
        assertProblem(send(HttpMethod.GET, studentChest(course, broken), null, student()), 404, CHEST_NOT_FOUND);
    }

    // ------------------------------------------------------------------ routes

    @ParameterizedTest(name = "chestId {0}")
    @ValueSource(strings = {"99999999999999999999", "abc", "1.5"})
    @DisplayName("Rutas: un chestId que no es un número entero de 64 bits da 400 sobre chestId")
    void malformedChestId_should_beABadRequest(String chestId) {
        String course = course("bad-id");

        ResponseEntity<String> response = send(HttpMethod.GET, studentChests(course) + "/" + chestId, null,
                student());

        assertProblem(response, 400, "invalid-path-parameter");
        assertThat(response.getBody()).contains("chestId");
    }

    @ParameterizedTest(name = "chestId {0}")
    @ValueSource(longs = {-1, 0, Long.MAX_VALUE})
    @DisplayName("Rutas: un chestId bien formado que no existe da 404")
    void unknownChestId_should_beNotFound(long chestId) {
        String course = course("unknown-id");

        assertProblem(send(HttpMethod.GET, studentChest(course, chestId), null, student()), 404, CHEST_NOT_FOUND);
    }

    @ParameterizedTest(name = "Accept {0}")
    @ValueSource(strings = {"application/xml", "text/html"})
    @DisplayName("Rutas: un Accept que no es JSON da 406 y nunca cae en el detalle de la tienda")
    void nonJsonAccept_should_beNotAcceptable(String accept) {
        String course = course("accept");

        ResponseEntity<String> response = send(HttpMethod.GET, studentChests(course), null,
                student().andThen(headers -> headers.set(HttpHeaders.ACCEPT, accept)));

        assertThat(response.getStatusCode().value()).as("body %s", response.getBody()).isEqualTo(406);
        assertThat(String.valueOf(response.getBody())).doesNotContain("itemId");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/", "/1/prizes"})
    @DisplayName("Rutas: una barra final o una subruta dan 404")
    void unknownPath_should_beNotFound(String suffix) {
        String course = course("path");

        assertProblem(send(HttpMethod.GET, studentChests(course) + suffix, null, student()), 404, "route-not-found");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"POST", "DELETE"})
    @DisplayName("Rutas: otro método sobre el listado da 405")
    void otherMethod_should_beNotAllowed(String method) {
        String course = course("method");

        assertProblem(send(HttpMethod.valueOf(method), studentChests(course), null, student()), 405,
                "method-not-allowed");
    }

    // ------------------------------------------------------------------ support

    /**
     * A chest of the examples: weights, the rarities of its prizes in order (one
     * shield offer per prize), and the probabilities expected for the prizes shown.
     *
     * @param name case name of the design
     * @param weights COMMON, RARE, EPIC and LEGENDARY weights
     * @param rarities rarity of each prize, in order
     * @param expected raw probabilities of the prizes shown, in order
     */
    record Example(String name, int[] weights, List<String> rarities, String... expected) {

        /**
         * The rarities shown to the student: prizes of a weight-0 rarity are hidden.
         *
         * @return the shown rarities, in order
         */
        List<String> shownRarities() {
            List<String> all = List.of("COMMON", "RARE", "EPIC", "LEGENDARY");
            return rarities.stream().filter(rarity -> weights[all.indexOf(rarity)] > 0).toList();
        }

        String body(ChestStudentAcceptanceTest test, String course) {
            String[] prizes = new String[rarities.size()];
            for (int index = 0; index < prizes.length; index++) {
                prizes[index] = rarePrize(test.shield(course, 10 + index), rarities.get(index));
            }
            return studentChestBody("Cofre " + name, true, weights, null, prizes);
        }

        @Override
        public String toString() {
            return name + " " + Arrays.toString(weights) + " " + rarities.size() + " premios";
        }
    }

    /**
     * The chests a student must not see, next to a published one.
     *
     * @param published published chest of the course
     * @param draft draft chest
     * @param deactivated published and then deactivated chest
     * @param discarded discarded draft
     * @param foreign published chest of another course
     */
    private record Hidden(long published, long draft, long deactivated, long discarded, long foreign) { }

    private Hidden hiddenChests(String course) {
        long published = publishedChest(course, simpleChest(course));
        long draft = id(body(created(course, simpleChest(course))));
        long deactivated = publishedChest(course, simpleChest(course));
        assertThat(send(HttpMethod.POST, chest(course, deactivated) + "/deactivate", null,
                as(PROFESSOR_ROLE, PROFESSOR)).getStatusCode().value()).isEqualTo(200);
        long discarded = id(body(created(course, simpleChest(course))));
        assertThat(send(HttpMethod.DELETE, chest(course, discarded), null, as(PROFESSOR_ROLE, PROFESSOR))
                .getStatusCode().value()).isEqualTo(204);
        String other = course("ca1-other");
        long foreign = publishedChest(other, simpleChest(other));
        return new Hidden(published, draft, deactivated, discarded, foreign);
    }

    /**
     * Creates a chest as the professor, publishes it and checks both answers.
     *
     * @param course course of the chest
     * @param body creation body
     * @return the chest id
     */
    private long publishedChest(String course, String body) {
        long chestId = id(body(created(course, body)));
        ResponseEntity<String> published = send(HttpMethod.POST, chest(course, chestId) + "/publish", null,
                as(PROFESSOR_ROLE, PROFESSOR));
        assertThat(published.getStatusCode().value()).as("publish (body %s)", published.getBody()).isEqualTo(200);
        return chestId;
    }

    private String simpleChest(String course) {
        return studentChestBody("Cofre", true, DEFAULT_WEIGHTS, null, rarePrize(shield(course, 10), "COMMON"));
    }

    /**
     * Saves an active shield offer with a name, a description and 3 charges, to
     * check what the chest copies from it.
     *
     * @param course course of the offer
     * @return the offer id
     */
    private Long describedShield(String course) {
        return saveOffer(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(course).templateId("TPL_CHEST_" + UUID.randomUUID())
                .itemType(ItemType.SHIELD).customName("Escudo de plata").customDescription("Bloquea un intento fallido")
                .coinPrice(40).charges(3).applicableChallenges(ChallengeApplicability.ALL).totalStock(5)
                .availableStock(5).active(true).deleted(false).build());
    }

    private void changeOffer(Long offerId, Consumer<CourseCatalogOfferEntity> change) {
        CourseCatalogOfferEntity offer = offerRepository.findById(offerId).orElseThrow();
        change.accept(offer);
        offerRepository.save(offer);
    }

    private static void assertCopiedShield(JsonNode prize) {
        assertThat(prize.path("name").asText()).isEqualTo("Escudo de plata");
        assertThat(prize.path("description").asText()).isEqualTo("Bloquea un intento fallido");
        assertThat(prize.path("item_type").asText()).isEqualTo("SHIELD");
        assertThat(prize.path("configuration").path("charges").asInt()).isEqualTo(3);
        assertThat(prize.path("configuration").path("applicable_challenges").asText()).isEqualTo("ALL");
    }

    private static String studentChestBody(String name, boolean show, int[] weights, String limit, String... prizes) {
        return studentChestBody(name, null, 100, show, weights, limit, prizes);
    }

    private static String studentChestBody(String name, String description, int price, boolean show, int[] weights,
                                           String limit, String... prizes) {
        return "{\"name\": \"" + name + "\""
                + (description == null ? "" : ", \"description\": \"" + description + "\"")
                + ", \"coin_price\": " + price + ", \"show_probabilities\": " + show
                + ", \"rarity_weights\": {\"common\": " + weights[0] + ", \"rare\": " + weights[1]
                + ", \"epic\": " + weights[2] + ", \"legendary\": " + weights[3] + "}"
                + (limit == null ? "" : ", \"purchase_limit\": " + limit)
                + ", \"prizes\": [" + String.join(", ", prizes) + "]}";
    }

    private static String rarePrize(Long offerId, String rarity) {
        return "{\"reward_kind\": \"ITEM\", \"source_offer_id\": " + offerId + ", \"rarity\": \"" + rarity + "\"}";
    }

    private static List<String> rarities(String repeated, int times, String... rest) {
        List<String> rarities = new ArrayList<>();
        for (int i = 0; i < times; i++) {
            rarities.add(repeated);
        }
        rarities.addAll(List.of(rest));
        return rarities;
    }

    private static List<String> floorPrizes() {
        return rarities("COMMON", 1, rarities("LEGENDARY", 25).toArray(String[]::new));
    }

    private static String[] floorExpected() {
        List<String> expected = new ArrayList<>(List.of("99.75"));
        expected.addAll(rarities("0.01", 25));
        return expected.toArray(String[]::new);
    }

    private static String studentChests(String course) {
        return "/api/market/courses/" + course + "/catalog/chests";
    }

    private static String studentChest(String course, long chestId) {
        return studentChests(course) + "/" + chestId;
    }

    private static Consumer<HttpHeaders> student() {
        return as("STUDENT", STUDENT);
    }

    /**
     * Headers of the MS service calling on behalf of a user.
     *
     * @param userId {@code X-User-Id}, possibly blank
     * @return the headers
     */
    private static Consumer<HttpHeaders> service(String userId) {
        return headers -> {
            headers.set(IdentityHeaders.PRINCIPAL_TYPE, "service");
            headers.set(IdentityHeaders.SERVICE_ID, SERVICE_ID);
            headers.set(IdentityHeaders.SERVICE_SCOPES, "MS," + MarketServiceScopes.CATALOG_READ);
            headers.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
            headers.set(IdentityHeaders.USER_ID, userId.isBlank() || userId.matches("[0-9a-fA-F-]{36}") ? userId
                    : TestUsers.id(userId));
        };
    }

    private static List<Long> chestIds(JsonNode listing) {
        List<Long> ids = new ArrayList<>();
        listing.forEach(chest -> ids.add(id(chest)));
        return ids;
    }

    /**
     * Raw probability tokens, in order of appearance; each must have exactly two
     * decimals.
     *
     * @param raw raw JSON text
     * @return the tokens as written
     */
    private static List<String> probabilities(String raw) {
        List<String> tokens = new ArrayList<>();
        Matcher matcher = PROBABILITY.matcher(raw);
        while (matcher.find()) {
            tokens.add(matcher.group(1));
        }
        assertThat(tokens).allSatisfy(token -> assertThat(token).matches(TWO_DECIMALS));
        return tokens;
    }

    private static BigDecimal sum(List<String> tokens) {
        return tokens.stream().map(BigDecimal::new).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Cuts a raw listing into the raw text of each chest, by chest id. No nested
     * object of a chest has a {@code chest_id} key.
     *
     * @param raw raw JSON array of chests
     * @return raw text of each chest, in listing order
     */
    private static Map<Long, String> chestChunks(String raw) {
        Map<Long, String> chunks = new LinkedHashMap<>();
        int start = raw.indexOf(CHEST_START);
        while (start >= 0) {
            int next = raw.indexOf(CHEST_START, start + 1);
            String chunk = next < 0 ? raw.substring(start) : raw.substring(start, next);
            String id = chunk.substring(CHEST_START.length()).split("[,}]", 2)[0];
            chunks.put(Long.parseLong(id), chunk);
            start = next;
        }
        return chunks;
    }
}
