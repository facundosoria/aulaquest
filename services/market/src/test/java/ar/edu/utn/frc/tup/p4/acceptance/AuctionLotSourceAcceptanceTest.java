package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-to-H2 acceptance of the lot source of an auction: a draft moves between a base template and a
 * shop offer, a scheduled auction keeps its source, and the legacy root {@code source_offer_id} must
 * agree with the lot (tpi-market#450).
 */
@SpringBootTest
@DisplayName("Auction lot source: template or shop offer (tpi-market#450)")
class AuctionLotSourceAcceptanceTest {

    private static final String COURSE_ID = "I450_LOT_SOURCE";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions";
    private static final String DRAFTS_URL = BASE_URL + "/drafts";
    private static final String SHIELD = "i450-shield";
    private static final LocalDate COHORT_END = LocalDate.of(2026, 10, 31);
    private static final LocalDateTime SCHEDULED_START = LocalDateTime.of(2026, 10, 25, 9, 0);

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private CourseCohortClient cohorts;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private BaseTemplateRepository templates;
    @Autowired private AuctionRepository auctions;
    @Autowired private CourseCatalogOfferRepository offers;

    private MockMvc mvc;
    private Long templateId;
    private final List<Long> offerIds = new ArrayList<>();
    private Long shieldOffer;
    private Long otherShieldOffer;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(Instant.parse("2026-10-19T12:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(cohorts.findCohortEndDate(COURSE_ID)).thenReturn(Optional.of(COHORT_END));
        templateId = templates.saveAndFlush(BaseTemplateEntity.builder()
                .templateId(SHIELD).itemType(ItemType.SHIELD)
                .name("Template shield").description("Template description")
                .defaultCoinPrice(700).defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .active(true).deleted(false).build()).getId();
        shieldOffer = saveShieldOffer("Escudo de la tienda", 4);
        otherShieldOffer = saveShieldOffer("Otro escudo", 6);
    }

    @AfterEach
    void cleanUp() {
        auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId()))
                .forEach(auctions::delete);
        offers.deleteAllById(offerIds);
        templates.deleteById(templateId);
    }

    @Test
    void draft_should_moveItsLot_fromATemplate_toAShopOffer() throws Exception {
        UUID id = createdDraftId(templateDraft());

        patchAuction(id, "{\"version\":0,\"source_offer_id\":null,\"lot\":{\"source_offer_id\":" + shieldOffer
                + ",\"template_id\":null,\"configuration\":null,\"name\":null}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source_catalog_offer_id").value(shieldOffer))
                .andExpect(jsonPath("$.lot.name").value("Escudo de la tienda"))
                .andExpect(jsonPath("$.lot.configuration.charges").value(4));
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getSourceOfferId()).isEqualTo(shieldOffer);
        assertThat(stored.getItemSnapshot().getCharges()).isEqualTo(4);
    }

    @Test
    void draft_should_moveItsLot_fromAShopOffer_backToATemplate() throws Exception {
        UUID id = createdDraftId(offerDraft(shieldOffer));

        patchAuction(id, "{\"version\":0,\"source_offer_id\":null,\"lot\":{\"source_offer_id\":null,"
                + "\"template_id\":\"" + SHIELD + "\",\"name\":null}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source_catalog_offer_id").value(nullValue()))
                .andExpect(jsonPath("$.lot.template_id").value(SHIELD))
                .andExpect(jsonPath("$.lot.name").value("Template shield"))
                .andExpect(jsonPath("$.lot.configuration.charges").value(2));
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getSourceOfferId()).isNull();
        assertThat(stored.getItemSnapshot().getCharges()).isEqualTo(2);
    }

    @Test
    void draft_should_moveItsLot_toAnotherShopOffer() throws Exception {
        UUID id = createdDraftId(offerDraft(shieldOffer));

        patchAuction(id, "{\"version\":0,\"lot\":{\"source_offer_id\":" + otherShieldOffer + ",\"name\":null}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source_catalog_offer_id").value(otherShieldOffer))
                .andExpect(jsonPath("$.lot.name").value("Otro escudo"));
        assertThat(auctions.findById(id).orElseThrow().getSourceOfferId()).isEqualTo(otherShieldOffer);
    }

    @Test
    void draft_should_keepItsShopOffer_when_onlyTheLotNameChanges() throws Exception {
        UUID id = createdDraftId(offerDraft(shieldOffer));

        patchAuction(id, "{\"version\":0,\"lot\":{\"name\":\"Escudo del final\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source_catalog_offer_id").value(shieldOffer))
                .andExpect(jsonPath("$.lot.name").value("Escudo del final"))
                .andExpect(jsonPath("$.lot.configuration.charges").value(4));
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getSourceOfferId()).isEqualTo(shieldOffer);
        assertThat(stored.getItemSnapshot().getCharges()).isEqualTo(4);
    }

    @Test
    void draft_should_keepTheLotNameAndDescription_when_thePatchRepeatsTheSameOffer() throws Exception {
        UUID id = createdDraftId("{\"mode\":\"VISIBLE\",\"lot\":{\"source_offer_id\":" + shieldOffer
                + ",\"name\":\"Escudo del final\",\"description\":\"Para el TP\"}}");

        patchAuction(id, "{\"version\":0,\"lot\":{\"source_offer_id\":" + shieldOffer + "}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source_catalog_offer_id").value(shieldOffer))
                .andExpect(jsonPath("$.lot.name").value("Escudo del final"))
                .andExpect(jsonPath("$.lot.description").value("Para el TP"));
        AuctionItemSnapshot stored = auctions.findById(id).orElseThrow().getItemSnapshot();
        assertThat(stored.getItemName()).isEqualTo("Escudo del final");
        assertThat(stored.getItemDescription()).isEqualTo("Para el TP");
    }

    @Test
    @DisplayName("An old draft resolved from a template but carrying a source offer keeps its mechanics on rename")
    void legacyDraft_should_keepItsStoredMechanics_when_onlyTheNameChanges() throws Exception {
        AuctionEntity legacy = templateAuction();
        legacy.setSourceOfferId(shieldOffer);
        UUID id = auctions.saveAndFlush(legacy).getId();

        patchAuction(id, "{\"version\":0,\"lot\":{\"name\":\"Escudo renombrado\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lot.name").value("Escudo renombrado"))
                .andExpect(jsonPath("$.lot.configuration.charges").value(2));
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getItemSnapshot().getCharges()).isEqualTo(2);
        assertThat(stored.getItemSnapshot().getTemplateId()).isEqualTo(SHIELD);
        assertThat(stored.getSourceOfferId()).isEqualTo(shieldOffer);
    }

    @Test
    @DisplayName("A stored lot above the mechanics limits can still be renamed (tpi-market#450)")
    void draft_should_renameAStoredLotAboveTheLimits_andKeepItsMechanics() throws Exception {
        AuctionEntity stored = templateAuction();
        stored.setItemSnapshot(stored.getItemSnapshot().toBuilder().charges(100).build());
        UUID id = auctions.saveAndFlush(stored).getId();

        patchAuction(id, "{\"version\":0,\"lot\":{\"name\":\"Escudo renombrado\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lot.name").value("Escudo renombrado"))
                .andExpect(jsonPath("$.lot.configuration.charges").value(100));
        assertThat(auctions.findById(id).orElseThrow().getItemSnapshot().getCharges()).isEqualTo(100);
    }

    @Test
    void draft_should_reject_newChargesAboveTheLimit() throws Exception {
        UUID id = createdDraftId(templateDraft());

        patchAuction(id, "{\"version\":0,\"lot\":{\"configuration\":{\"charges\":100}}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("lot.configuration.charges"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"));
    }

    @Test
    @DisplayName("Renaming an old lot without a description does not read its offer, even when it is gone")
    void legacyDraft_should_beRenamed_withoutReadingItsMissingOffer() throws Exception {
        AuctionEntity legacy = templateAuction();
        legacy.setSourceOfferId(999_999L);
        UUID id = auctions.saveAndFlush(legacy).getId();

        patchAuction(id, "{\"version\":0,\"lot\":{\"name\":\"Escudo renombrado\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lot.name").value("Escudo renombrado"))
                .andExpect(jsonPath("$.lot.description").doesNotExist())
                .andExpect(jsonPath("$.lot.configuration.charges").value(2));
    }

    @Test
    void sameOfferPatch_should_reject_anUnknownLotField() throws Exception {
        UUID id = createdDraftId(offerDraft(shieldOffer));

        patchAuction(id, "{\"version\":0,\"lot\":{\"name\":\"Otro\",\"description\":\"x\",\"color\":\"red\"}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("lot.color"));
        assertThat(auctions.findById(id).orElseThrow().getVersion()).isZero();
    }

    @Test
    void sameOfferPatch_should_reject_aTemplateBesideTheOffer() throws Exception {
        UUID id = createdDraftId(offerDraft(shieldOffer));

        patchAuction(id, "{\"version\":0,\"lot\":{\"source_offer_id\":" + shieldOffer + ",\"template_id\":\""
                + SHIELD + "\",\"name\":\"Otro\",\"description\":\"x\"}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("lot"));
        assertThat(auctions.findById(id).orElseThrow().getVersion()).isZero();
    }

    @Test
    void scheduledAuction_should_conflict_when_itsLotSourceChanges_andKeepIt() throws Exception {
        UUID id = scheduledTemplateAuctionId();

        patchAuction(id, "{\"version\":0,\"lot\":{\"source_offer_id\":" + shieldOffer
                + ",\"template_id\":null,\"configuration\":null}}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_STATE_CONFLICT"))
                .andExpect(jsonPath("$.params.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.errors[0].field").value("lot.source_offer_id"));
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getSourceOfferId()).isNull();
        assertThat(stored.getItemSnapshot().getTemplateId()).isEqualTo(SHIELD);
        assertThat(stored.getVersion()).isZero();
    }

    @Test
    void scheduledAuction_should_stillEditItsLotName_withTheSameSource() throws Exception {
        UUID id = scheduledTemplateAuctionId();

        patchAuction(id, "{\"version\":0,\"lot\":{\"name\":\"Escudo del final\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lot.name").value("Escudo del final"));
    }

    @Test
    void createDraft_should_reject_aRootSourceOffer_thatDisagreesWithTheLot() throws Exception {
        createDraft("{\"mode\":\"VISIBLE\",\"source_offer_id\":" + shieldOffer
                + ",\"lot\":{\"template_id\":\"" + SHIELD + "\"}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("source_offer_id"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"));
        assertThat(stored()).isEmpty();
    }

    @Test
    void createDraft_should_accept_aRootSourceOffer_thatMatchesTheLot() throws Exception {
        createDraft("{\"mode\":\"VISIBLE\",\"source_offer_id\":" + shieldOffer
                + ",\"lot\":{\"source_offer_id\":" + shieldOffer + "}}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.source_catalog_offer_id").value(shieldOffer));
    }

    @Test
    void patch_should_reject_aRootSourceOffer_withoutTheLot_insteadOfIgnoringIt() throws Exception {
        UUID id = createdDraftId(templateDraft());

        patchAuction(id, "{\"version\":0,\"source_offer_id\":" + shieldOffer + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("source_offer_id"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"));
        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getSourceOfferId()).isNull();
        assertThat(stored.getVersion()).isZero();
    }

    @Test
    void launch_should_reject_aRootSourceOffer_thatDisagreesWithTheLot() throws Exception {
        mvc.perform(post(BASE_URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source_offer_id\":" + shieldOffer + ",\"lot\":{\"template_id\":\"" + SHIELD
                                + "\"},\"mode\":\"BLIND\",\"duration_minutes\":60}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("source_offer_id"));
        assertThat(stored()).isEmpty();
    }

    private String templateDraft() {
        return "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"" + SHIELD + "\"}}";
    }

    private static String offerDraft(Long offerId) {
        return "{\"mode\":\"VISIBLE\",\"lot\":{\"source_offer_id\":" + offerId + "}}";
    }

    private Long saveShieldOffer(String name, int charges) {
        Long id = offers.save(CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A).courseId(COURSE_ID).templateId(SHIELD)
                .itemType(ItemType.SHIELD).customName(name).coinPrice(100).charges(charges)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true)
                .totalStock(5).availableStock(5).active(true).deleted(false).build()).getId();
        offerIds.add(id);
        return id;
    }

    private UUID scheduledTemplateAuctionId() {
        AuctionEntity auction = templateAuction();
        auction.schedule(SCHEDULED_START);
        return auctions.saveAndFlush(auction).getId();
    }

    private static AuctionEntity templateAuction() {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy(TestUsers.id("prof-1"));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId(SHIELD).itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        return auction;
    }

    private ResultActions createDraft(String body) throws Exception {
        return mvc.perform(post(DRAFTS_URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions patchAuction(UUID id, String body) throws Exception {
        return mvc.perform(patch(BASE_URL + "/" + id).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-2"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID createdDraftId(String body) throws Exception {
        createDraft(body).andExpect(status().isCreated());
        List<AuctionEntity> stored = stored();
        assertThat(stored).hasSize(1);
        return stored.getFirst().getId();
    }

    private List<AuctionEntity> stored() {
        return auctions.findAll().stream().filter(auction -> COURSE_ID.equals(auction.getCourseId())).toList();
    }
}
