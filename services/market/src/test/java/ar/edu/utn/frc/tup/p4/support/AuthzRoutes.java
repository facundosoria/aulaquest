package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalExternalBenefitDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalUpdateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.http.HttpMethod;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * The 58 routes with a person on them, as section 3 of docs/identity-adoption-plan.md lists them: for each, a request
 * that gets past argument resolution (valid body, existing route) and then stops without creating or changing
 * anything, the permission that guards it and the roles that guarded it before. Course routes target the archived
 * course of {@link CourseCohortClientStub}, where an allowed write stops at {@code course-market-disabled}; the
 * rest address ids that do not exist. Rows 30 and 31 (staff reads of auctions, question 17 of
 * docs/identity-questions.md) and rows 33 to 40 (bids and chests) carry the codes that were added once the roles they
 * accepted were known; row 41 (the bid withdrawal) is covered by market.auction.bid. Rows 45
 * and 46 are the administrator's settlement recovery, whose code only the administrator packs hold. Row 47 is the
 * platform sales summary; like the course sales summary, it uses {@code market.sales.read}. Row 51 is the staff bid
 * history of an auction, row 52 the course sales history, and row 53 opens a draft now and is guarded like
 * scheduling it (row 28). Row 54 is the staff list of every auction of a course, read like the drafts. Row 55 is
 * the ranking of an auction, read like its detail (row 32).
 * Row 57 is the management read of one offer (tpi-market#353), guarded like the management listing (row 5).
 * Row 58 is the student's own robot skins, read like the order history (row 11).
 */
public final class AuthzRoutes {

    /** Course the course-scoped requests address: archived, so a write stops before it changes anything. */
    public static final String COURSE = CourseCohortClientStub.ARCHIVED_COURSE_ID;

    /** An offer id nothing has. */
    public static final long NO_OFFER = 987_654_321L;

    private static final String BASE = "/api/market";
    private static final String COURSE_BASE = BASE + "/courses/" + COURSE;
    private static final String NO_AUCTION = "5e1ab1de-0000-4000-8000-0000000000a1";
    private static final String NO_TEMPLATE = "no-such-template";
    private static final String[] STAFF = {"PROFESSOR", "ADMIN", "GESTOR"};
    private static final String[] BUYERS = {"STUDENT", "ADMIN", "GESTOR"};
    private static final String[] AUCTION_STAFF = {"PROFESSOR", "GESTOR", "ADMIN"};
    private static final String[] ALL_ROLES = {"STUDENT", "PROFESSOR", "GESTOR", "ADMIN"};
    private static final String[] GOAL_READ_ROLES = {"STUDENT", "PROFESSOR", "ADMIN"};
    private static final String[] STUDENT_ONLY = {"STUDENT"};
    private static final String[] ADMIN_ONLY = {"ADMIN"};

    private AuthzRoutes() {
    }

    /**
     * A route with a person on it.
     *
     * @param row row of the table in section 3 of the plan
     * @param method HTTP method
     * @param path request path
     * @param body JSON body, or {@code null}
     * @param permission code that guards it, or {@code null} when none covers it yet
     * @param legacyRoles roles the route accepted for a person before the permission
     * @param acceptsService whether a service with the {@code MS} scope may also call it
     */
    public record Route(int row, HttpMethod method, String path, String body, String permission,
                        List<String> legacyRoles, boolean acceptsService) {

        /**
         * The name of the case in a report.
         *
         * @return row, method and path
         */
        public String label() {
            return "#" + row + " " + method + " " + path.replace(BASE, "");
        }

        @Override
        public String toString() {
            return label();
        }
    }

    /**
     * Every route of the table, in the order of the plan.
     *
     * @return the 58 routes
     */
    public static List<Route> all() {
        return List.of(
                route(1, HttpMethod.GET, COURSE_BASE + "/catalog", null, MarketPermissions.STORE_READ, BUYERS, true),
                route(2, HttpMethod.GET, COURSE_BASE + "/catalog/" + NO_OFFER, null, MarketPermissions.STORE_READ,
                        BUYERS, true),
                route(3, HttpMethod.GET, BASE + "/offers/" + NO_OFFER, null, MarketPermissions.OFFER_READ,
                        new String[] {"STUDENT", "PROFESSOR", "ADMIN", "GESTOR"}, true),
                route(4, HttpMethod.GET, BASE + "/courses/catalog/summary?courseIds=" + COURSE, null,
                        MarketPermissions.CATALOG_MANAGEMENT_READ, STAFF, true),
                route(5, HttpMethod.GET, COURSE_BASE + "/catalog/manage", null,
                        MarketPermissions.CATALOG_MANAGEMENT_READ, STAFF, false),
                route(6, HttpMethod.POST, COURSE_BASE + "/catalog/manage", wire(publish()),
                        MarketPermissions.OFFER_WRITE, STAFF, false),
                route(7, HttpMethod.PATCH, COURSE_BASE + "/catalog/manage/" + NO_OFFER,
                        wire(CatalogOfferUpdateDto.builder().customName("Escudo editado").build()),
                        MarketPermissions.OFFER_WRITE, STAFF, false),
                route(8, HttpMethod.GET, BASE + "/templates", null, MarketPermissions.TEMPLATE_READ, STAFF, false),
                route(9, HttpMethod.POST, COURSE_BASE + "/orders",
                        wire(PurchaseOrderRequestDto.builder().offerId(NO_OFFER).idempotencyKey("idemp-authz-1")
                                .build()),
                        MarketPermissions.ORDER_PURCHASE, BUYERS, true),
                route(10, HttpMethod.GET, BASE + "/orders/stream/" + Long.MAX_VALUE, null,
                        MarketPermissions.ORDER_STREAM, BUYERS, true),
                route(11, HttpMethod.GET, BASE + "/orders?courseId=" + COURSE, null, MarketPermissions.ORDER_READ,
                        STUDENT_ONLY, false),
                route(12, HttpMethod.GET, BASE + "/orders/" + Long.MAX_VALUE, null, MarketPermissions.ORDER_READ,
                        STUDENT_ONLY, false),
                route(13, HttpMethod.POST, BASE + "/orders/" + Long.MAX_VALUE + "/cancel", null,
                        MarketPermissions.ORDER_CANCEL, STUDENT_ONLY, false),
                route(14, HttpMethod.GET, COURSE_BASE + "/auctions", null, MarketPermissions.AUCTION_READ,
                        ALL_ROLES, false),
                route(15, HttpMethod.POST, COURSE_BASE + "/auctions", LAUNCH, MarketPermissions.AUCTION_WRITE,
                        AUCTION_STAFF, false),
                route(16, HttpMethod.GET, COURSE_BASE + "/goals", null, MarketPermissions.GOAL_READ,
                        GOAL_READ_ROLES, false),
                route(17, HttpMethod.GET, COURSE_BASE + "/goals/1", null, MarketPermissions.GOAL_READ,
                        GOAL_READ_ROLES, false),
                route(18, HttpMethod.GET, COURSE_BASE + "/goals/1/contributors", null,
                        MarketPermissions.GOAL_CONTRIBUTORS_READ, new String[] {"PROFESSOR", "ADMIN"}, false),
                route(19, HttpMethod.POST, COURSE_BASE + "/goals", wire(goalCreate()), MarketPermissions.GOAL_WRITE,
                        STAFF, false),
                route(20, HttpMethod.PATCH, COURSE_BASE + "/goals/1",
                        wire(GoalUpdateRequestDto.builder().title("Meta editada").build()),
                        MarketPermissions.GOAL_WRITE, STAFF, false),
                route(21, HttpMethod.POST, COURSE_BASE + "/goals/1/publish", null, MarketPermissions.GOAL_WRITE,
                        STAFF, false),
                route(22, HttpMethod.POST, COURSE_BASE + "/goals/1/cancel", null, MarketPermissions.GOAL_WRITE,
                        STAFF, false),
                route(23, HttpMethod.DELETE, COURSE_BASE + "/goals/1", null, MarketPermissions.GOAL_WRITE, STAFF,
                        false),
                route(24, HttpMethod.POST, COURSE_BASE + "/goals/1/contributions",
                        wire(new GoalContributionRequestDto(new BigDecimal("100"), "idemp-authz-contribution")),
                        MarketPermissions.GOAL_CONTRIBUTE, STUDENT_ONLY, false),
                route(25, HttpMethod.GET, COURSE_BASE + "/sales/summary", null, MarketPermissions.SALES_READ, STAFF,
                        false),
                route(26, HttpMethod.POST, COURSE_BASE + "/auctions/drafts", DRAFT, MarketPermissions.AUCTION_WRITE,
                        AUCTION_STAFF, false),
                route(27, HttpMethod.PATCH, COURSE_BASE + "/auctions/" + NO_AUCTION,
                        "{\"base_amount\":20,\"version\":0}", MarketPermissions.AUCTION_WRITE, AUCTION_STAFF, false),
                route(28, HttpMethod.POST, COURSE_BASE + "/auctions/" + NO_AUCTION + "/schedule",
                        "{\"scheduled_start_at\":\"2099-01-01T09:00:00\",\"version\":0}",
                        MarketPermissions.AUCTION_WRITE, AUCTION_STAFF, false),
                route(29, HttpMethod.POST, COURSE_BASE + "/auctions/" + NO_AUCTION + "/cancel", "{\"version\":0}",
                        MarketPermissions.AUCTION_WRITE, AUCTION_STAFF, false),
                route(30, HttpMethod.GET, COURSE_BASE + "/auctions/drafts", null,
                        MarketPermissions.AUCTION_MANAGEMENT_READ, AUCTION_STAFF, false),
                route(31, HttpMethod.GET, COURSE_BASE + "/auctions/" + NO_AUCTION, null,
                        MarketPermissions.AUCTION_MANAGEMENT_READ, AUCTION_STAFF, false),
                route(32, HttpMethod.GET, COURSE_BASE + "/auctions/" + NO_AUCTION + "/detail", null,
                        MarketPermissions.AUCTION_READ, ALL_ROLES, false),
                route(33, HttpMethod.POST, COURSE_BASE + "/auctions/" + NO_AUCTION + "/bids", BID,
                        MarketPermissions.AUCTION_BID, STUDENT_ONLY, false),
                route(34, HttpMethod.POST, COURSE_BASE + "/chests", CHEST_CREATE, MarketPermissions.CHEST_WRITE, STAFF, false),
                route(35, HttpMethod.PUT, COURSE_BASE + "/chests/" + NO_OFFER, CHEST_EDIT, MarketPermissions.CHEST_WRITE, STAFF,
                        false),
                route(36, HttpMethod.POST, COURSE_BASE + "/chests/" + NO_OFFER + "/publish", null,
                        MarketPermissions.CHEST_WRITE, STAFF, false),
                route(37, HttpMethod.POST, COURSE_BASE + "/chests/" + NO_OFFER + "/deactivate", null,
                        MarketPermissions.CHEST_WRITE, STAFF, false),
                route(38, HttpMethod.DELETE, COURSE_BASE + "/chests/" + NO_OFFER, null, MarketPermissions.CHEST_WRITE, STAFF,
                        false),
                route(39, HttpMethod.GET, COURSE_BASE + "/chests/" + NO_OFFER, null, MarketPermissions.CHEST_READ, STAFF, false),
                route(40, HttpMethod.GET, COURSE_BASE + "/chests", null, MarketPermissions.CHEST_READ, STAFF, false),
                route(41, HttpMethod.DELETE, COURSE_BASE + "/auctions/" + NO_AUCTION + "/bids", null,
                        MarketPermissions.AUCTION_BID, STUDENT_ONLY, false),
                route(42, HttpMethod.GET, COURSE_BASE + "/auctions/" + NO_AUCTION + "/bids/mine", null,
                        MarketPermissions.AUCTION_BID, STUDENT_ONLY, false),
                route(43, HttpMethod.GET, COURSE_BASE + "/catalog/chests", null, MarketPermissions.STORE_READ,
                        BUYERS, true),
                route(44, HttpMethod.GET, COURSE_BASE + "/catalog/chests/" + NO_OFFER, null,
                        MarketPermissions.STORE_READ, BUYERS, true),
                route(45, HttpMethod.POST, BASE + "/admin/auctions/" + NO_AUCTION + "/settlement/retry", null,
                        MarketPermissions.AUCTION_SETTLEMENT_WRITE, ADMIN_ONLY, false),
                route(46, HttpMethod.POST, BASE + "/admin/auctions/" + NO_AUCTION + "/settlement/cancel", null,
                        MarketPermissions.AUCTION_SETTLEMENT_WRITE, ADMIN_ONLY, false),
                route(47, HttpMethod.GET, BASE + "/sales/summary", null, MarketPermissions.PLATFORM_SALES_READ,
                        new String[] {"ADMIN", "GESTOR"}, false),
                route(48, HttpMethod.POST, COURSE_BASE + "/auctions/" + NO_AUCTION + "/close", "{\"version\":0}",
                        MarketPermissions.AUCTION_WRITE, AUCTION_STAFF, false),
                route(49, HttpMethod.GET, COURSE_BASE + "/auctions/history", null,
                        MarketPermissions.AUCTION_MANAGEMENT_READ, AUCTION_STAFF, false),
                route(50, HttpMethod.POST, COURSE_BASE + "/catalog/chests/" + NO_OFFER + "/orders",
                        "{\"idempotency_key\":\"idemp-authz-chest\"}", MarketPermissions.ORDER_PURCHASE, BUYERS,
                        true),
                route(51, HttpMethod.GET, COURSE_BASE + "/auctions/" + NO_AUCTION + "/bids", null,
                        MarketPermissions.AUCTION_MANAGEMENT_READ, AUCTION_STAFF, false),
                route(52, HttpMethod.GET, COURSE_BASE + "/sales/history", null, MarketPermissions.SALES_READ, STAFF,
                        false),
                route(53, HttpMethod.POST, COURSE_BASE + "/auctions/" + NO_AUCTION + "/open", "{\"version\":0}",
                        MarketPermissions.AUCTION_WRITE, AUCTION_STAFF, false),
                route(54, HttpMethod.GET, COURSE_BASE + "/auctions/manage", null,
                        MarketPermissions.AUCTION_MANAGEMENT_READ, AUCTION_STAFF, false),
                route(55, HttpMethod.GET, COURSE_BASE + "/auctions/" + NO_AUCTION + "/ranking", null,
                        MarketPermissions.AUCTION_READ, ALL_ROLES, false),
                route(56, HttpMethod.GET, COURSE_BASE + "/goals/1/contributors/summary", null,
                        MarketPermissions.GOAL_READ, GOAL_READ_ROLES, false),
                route(57, HttpMethod.GET, COURSE_BASE + "/catalog/manage/" + NO_OFFER, null,
                        MarketPermissions.CATALOG_MANAGEMENT_READ, STAFF, false),
                        route(58, HttpMethod.GET, BASE + "/students/me/robot-skins", null, MarketPermissions.ORDER_READ,
                                STUDENT_ONLY, false));
    }

    private static final String CHEST_CREATE = "{\"name\":\"Cofre\",\"coin_price\":100,"
            + "\"prizes\":[{\"reward_kind\":\"ITEM\",\"source_offer_id\":987654321}]}";
    private static final String CHEST_EDIT = "{\"version\":0," + CHEST_CREATE.substring(1);

    private static final String LAUNCH = "{\"lot\":{\"template_id\":\"" + NO_TEMPLATE + "\"},\"mode\":\"VISIBLE\","
            + "\"duration_minutes\":60,\"final_phase_minutes\":5,\"base_amount\":10}";
    private static final String BID = "{\"amount\":100,\"idempotency_key\":\"idemp-authz-bid\"}";
    private static final String DRAFT = "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"" + NO_TEMPLATE + "\"}}";

    private static Route route(int row, HttpMethod method, String path, String body, String permission,
                               String[] legacyRoles, boolean acceptsService) {
        return new Route(row, method, path, body, permission, List.of(legacyRoles), acceptsService);
    }

    private static CatalogOfferPublishDto publish() {
        return CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo authz")
                .coinPrice(250)
                .totalStock(10)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(2)
                        .applicableChallenges(ChallengeApplicability.ALL)
                        .usableInExams(true)
                        .build())
                .build();
    }

    private static GoalCreateRequestDto goalCreate() {
        return GoalCreateRequestDto.builder()
                .title("Meta authz")
                .targetAmount(new BigDecimal("1000.00"))
                .contributionMode(GoalContributionMode.FREE)
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefit(new GoalExternalBenefitDto("Beneficio", "Desc", null))
                .closesAt(LocalDateTime.now().plusDays(10))
                .build();
    }

    private static String wire(Object body) {
        try {
            return RestWire.requestMapper().writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /**
     * A UUID for a fixed name, for the people the permission tests invent.
     *
     * @param name what the id stands for
     * @return the same UUID for the same name
     */
    public static UUID uuidOf(String name) {
        return UUID.nameUUIDFromBytes(("market-authz-test:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

}
