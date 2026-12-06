package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPlacer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shared support of the chest acceptance classes (US-12002 T07 and US-12003 T04,
 * Taiga #12011 and #12015): the full application on a random port, real HTTP with
 * the gateway identity headers, real course offers and only the Cursos client
 * stubbed ({@link CourseCohortClientStub}: any course id that is not a special one
 * is an active cohort, and a user id without {@code student}, {@code gestor} or a
 * reserved value is a professor with write access). Every test works on its own
 * course and removes what it created. The subclasses add no bean override, so they
 * share one cached context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class ChestAcceptanceSupport {

    /** Professor with write access in every active course of the stub. */
    protected static final String PROFESSOR = TestUsers.id("prof-chest-owner");

    protected static final String PROFESSOR_ROLE = "PROFESSOR";

    protected static final String CHEST_NOT_FOUND = "chest-not-found";

    /** JSON reader for the responses. */
    protected static final ObjectMapper JSON = new ObjectMapper();

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    protected ChestRepository chestRepository;

    @Autowired
    protected ChestRewardRepository rewardRepository;

    @Autowired
    protected CourseCatalogOfferRepository offerRepository;

    @Autowired
    protected OrderRepository orderRepository;

    @Autowired
    private ChestOrderPlacer chestOrderPlacer;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @LocalServerPort
    private int port;

    private RestClient client;

    private final List<String> courses = new ArrayList<>();

    private final List<Long> offers = new ArrayList<>();

    @BeforeEach
    void setUpChestAcceptance() {
        CourseCohortClientStub.install(courseCohortClient);
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @AfterEach
    void removeChestFixtures() {
        List<Long> chestIds = chestRepository.findAll().stream()
                .filter(chest -> courses.contains(chest.getCourseId())).map(ChestEntity::getId).toList();
        // In batch, with no version check: a chest purchase saga may still be updating its order
        // in the background when the test ends (US-12004 T04).
        orderRepository.deleteAllInBatch(orderRepository.findAll().stream()
                .filter(order -> chestIds.contains(order.getChestId())).toList());
        rewardRepository.deleteAll(rewardRepository.findAll().stream()
                .filter(prize -> chestIds.contains(prize.getChestId())).toList());
        chestRepository.deleteAllById(chestIds);
        offerRepository.deleteAllById(offers);
        courses.clear();
        offers.clear();
    }

    /**
     * Saves a chest order straight in the repository (the purchase over HTTP
     * arrives with #12019), so the quota of the student can be checked.
     *
     * @param course course of the chest
     * @param chestId the chest bought
     * @param studentId the buyer
     * @param status status of the order
     * @param createdAt creation time, in the zone of the application clock
     */
    protected void saveChestOrder(String course, long chestId, String studentId, OrderStatus status,
                                  LocalDateTime createdAt) {
        orderRepository.saveAndFlush(OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(course)
                .studentId(TestUsers.id(studentId))
                .orderKind(OrderKind.CHEST)
                .chestId(chestId)
                .appliedPrice(new BigDecimal("100.00"))
                .status(status)
                .idempotencyKey(UUID.randomUUID().toString())
                .createdAt(createdAt)
                .updatedAt(createdAt)
                .deleted(false)
                .build());
    }

    /**
     * Places a chest order the way the purchase does, with its real draw, but
     * requests no hold (US-12004 T05): no saga runs in the background, so a
     * test can move the order to the state it needs with {@link #rewind}.
     *
     * @param course course of the chest
     * @param chestId the chest bought
     * @param studentId the buyer
     * @param key the idempotency key
     * @return the order id, at {@code CREATED}
     */
    protected long placeOrder(String course, long chestId, String studentId, String key) {
        OrderEntity order = transactionTemplate.execute(status ->
                chestOrderPlacer.place(TestOrganizations.ORG_A, course, studentId, chestId, key,
                        "fp-" + key));
        return order.getId();
    }

    /**
     * Moves an order straight in the table (US-12004 T05): the entity sets
     * {@code updated_at} on every update, and the jobs pick orders by it.
     *
     * @param orderId the order to move
     * @param status the new status
     * @param holdId the new hold id, or {@code null} to keep the current one
     * @param holdExpiresAtUtc when the hold expires, in UTC, or {@code null}
     * @param updatedAt the new update time, in the zone of the application clock
     */
    protected void rewind(long orderId, OrderStatus status, String holdId, LocalDateTime holdExpiresAtUtc,
                          LocalDateTime updatedAt) {
        int rows = jdbcTemplate.update("UPDATE orders SET status = ?, hold_id = COALESCE(?, hold_id), "
                + "hold_expires_at = ?, updated_at = ? WHERE id = ?",
                status.name(), holdId, holdExpiresAtUtc, updatedAt, orderId);
        assertThat(rows).as("rewind of order %s", orderId).isEqualTo(1);
    }

    /**
     * Registers and returns a fresh course id for this test; any id the stub does
     * not reserve is an active cohort where {@link #PROFESSOR} can write.
     *
     * @param scenario short scenario name
     * @return the course id
     */
    protected String course(String scenario) {
        String course = "COURSE_CHEST_" + scenario.toUpperCase().replace('-', '_') + "_"
                + UUID.randomUUID().toString().substring(0, 8);
        courses.add(course);
        return course;
    }

    /**
     * Registers and returns a fresh course id in UUID form, the one a chest
     * with XP prizes needs to be bought (DEC-033).
     *
     * @return the course id
     */
    protected String uuidCourse() {
        String course = UUID.randomUUID().toString();
        courses.add(course);
        return course;
    }

    /**
     * Saves an active shield offer with 5 units, complete enough to be copied.
     *
     * @param course course of the offer
     * @param price coin price, which is the prize value
     * @return the offer id
     */
    protected Long shield(String course, int price) {
        return saveOffer(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).courseId(course).templateId("TPL_CHEST_" + UUID.randomUUID())
                .itemType(ItemType.SHIELD).customName("Escudo " + price).coinPrice(price).charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).totalStock(5).availableStock(5)
                .active(true).deleted(false).build());
    }

    /**
     * Saves an offer and registers it for the cleanup.
     *
     * @param offer the offer
     * @return its id
     */
    protected Long saveOffer(CourseCatalogOfferEntity offer) {
        if (offer.getOrganizationId() == null) {
            offer.setOrganizationId(TestOrganizations.ORG_A);
        }
        Long id = offerRepository.save(offer).getId();
        offers.add(id);
        return id;
    }

    /**
     * Creates a chest as {@link #PROFESSOR} and checks the 201.
     *
     * @param course course of the chest
     * @param body request body
     * @return the response
     */
    protected ResponseEntity<String> created(String course, String body) {
        ResponseEntity<String> response = send(HttpMethod.POST, chests(course), body, as(PROFESSOR_ROLE, PROFESSOR));
        assertThat(response.getStatusCode().value()).as("create (body %s)", response.getBody()).isEqualTo(201);
        assertThat(response.getHeaders().getLocation()).isNull();
        return response;
    }

    /**
     * Sends a request with the gateway identity headers.
     *
     * @param method HTTP method
     * @param uri path and query
     * @param body JSON body or {@code null}
     * @param headers identity headers
     * @return the response, whatever its status
     */
    protected ResponseEntity<String> send(HttpMethod method, String uri, String body, Consumer<HttpHeaders> headers) {
        RestClient.RequestBodySpec spec = client.method(method).uri(uri).headers(headers);
        if (body != null) {
            spec.contentType(MediaType.APPLICATION_JSON).body(body);
        }
        return spec.retrieve().onStatus(status -> true, (request, response) -> { }).toEntity(String.class);
    }

    /**
     * Identity headers of a user as the gateway sends them.
     *
     * @param roles {@code X-User-Roles}
     * @param userId {@code X-User-Id}
     * @return the headers
     */
    protected static Consumer<HttpHeaders> as(String roles, String userId) {
        return headers -> {
            headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
            headers.set(IdentityHeaders.USER_ID, userId == null || userId.isBlank() ? userId
                    : userId.matches("[0-9a-fA-F-]{36}") ? userId : TestUsers.id(userId));
            headers.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
            headers.set(IdentityHeaders.USER_ROLES, roles);
        };
    }

    protected static String chests(String course) {
        return "/api/market/courses/" + course + "/chests";
    }

    protected static String chest(String course, long chestId) {
        return chests(course) + "/" + chestId;
    }

    protected static String prize(Long offerId) {
        return "{\"reward_kind\": \"ITEM\", \"source_offer_id\": " + offerId + "}";
    }

    protected static String chestBody(String name, int price, String... prizes) {
        return chestBody(name, price, null, prizes);
    }

    protected static String chestBody(String name, int price, Long version, String... prizes) {
        return "{\"name\": \"" + name + "\", \"coin_price\": " + price
                + (version == null ? "" : ", \"version\": " + version)
                + ", \"prizes\": [" + String.join(", ", prizes) + "]}";
    }

    protected static String withIcon(String chestBody, int shape, String variant) {
        return chestBody.replaceFirst("\\{", "{\"icon_shape\": " + shape + ", \"icon_variant\": \"" + variant + "\", ");
    }

    protected static JsonNode body(ResponseEntity<String> response) {
        assertThat(response.getStatusCode().is2xxSuccessful()).as("status %s, body %s",
                response.getStatusCode().value(), response.getBody()).isTrue();
        return read(response);
    }

    protected static JsonNode read(ResponseEntity<String> response) {
        try {
            return JSON.readTree(response.getBody());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Not JSON: " + response.getBody(), ex);
        }
    }

    protected static long id(JsonNode chest) {
        return chest.path("chest_id").asLong();
    }

    protected static void assertProblem(ResponseEntity<String> response, int status, String type) {
        assertThat(response.getStatusCode().value()).as("status (body %s)", response.getBody()).isEqualTo(status);
        assertThat(read(response).path("type").asText()).isEqualTo("https://tpi.utn.frc/errors/" + type);
    }

    /**
     * Chests stored for a course, deleted ones included.
     *
     * @param course course id
     * @return its chests
     */
    protected List<ChestEntity> chestsOf(String course) {
        return chestRepository.findAll().stream().filter(chest -> course.equals(chest.getCourseId())).toList();
    }

    /**
     * Non-deleted prizes stored for a chest, in display order.
     *
     * @param chestId chest id
     * @return its prizes
     */
    protected List<ChestRewardEntity> prizesOf(long chestId) {
        return rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(
                TestOrganizations.ORG_A, chestId);
    }
}
