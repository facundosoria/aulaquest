package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.OrderConfirmationService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import ar.edu.utn.frc.tup.p4.services.CourseCatalogManageService;
import ar.edu.utn.frc.tup.p4.services.OrderHoldService;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** End-to-end contracts for US-5207 store rules without external infrastructure. */
@SpringBootTest
class StoreRulesAcceptanceTest {

    private static final String COURSE = "STORE_RULES_COURSE";
    private static final String URL = "/api/market/courses/" + COURSE + "/catalog/manage";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 5, 12, 0);

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private CourseCatalogOfferRepository offers;
    @Autowired
    private OrderRepository orders;
    @Autowired
    private OrderConfirmationService confirmation;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TransactionTemplate transactionTemplate;
    @Autowired
    private CourseCatalogManageService management;
    @Autowired
    private OrderHoldService holds;
    @MockitoBean
    private Clock clock;
    @MockitoBean
    private CourseCohortClient courseCohortClient;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        when(clock.instant()).thenReturn(Instant.parse("2026-10-05T12:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @ParameterizedTest
    @CsvSource({"admin,true", "admin,false", "professor,true", "professor,false"})
    void legacyDeletedOffersCannotBeModifiedThroughStatus(String role, boolean active) {
        CourseCatalogOfferEntity offer = offer(10, 10, 0);
        offer.setDeleted(true);
        offers.saveAndFlush(offer);
        UserRole userRole = "admin".equals(role) ? UserRole.ADMIN : UserRole.PROFESSOR;
        assertThatThrownBy(() -> management.updateOffer(TestOrganizations.ORG_A, COURSE, offer.getId(),
                ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto.builder().active(active).build(),
                TestUsers.id("201"), Set.of(userRole))).isInstanceOf(OfferUpdateNotAllowedException.class);
        CourseCatalogOfferEntity stored = offers.findById(offer.getId()).orElseThrow();
        assertThat(stored.getDeleted()).isTrue();
        assertThat(stored.getActive()).isTrue();
    }

    @Test
    void legacyDeletedOfferRejectsStockAndDurationEditsWithConflict() throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 10, 0);
        offer.setDeleted(true);
        offers.saveAndFlush(offer);
        edit(offer.getId(), "{\"total_stock\":11,\"publication_duration_minutes\":60}")
                .andExpect(status().isConflict());
        assertThat(offers.findById(offer.getId()).orElseThrow().getTotalStock()).isEqualTo(10);
        assertThat(offers.findById(offer.getId()).orElseThrow().getPublicationExpiresAt()).isNull();
    }

    @Test
    void stockReleaseCannotExceedConfiguredCapacity() {
        CourseCatalogOfferEntity offer = offer(2, 1, 0);
        transactionTemplate.executeWithoutResult(tx -> {
            assertThat(offers.incrementAvailableStock(offer.getId())).isEqualTo(1);
            assertThat(offers.incrementAvailableStock(offer.getId())).isZero();
        });
        assertThat(offers.findById(offer.getId()).orElseThrow().getAvailableStock()).isEqualTo(2);
    }

    @Test
    void duplicateExpiryReleasesOnlyItsReservation() {
        CourseCatalogOfferEntity offer = offer(3, 1, 0);
        Long first = order(offer.getId(), OrderStatus.HOLD_REQUESTED);
        order(offer.getId(), OrderStatus.HOLD_REQUESTED);
        holds.expireHold(first);
        holds.expireHold(first);
        assertThat(offers.findById(offer.getId()).orElseThrow().getAvailableStock()).isEqualTo(2);
        assertThat(orders.findById(first).orElseThrow().getStatus()).isEqualTo(OrderStatus.EXPIRED);
    }

    @Test
    void inconsistentNegativeReservationsAreRejectedWithoutRepair() throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 10, 1);
        edit(offer.getId(), "{\"total_stock\":12}").andExpect(status().isConflict());
        CourseCatalogOfferEntity stored = offers.findById(offer.getId()).orElseThrow();
        assertThat(stored.getTotalStock()).isEqualTo(10);
        assertThat(stored.getAvailableStock()).isEqualTo(10);
        assertThat(stored.getUnitsSold()).isEqualTo(1);
    }

    @Test
    void finiteStockWithMissingAvailableCounterIsRejectedWithoutRepair() throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 9, 1);
        offer.setAvailableStock(null);
        offers.saveAndFlush(offer);
        edit(offer.getId(), "{\"total_stock\":12}").andExpect(status().isConflict());
        CourseCatalogOfferEntity stored = offers.findById(offer.getId()).orElseThrow();
        assertThat(stored.getTotalStock()).isEqualTo(10);
        assertThat(stored.getAvailableStock()).isNull();
        assertThat(stored.getUnitsSold()).isEqualTo(1);
    }

    @Test
    void quarantinedUnlimitedOfferCanBecomeFiniteWithoutReplacingItsIdentity() throws Exception {
        CourseCatalogOfferEntity old = offer(10, 9, 0);
        old.setTotalStock(null);
        old.setAvailableStock(null);
        offers.saveAndFlush(old);
        Long id = order(old.getId(), OrderStatus.ITEM_PROVISIONED);
        OrderEntity unresolved = orders.findById(id).orElseThrow();
        unresolved.cancel(OrderCancellationReason.HOLD_NOT_SETTLED);
        orders.saveAndFlush(unresolved);
        edit(old.getId(), "{\"active\":false}").andExpect(status().isOk());
        edit(old.getId(), "{\"total_stock\":12}").andExpect(status().isOk())
                .andExpect(jsonPath("$.available_stock").value(11));
        CourseCatalogOfferEntity replacement = offer(5, 5, 0);
        edit(replacement.getId(), "{\"total_stock\":6}").andExpect(status().isOk());
        assertThat(orders.findById(id).orElseThrow().getCancellationReason())
                .isEqualTo(OrderCancellationReason.HOLD_NOT_SETTLED);
    }

    @Test
    void explicitNullPublicationExpiryIsRejectedAndLeavesExistingDateUnchanged() throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 10, 0);
        LocalDateTime existing = NOW.plusDays(1);
        offer.setPublicationExpiresAt(existing);
        offers.saveAndFlush(offer);
        edit(offer.getId(), "{\"publication_expires_at\":null}").andExpect(status().isBadRequest());
        assertThat(offers.findById(offer.getId()).orElseThrow().getPublicationExpiresAt()).isEqualTo(existing);
    }

    @Test
    void confirmedSaleIncrementsExactlyOnceWithoutReleasingReservedStock() {
        CourseCatalogOfferEntity offer = offer(10, 9, 0);
        Long orderId = order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        confirmation.applyConfirmResult(orderId, new BankHoldConfirmResultDto.Confirmed(BigDecimal.TEN));
        confirmation.applyConfirmResult(orderId, new BankHoldConfirmResultDto.Confirmed(BigDecimal.TEN));
        CourseCatalogOfferEntity reloaded = offers.findById(offer.getId()).orElseThrow();
        assertThat(reloaded.getUnitsSold()).isEqualTo(1);
        assertThat(reloaded.getAvailableStock()).isEqualTo(9);
        assertThat(orders.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void failedConfirmationTransactionRollsBackOrderAndSaleCounter() {
        CourseCatalogOfferEntity offer = offer(10, 9, 0);
        Long orderId = order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(tx -> {
            confirmation.applyConfirmResult(orderId, new BankHoldConfirmResultDto.Confirmed(BigDecimal.TEN));
            throw new IllegalStateException("Simulated event persistence failure");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(offers.findById(offer.getId()).orElseThrow().getUnitsSold()).isZero();
        assertThat(orders.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
    }

    @Test
    void unlimitedStockCannotBecomeFiniteWithInFlightOrders() throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 9, 0);
        offer.setTotalStock(null);
        offer.setAvailableStock(null);
        offers.saveAndFlush(offer);
        Long orderId = order(offer.getId(), OrderStatus.HOLD_REQUESTED);
        jdbc.update("UPDATE orders SET stock_reservation_id=NULL WHERE id=?", orderId);
        edit(offer.getId(), "{\"total_stock\":12}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[*].field", hasItem("totalStock")));
        assertThat(offers.findById(offer.getId()).orElseThrow().getTotalStock()).isNull();
    }

    @Test
    void unlimitedToFiniteRetainsQuarantinedUnitsAcrossRoundTripsAndMaintenance() throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 8, 1);
        order(offer.getId(), OrderStatus.CONFIRMED);
        Long finiteOrder = order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        OrderEntity finite = orders.findById(finiteOrder).orElseThrow();
        finite.cancel(OrderCancellationReason.HOLD_NOT_SETTLED);
        orders.saveAndFlush(finite);
        edit(offer.getId(), "{\"unlimited_stock\":true}").andExpect(status().isOk());
        Long unlimitedOrder = order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        OrderEntity unlimited = orders.findById(unlimitedOrder).orElseThrow();
        unlimited.setStockReservationId(null);
        unlimited.cancel(OrderCancellationReason.HOLD_NOT_SETTLED);
        unlimited.setDeleted(true);
        orders.saveAndFlush(unlimited);
        edit(offer.getId(), "{\"total_stock\":2}").andExpect(status().isBadRequest());
        edit(offer.getId(), "{\"total_stock\":10}").andExpect(status().isOk())
                .andExpect(jsonPath("$.available_stock").value(7))
                .andExpect(jsonPath("$.units_sold").value(1));
        edit(offer.getId(), "{\"unlimited_stock\":true}").andExpect(status().isOk());
        edit(offer.getId(), "{\"total_stock\":10}").andExpect(status().isOk())
                .andExpect(jsonPath("$.available_stock").value(7));
        var preflight = new org.springframework.core.io.ClassPathResource("db/manual/US5207__preflight_store_rules.sql");
        String query = preflight.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(jdbc.queryForList(query.replace("ORDER BY offer_id;",
                "AND offer_id = " + offer.getId() + " ORDER BY offer_id;"))).isEmpty();
        var script = new org.springframework.core.io.ClassPathResource("db/manual/US5207__reconcile_store_rules.sql");
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(script).execute(jdbc.getDataSource());
        CourseCatalogOfferEntity result = offers.findById(offer.getId()).orElseThrow();
        assertThat(result.getAvailableStock()).isEqualTo(7);
        assertThat(result.getUnitsSold()).isEqualTo(1);
        assertThat(orders.findById(unlimitedOrder).orElseThrow().getStockReservationId()).isNull();
        assertThat(orders.findById(unlimitedOrder).orElseThrow().getCancellationReason())
                .isEqualTo(OrderCancellationReason.HOLD_NOT_SETTLED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.10", "99.99"})
    void multiplierStorageBoundariesAreAccepted(String multiplier) throws Exception {
        publish("{\"template_id\":\"tpl-boost-xp\",\"item_type\":\"BOOST_XP\","
                + "\"custom_name\":\"Boost\",\"coin_price\":10,\"configuration\":{"
                + "\"multiplier\":" + multiplier + ",\"boost_mode\":\"PER_EXAM\",\"attempts\":2,"
                + "\"consumption_rule\":\"ALWAYS_CONSUME\"}}")
                .andExpect(status().isCreated());
    }

    @Test
    void ttlBoostIsRejectedWhileTheFlagIsOff() throws Exception {
        publish("{\"template_id\":\"tpl-boost-xp\",\"item_type\":\"BOOST_XP\","
                + "\"custom_name\":\"Boost\",\"coin_price\":10,\"configuration\":{"
                + "\"multiplier\":1.5,\"boost_mode\":\"TTL\",\"duration_minutes\":10}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("configuration.boost_mode")));
    }

    @Test
    void stockEditKeepsInFlightUnitsReserved() throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 7, 1);
        order(offer.getId(), OrderStatus.HOLD_REQUESTED);
        order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        edit(offer.getId(), "{\"total_stock\":12}").andExpect(status().isOk())
                .andExpect(jsonPath("$.available_stock").value(9));
    }

    @Test
    void stockCannotBeReducedBelowSoldPlusReserved() throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 7, 1);
        order(offer.getId(), OrderStatus.HOLD_REQUESTED);
        order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        edit(offer.getId(), "{\"total_stock\":2}").andExpect(status().isBadRequest());
        assertThat(offers.findById(offer.getId()).orElseThrow().getTotalStock()).isEqualTo(10);
    }

    @Test
    void legacyDeletedOfferRemainsInManagementAsInactive() throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 10, 0);
        offer.setDeleted(true);
        offer.setActive(true);
        offers.saveAndFlush(offer);
        mvc.perform(get(URL).header("X-Principal-Type", "user").header("X-User-Id", TestUsers.id("201")).header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .header("X-User-Roles", "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + offer.getId() + ")].active", hasItem(false)));
        mvc.perform(get("/api/market/courses/" + COURSE + "/catalog")
                        .header("X-Principal-Type", "user").header("X-User-Id", TestUsers.id("student"))
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + offer.getId() + ")]").isEmpty());
    }

    @Test
    void explicitFutureExpirationIsRejectedAsRetiredInput() throws Exception {
        publish(shield("tpl-shield-base", ",\"publication_expires_at\":\"2026-10-06T12:00:00\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("publicationExpiresAt"));
    }

    @Test
    void explicitExpirationAndTtlAreMutuallyExclusive() throws Exception {
        publish(shield("tpl-shield-base",
                ",\"publication_expires_at\":\"2026-10-06T12:00:00\",\"publication_ttl_minutes\":60"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-10-05T11:59:59", "2026-10-05T12:00:00"})
    void publishRejectsNonFutureExpiration(String expiration) throws Exception {
        publish(shield("tpl-shield-base", ",\"publication_expires_at\":\"" + expiration + "\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("publicationExpiresAt")));
    }

    @Test
    void expirationCanNoLongerBeSetByEdit() throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 10, 0);
        edit(offer.getId(), "{\"publication_expires_at\":\"2026-10-06T12:00:00\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("publicationExpiresAt"));
        assertThat(offers.findById(offer.getId()).orElseThrow().getPublicationExpiresAt()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-10-05T11:00:00", "2026-10-05T12:00:00",
            "2026-10-06T11:59:59", "2026-10-06T12:00:00"})
    void patchRejectsNonFutureOrNonIncreasingExpiration(String expiration) throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 10, 0);
        offer.setPublicationExpiresAt(NOW.plusDays(1));
        offers.saveAndFlush(offer);
        edit(offer.getId(), "{\"publication_expires_at\":\"" + expiration + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("publicationExpiresAt")));
        assertThat(offers.findById(offer.getId()).orElseThrow().getPublicationExpiresAt()).isEqualTo(NOW.plusDays(1));
    }

    @Test
    void publishRejectsUnknownTemplate() throws Exception {
        publish(shield("unknown-template", "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("templateId")));
    }

    @Test
    void publishRejectsInactiveTemplate() throws Exception {
        jdbc.update("UPDATE item_base_templates SET active=false WHERE template_id='tpl-shield-base'");
        try {
            publish(shield("tpl-shield-base", "")).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field", hasItem("templateId")));
        } finally {
            jdbc.update("UPDATE item_base_templates SET active=true WHERE template_id='tpl-shield-base'");
        }
    }

    @Test
    void publishRejectsTemplateItemTypeMismatch() throws Exception {
        publish(shield("tpl-life-potion", "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("itemType")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.09", "100", "1.111"})
    void multiplierMustFitDeclaredRangeAndPrecision(String multiplier) throws Exception {
        publish("{\"template_id\":\"tpl-boost-xp\",\"item_type\":\"BOOST_XP\","
                + "\"custom_name\":\"Boost\",\"coin_price\":10,\"configuration\":{"
                + "\"multiplier\":" + multiplier + ",\"boost_mode\":\"TTL\",\"duration_minutes\":10}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("configuration.multiplier")));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 24, 25, 50})
    void publishAcceptsBusinessNameBoundaries(int length) throws Exception {
        String name = "n".repeat(length);
        publish(shield("tpl-shield-base", "").replace("Shield", name))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\u2003"})
    void publishRejectsBlankName(String name) throws Exception {
        assertNameValidation(publish(shield("tpl-shield-base", "").replace("Shield", name)));
    }

    @Test
    void publishRejectsNameBeyondBusinessMaximumWithoutCreatingOffer() throws Exception {
        long before = offers.count();
        assertNameValidation(publish(shield("tpl-shield-base", "").replace("Shield", "n".repeat(51))));
        assertThat(offers.count()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\u2003"})
    void renameRejectsBlankNameWithoutPartialUpdate(String name) throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 10, 0);
        assertNameValidation(edit(offer.getId(), "{\"custom_name\":\"" + name + "\",\"coin_price\":20,\"active\":false}"));
        CourseCatalogOfferEntity stored = offers.findById(offer.getId()).orElseThrow();
        assertThat(stored.getCustomName()).isEqualTo(offer.getCustomName());
        assertThat(stored.getCoinPrice()).isEqualTo(10);
        assertThat(stored.getActive()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {40, 60})
    void renameRejects51CharactersWithoutPartialUpdate(int existingLength) throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 10, 0);
        offer.setCustomName("o".repeat(existingLength));
        offers.saveAndFlush(offer);
        assertNameValidation(edit(offer.getId(),
                "{\"custom_name\":\"" + "n".repeat(51) + "\",\"coin_price\":20,\"active\":false}"));
        CourseCatalogOfferEntity stored = offers.findById(offer.getId()).orElseThrow();
        assertThat(stored.getCustomName()).isEqualTo(offer.getCustomName());
        assertThat(stored.getCoinPrice()).isEqualTo(10);
        assertThat(stored.getActive()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {40, 60})
    void renameAccepts50Characters(int existingLength) throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 10, 0);
        offer.setCustomName("o".repeat(existingLength));
        offers.saveAndFlush(offer);
        String name = "n".repeat(50);
        edit(offer.getId(), "{\"custom_name\":\"" + name + "\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(name));
        assertThat(offers.findById(offer.getId()).orElseThrow().getCustomName()).isEqualTo(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "\"custom_name\":null,"})
    void legacyNameRemainsWhenOtherFieldsChange(String nameField) throws Exception {
        CourseCatalogOfferEntity offer = offer(10, 10, 0);
        String legacyName = "o".repeat(60);
        offer.setCustomName(legacyName);
        offers.saveAndFlush(offer);
        edit(offer.getId(), "{" + nameField
                + "\"coin_price\":20,\"active\":false,\"custom_description\":\"Updated\",\"total_stock\":12}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value(legacyName));
        CourseCatalogOfferEntity stored = offers.findById(offer.getId()).orElseThrow();
        assertThat(stored.getCustomName()).isEqualTo(legacyName);
        assertThat(stored.getCoinPrice()).isEqualTo(20);
        assertThat(stored.getActive()).isFalse();
        assertThat(stored.getCustomDescription()).isEqualTo("Updated");
        assertThat(stored.getTotalStock()).isEqualTo(12);
    }

    @Test
    void nameLengthCountsReceivedSpacesAndDoesNotTrim() throws Exception {
        String name = " " + "n".repeat(48) + " ";
        publish(shield("tpl-shield-base", "").replace("Shield", name))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value(name));
        CourseCatalogOfferEntity offer = offer(10, 10, 0);
        edit(offer.getId(), "{\"custom_name\":\"" + name + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value(name));
        assertNameValidation(publish(shield("tpl-shield-base", "").replace("Shield", name + " ")));
        assertNameValidation(edit(offer.getId(), "{\"custom_name\":\"" + name + " \"}"));
        assertThat(offers.findById(offer.getId()).orElseThrow().getCustomName()).isEqualTo(name);
    }

    private void assertNameValidation(ResultActions result) throws Exception {
        result.andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("customName")));
    }

    private ResultActions publish(String body) throws Exception {
        return mvc.perform(post(URL).header("X-Principal-Type", "user").header("X-User-Id", TestUsers.id("201")).header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                .header("X-User-Roles", "PROFESSOR").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions edit(Long id, String body) throws Exception {
        return mvc.perform(patch(URL + "/" + id).header("X-Principal-Type", "user").header("X-User-Id", TestUsers.id("201")).header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                .header("X-User-Roles", "PROFESSOR").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String shield(String template, String extra) {
        return "{\"template_id\":\"" + template + "\",\"item_type\":\"SHIELD\",\"custom_name\":\"Shield\","
                + "\"coin_price\":10,\"configuration\":{\"charges\":1,\"applicable_challenges\":\"ALL\",\"usable_in_exams\":true}" + extra + "}";
    }

    private CourseCatalogOfferEntity offer(int total, int available, int sold) {
        return offers.saveAndFlush(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).courseId(COURSE).templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD).customName("Rule " + UUID.randomUUID()).coinPrice(10)
                .totalStock(total).availableStock(available).unitsSold(sold).active(true).deleted(false).charges(1).build());
    }

    private Long order(Long offerId, OrderStatus state) {
        return orders.saveAndFlush(OrderEntity.builder().organizationId(TestOrganizations.ORG_A).courseId(COURSE).studentId(TestUsers.id("student"))
                .offerId(offerId).itemType(ItemType.SHIELD).appliedPrice(BigDecimal.TEN).status(state)
                .stockReservationId("reserve-" + UUID.randomUUID()).idempotencyKey(UUID.randomUUID().toString())
                .deleted(false).build()).getId();
    }
}
