package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.course.CohortMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.dev.MockBankBalanceResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesSummaryDto;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the wire convention (skillhub {@code snake-case-wire-java} and {@code contratos-kafka v8}):
 * every multi-word component or field of an HTTP or Kafka DTO declares its snake_case name with {@link JsonProperty}.
 * There is no global naming strategy, so a missing annotation silently leaks camelCase.
 *
 * <p>Both HTTP and Kafka DTO packages are scanned (inbound and outbound Gateway bodies, and Kafka/outbox
 * payloads in {@code dtos.events}, {@code dtos.bank}, {@code dtos.accounting}).</p>
 */
@DisplayName("Wire contract: explicit snake_case names on HTTP and Kafka DTOs")
class SnakeCaseContractTest {

    private static final String BASE = "ar.edu.utn.frc.tup.p4.dtos.";

    private static final String[] WIRE_DTO_PACKAGES = {
            BASE + "common", BASE + "dev", BASE + "manage", BASE + "order",
            BASE + "sales", BASE + "storefront", BASE + "templates", BASE + "auth", BASE + "accounting",
            BASE + "course", BASE + "events", BASE + "bank", BASE + "orders", BASE + "goals",
            BASE + "auction", BASE + "chests", BASE + "llm", BASE + "orderholds"
    };

    /** HTTP DTOs declared as nested types of the client that reads them. */
    private static final String[] NESTED_HTTP_DTOS = {
            "ar.edu.utn.frc.tup.p4.clients.impl.HttpBankHoldQueryClient$AccountingHoldWireDto"
    };

    /** Internal (never serialized on wire) types that live in a DTO package. */
    private static final Set<String> NOT_WIRE_DTOS = Set.of(
            BASE + "order.PurchaseIdempotencyContext",
            BASE + "events.SagaRouting",
            BASE + "events.OutboxRouting",
            BASE + "events.ExternalId",
            BASE + "events.OrderScopedPayload",
            BASE + "bank.BankHoldResultDto",
            BASE + "bank.BankHoldResultDto$Granted",
            BASE + "bank.BankHoldResultDto$Rejected",
            BASE + "bank.BankHoldConfirmResultDto",
            BASE + "bank.BankHoldConfirmResultDto$Confirmed",
            BASE + "bank.BankHoldConfirmResultDto$Failed",
            BASE + "bank.BankHoldIncreaseResultDto",
            BASE + "bank.BankHoldIncreaseResultDto$Increased",
            BASE + "bank.BankHoldIncreaseResultDto$Rejected",
            BASE + "orderholds.OrderHoldResult",
            BASE + "orderholds.OrderHoldResult$Granted",
            BASE + "orderholds.OrderHoldResult$Confirmed",
            BASE + "orderholds.OrderHoldResult$Rejected",
            BASE + "orderholds.OrderHoldResult$Unknown",
            BASE + "orderholds.OrderHoldCreateRequest",
            BASE + "orderholds.OrderHoldConfirmRequest"
    );

    @Test
    @DisplayName("Every multi-word HTTP and Kafka DTO record component or field declares its snake_case name")
    void everyMultiWordWireDtoMemberDeclaresItsSnakeCaseWireName() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(Object.class));

        List<String> violations = new ArrayList<>();
        List<String> names = new ArrayList<>(List.of(NESTED_HTTP_DTOS));
        for (String pkg : WIRE_DTO_PACKAGES) {
            for (BeanDefinition definition : scanner.findCandidateComponents(pkg)) {
                String name = definition.getBeanClassName();
                if (!NOT_WIRE_DTOS.contains(name) && !name.endsWith("Builder") && !name.endsWith("Test")) {
                    names.add(name);
                }
            }
        }
        int scanned = names.size();
        for (String name : names) {
            Class<?> type = Class.forName(name);
            if (type.isRecord()) {
                for (RecordComponent component : type.getRecordComponents()) {
                    if (component.getAccessor().getAnnotation(JsonIgnore.class) != null
                            || component.getAnnotation(JsonIgnore.class) != null) {
                        continue;
                    }
                    check(type, component.getName(),
                            component.getAccessor().getAnnotation(JsonProperty.class), violations);
                }
            } else {
                for (Field field : type.getDeclaredFields()) {
                    if (field.getAnnotation(JsonIgnore.class) != null) {
                        continue;
                    }
                    if (!Modifier.isStatic(field.getModifiers()) && !field.isSynthetic()) {
                        check(type, field.getName(), field.getAnnotation(JsonProperty.class), violations);
                    }
                }
            }
        }

        assertThat(scanned).as("scanned HTTP DTO types").isGreaterThan(20);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("Classes and records serialize and deserialize with snake_case and no naming strategy")
    void dtosRoundTripWithSnakeCaseNamesWithoutAnyNamingStrategy() {
        JsonMapper mapper = JsonMapper.builder().build();

        String sales = mapper.writeValueAsString(CourseSalesSummaryDto.builder()
                .courseId("c-1").totalCoinsSpent(new BigDecimal("12.50")).confirmedOrders(2).failedOrders(1)
                .build());
        assertThat(sales).contains("\"course_id\":\"c-1\"", "\"total_coins_spent\":12.50",
                "\"confirmed_orders\":2", "\"failed_orders\":1")
                .doesNotContain("courseId", "totalCoinsSpent", "confirmedOrders", "failedOrders");

        String balance = mapper.writeValueAsString(
                new MockBankBalanceResponseDto("usr-1", "c-1", BigDecimal.TEN, false));
        assertThat(balance).contains("\"student_id\":\"usr-1\"", "\"course_id\":\"c-1\"")
                .doesNotContain("studentId", "courseId");

        PurchaseOrderRequestDto request = mapper.readValue(
                "{\"offer_id\":7,\"idempotency_key\":\"k-1\"}", PurchaseOrderRequestDto.class);
        assertThat(request.getOfferId()).isEqualTo(7L);
        assertThat(request.getIdempotencyKey()).isEqualTo("k-1");

        String update = mapper.writeValueAsString(
                CatalogOfferUpdateDto.builder().customName("n").unlimitedStock(true).build());
        assertThat(update).contains("\"custom_name\":\"n\"", "\"unlimited_stock\":true")
                .doesNotContain("tockSelection", "tock_selection");

        String error = mapper.writeValueAsString(ErrorApi.builder().requestId("r-1")
                .errors(List.of(new FieldErrorApi("f", "m"))).build());
        assertThat(error).contains("\"request_id\":\"r-1\"").doesNotContain("requestId");

        String page = mapper.writeValueAsString(new PageResponseDto<>(List.of("x"),
                new PageResponseDto.PageMetadataDto(20, 0, 37, 2)));
        assertThat(page).isEqualTo(
                "{\"content\":[\"x\"],\"page\":{\"size\":20,\"number\":0,\"total_elements\":37,\"total_pages\":2}}");
    }

    @Test
    @DisplayName("Publication duration, restart and the retired expiry keys bind by their snake_case names (Task #9331)")
    void publicationExpiryHasExplicitSnakeCaseOnBothRequestDtos() {
        JsonMapper mapper = JsonMapper.builder().build();
        String json = "{\"publication_duration_minutes\":90,\"publication_expires_at\":null}";
        var publish = mapper.readValue(json, ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto.class);
        var update = mapper.readValue(json.replace("}", ",\"restart_publication\":true}"),
                CatalogOfferUpdateDto.class);
        assertThat(publish.getPublicationDurationMinutes()).isEqualTo(90);
        assertThat(update.getPublicationDurationMinutes()).isEqualTo(90);
        assertThat(update.getRestartPublication()).isTrue();
        assertThat(publish.getPublicationExpiresAt()).as("an explicit null retired key is kept as present")
                .isNotNull();
        assertThat(update.getPublicationExpiresAt()).isNotNull();
        assertThat(mapper.writeValueAsString(update)).contains("\"publication_duration_minutes\"",
                        "\"restart_publication\"")
                .doesNotContain("publicationDurationMinutes", "restartPublication", "publicationDurationSent");
        assertThat(mapper.writeValueAsString(publish)).contains("\"publication_duration_minutes\"")
                .doesNotContain("publicationDurationMinutes", "itemValidityDays", "item_validity_days");
    }

    @Test
    @DisplayName("The Cursos membership reply round-trips with snake_case names without a naming strategy")
    void cohortMembershipReplyRoundTripsWithSnakeCaseNames() {
        JsonMapper mapper = JsonMapper.builder().build();
        CohortMembershipResponseDto reply = new CohortMembershipResponseDto("c-1", "ACTIVE", "STUDENT", true, false);

        String json = mapper.writeValueAsString(reply);

        assertThat(json).contains("\"course_cohort_id\":\"c-1\"", "\"cohort_status\":\"ACTIVE\"",
                "\"can_read\":true", "\"can_write\":false")
                .doesNotContain("courseCohortId", "cohortStatus", "canRead", "canWrite");
        assertThat(mapper.readValue(json, CohortMembershipResponseDto.class)).isEqualTo(reply);
    }

    @Test
    @DisplayName("Kafka envelope and payloads round-trip with snake_case names without any naming strategy")
    void kafkaEnvelopeAndPayloadsRoundTripWithSnakeCaseNames() {
        JsonMapper mapper = JsonMapper.builder().build();
        ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto request =
                new ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto(
                        "ord-1", "usr-1", "c-1", "DIRECT_PURCHASE", BigDecimal.TEN, null);
        ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope<ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto> envelope =
                ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope.of(
                        "HOLD_CREATE_REQUESTED", "market-service", request, java.time.Instant.parse("2026-10-12T12:00:00Z"));

        String json = mapper.writeValueAsString(envelope);

        assertThat(json).contains("\"event_id\":", "\"event_type\":\"HOLD_CREATE_REQUESTED\"",
                "\"event_version\":1", "\"timestamp\":\"2026-10-12T12:00:00Z\"", "\"producer\":\"market-service\"",
                "\"payload\":{", "\"order_id\":\"ord-1\"", "\"student_id\":\"usr-1\"", "\"course_id\":\"c-1\"",
                "\"order_type\":\"DIRECT_PURCHASE\"", "\"amount\":10")
                .doesNotContain("eventId", "eventType", "eventVersion", "orderId", "studentId", "courseId", "orderType");
    }

    @Test
    @DisplayName("The envelope's organization_id round-trips in snake_case without any naming strategy")
    void kafkaEnvelopeOrganizationIdRoundTripsInSnakeCase() {
        JsonMapper mapper = JsonMapper.builder().build();
        java.util.UUID organization = java.util.UUID.fromString("0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a");
        ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope<String> envelope =
                ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope.of(
                        "PURCHASE_CONFIRMED", "market-service", "data", java.time.Instant.parse("2026-10-12T12:00:00Z"))
                        .withOrganization(organization);

        String json = mapper.writeValueAsString(envelope);

        assertThat(json).contains("\"organization_id\":\"0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a\"")
                .doesNotContain("organizationId");
        assertThat(mapper.readTree(json).get("organization_id").asString()).isEqualTo(organization.toString());
    }

    @Test
    @DisplayName("Goal management DTOs round-trip with snake_case names without any naming strategy")
    void goalDtosRoundTripWithSnakeCaseNamesWithoutAnyNamingStrategy() {
        JsonMapper mapper = JsonMapper.builder().build();
        java.time.LocalDateTime deadline = java.time.LocalDateTime.of(2026, 12, 1, 10, 0);

        ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto createDto =
                ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto.builder()
                        .title("Meta Examen")
                        .benefitType(ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType.ITEM)
                        .rewardItem(ar.edu.utn.frc.tup.p4.dtos.goals.GoalRewardItemDto.builder()
                                .sourceOfferId(15L)
                                .build())
                        .targetAmount(new BigDecimal("1000.00"))
                        .contributionMode(ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode.FREE)
                        .minContribution(new BigDecimal("50.00"))
                        .maxPerStudent(new BigDecimal("200.00"))
                        .closesAt(deadline)
                        .onFailure(ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy.REFUND)
                        .publish(false)
                        .build();

        String createJson = mapper.writeValueAsString(createDto);
        assertThat(createJson).contains("\"title\":\"Meta Examen\"", "\"benefit_type\":\"ITEM\"",
                "\"reward_item\":", "\"source_offer_id\":15", "\"target_amount\":1000.00",
                "\"contribution_mode\":\"FREE\"", "\"min_contribution\":50.00",
                "\"max_per_student\":200.00", "\"closes_at\":\"2026-12-01T10:00:00\"",
                "\"on_failure\":\"REFUND\"", "\"publish\":false")
                .doesNotContain("benefitType", "rewardItem", "sourceOfferId", "targetAmount",
                        "contributionMode", "minContribution", "maxPerStudent", "closesAt", "onFailure");

        ar.edu.utn.frc.tup.p4.dtos.goals.GoalResponseDto responseDto =
                ar.edu.utn.frc.tup.p4.dtos.goals.GoalResponseDto.builder()
                        .goalId(55L)
                        .title("Meta Examen")
                        .benefitType(ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType.ITEM)
                        .targetAmount(new BigDecimal("1000.00"))
                        .contributionMode(ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode.FREE)
                        .closesAt(deadline)
                        .onFailure(ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy.REFUND)
                        .status(ar.edu.utn.frc.tup.p4.models.enums.GoalStatus.OPEN)
                        .committedAmount(new BigDecimal("300.00"))
                        .confirmedAmount(new BigDecimal("250.00"))
                        .contributorsCount(3)
                        .publishedAt(deadline.minusDays(5))
                        .hasContributions(true)
                        .build();

        String responseJson = mapper.writeValueAsString(responseDto);
        assertThat(responseJson).contains("\"goal_id\":55", "\"status\":\"OPEN\"",
                "\"committed_amount\":300.00", "\"confirmed_amount\":250.00",
                "\"contributors_count\":3", "\"published_at\":\"2026-11-26T10:00:00\"",
                "\"has_contributions\":true")
                .doesNotContain("goalId", "committedAmount", "confirmedAmount", "contributorsCount",
                        "publishedAt", "hasContributions");
    }

    @Test
    @DisplayName("Hold command with a TTL carries ttl_seconds in snake_case (US-9472 T01)")
    void holdCommandWithTtlCarriesSnakeCaseTtlSeconds() {
        JsonMapper mapper = JsonMapper.builder().build();
        ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto request =
                new ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto(
                        "ord-1", "usr-1", "c-1", "COLLECTIVE_PURCHASE", BigDecimal.TEN, 3600L);
        ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope<ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto> envelope =
                ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope.of(
                        "HOLD_CREATE_REQUESTED", "market-service", request, java.time.Instant.parse("2026-10-12T12:00:00Z"));

        String json = mapper.writeValueAsString(envelope);

        assertThat(json).contains("\"ttl_seconds\":3600").doesNotContain("ttlSeconds");
    }

    @Test
    @DisplayName("Course cohort archived payload round-trips with snake_case names without any naming strategy")
    void courseCohortArchivedPayloadRoundTripsWithSnakeCaseNames() {
        JsonMapper mapper = JsonMapper.builder().build();
        java.util.UUID cohortId = java.util.UUID.fromString("11111111-1111-1111-1111-111111111111");
        java.util.UUID baseId = java.util.UUID.fromString("22222222-2222-2222-2222-222222222222");
        java.time.Instant archivedAt = java.time.Instant.parse("2026-10-17T12:00:00Z");

        ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto dto =
                new ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto(cohortId, baseId, archivedAt);

        String json = mapper.writeValueAsString(dto);
        assertThat(json).contains("\"course_cohort_id\":\"11111111-1111-1111-1111-111111111111\"",
                "\"course_base_id\":\"22222222-2222-2222-2222-222222222222\"",
                "\"archived_at\":\"2026-10-17T12:00:00Z\"")
                .doesNotContain("courseCohortId", "courseBaseId", "archivedAt");

        ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto read =
                mapper.readValue(json, ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto.class);
        assertThat(read).isEqualTo(dto);
    }

    @Test
    @DisplayName("HoldExpiryExtendRequestDto round-trips with snake_case names without any naming strategy (US-9477 T01)")
    void holdExpiryExtendRequestDtoRoundTripsWithSnakeCase() {
        JsonMapper mapper = JsonMapper.builder().build();
        java.time.Instant expiry = java.time.Instant.parse("2026-11-15T18:00:00Z");
        ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto request =
                new ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto("ord-uuid-1", "course-1", expiry);
        ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope<ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto> envelope =
                ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope.of(
                        "HOLD_EXPIRY_EXTEND_REQUESTED", "market-service", request, java.time.Instant.parse("2026-10-17T12:00:00Z"));

        String json = mapper.writeValueAsString(envelope);

        assertThat(json).contains("\"order_id\":\"ord-uuid-1\"", "\"course_id\":\"course-1\"", "\"new_expires_at\":\"2026-11-15T18:00:00Z\"")
                .doesNotContain("orderId", "courseId", "newExpiresAt");

        ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto deserialized =
                mapper.readValue(mapper.writeValueAsString(request), ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto.class);
        assertThat(deserialized.orderId()).isEqualTo("ord-uuid-1");
        assertThat(deserialized.courseId()).isEqualTo("course-1");
        assertThat(deserialized.newExpiresAt()).isEqualTo(expiry);
    }

    @Test
    @DisplayName("HoldsExpiryExtendedDto round-trips with snake_case names without any naming strategy (US-9477 T01)")
    void holdsExpiryExtendedDtoRoundTripsWithSnakeCase() {
        JsonMapper mapper = JsonMapper.builder().build();
        ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto dto =
                new ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto("evt-123", "ord-uuid-1", List.of("hld-1", "hld-2"));

        String json = mapper.writeValueAsString(dto);

        assertThat(json).contains("\"correlation_id\":\"evt-123\"", "\"order_id\":\"ord-uuid-1\"", "\"extended_hold_ids\":[\"hld-1\",\"hld-2\"]")
                .doesNotContain("correlationId", "orderId", "extendedHoldIds");

        ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto deserialized =
                mapper.readValue(json, ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto.class);
        assertThat(deserialized.correlationId()).isEqualTo("evt-123");
        assertThat(deserialized.orderId()).isEqualTo("ord-uuid-1");
        assertThat(deserialized.extendedHoldIds()).containsExactly("hld-1", "hld-2");
    }

    @Test
    @DisplayName("OrderHold wire DTOs round-trip with snake_case names without any naming strategy")
    void orderHoldWireDtosRoundTripWithSnakeCaseNames() {
        JsonMapper mapper = JsonMapper.builder().build();
        java.util.UUID reqId = java.util.UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        java.util.UUID ordId = java.util.UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        java.util.UUID hldId = java.util.UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
        java.time.Instant exp = java.time.Instant.parse("2026-11-15T12:00:00Z");

        ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireCreateRequest createReq =
                new ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireCreateRequest(
                        reqId, "usr-1", ordId, "DIRECT_PURCHASE", BigDecimal.TEN, "off-1", 5);
        String createJson = mapper.writeValueAsString(createReq);
        assertThat(createJson).contains("\"request_id\":\"" + reqId + "\"", "\"student_id\":\"usr-1\"",
                "\"order_id\":\"" + ordId + "\"", "\"order_type\":\"DIRECT_PURCHASE\"", "\"amount\":10",
                "\"offer_id\":\"off-1\"", "\"credits_quantity\":5")
                .doesNotContain("requestId", "studentId", "orderId", "orderType", "offerId", "creditsQuantity");

        ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireConfirmRequest confirmReq =
                new ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireConfirmRequest(reqId, "SELLER_ACQUIRES");
        String confirmJson = mapper.writeValueAsString(confirmReq);
        assertThat(confirmJson).contains("\"request_id\":\"" + reqId + "\"", "\"settlement\":\"SELLER_ACQUIRES\"")
                .doesNotContain("requestId");

        ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireResponse resp =
                new ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireResponse(
                        hldId, ordId, "DIRECT_PURCHASE", "PENDING", BigDecimal.TEN, exp, "usr-1", "crs-1");
        String respJson = mapper.writeValueAsString(resp);
        assertThat(respJson).contains("\"hold_id\":\"" + hldId + "\"", "\"order_id\":\"" + ordId + "\"",
                "\"order_type\":\"DIRECT_PURCHASE\"", "\"status\":\"PENDING\"", "\"amount\":10",
                "\"expires_at\":\"2026-11-15T12:00:00Z\"", "\"student_id\":\"usr-1\"", "\"course_id\":\"crs-1\"")
                .doesNotContain("holdId", "orderId", "orderType", "expiresAt", "studentId", "courseId");

        var readCreate = mapper.readValue(createJson, ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireCreateRequest.class);
        assertThat(readCreate).isEqualTo(createReq);

        var readConfirm = mapper.readValue(confirmJson, ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireConfirmRequest.class);
        assertThat(readConfirm).isEqualTo(confirmReq);

        var readResp = mapper.readValue(respJson, ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldWireResponse.class);
        assertThat(readResp).isEqualTo(resp);
    }

    private static void check(Class<?> type, String name, JsonProperty declared, List<String> violations) {
        String expected = toSnakeCase(name);
        if (expected.equals(name)) {
            return;
        }
        if (declared == null || !expected.equals(declared.value())) {
            violations.add(type.getSimpleName() + "." + name
                    + " -> expected @JsonProperty(\"" + expected + "\")");
        }
    }

    private static String toSnakeCase(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }
}
