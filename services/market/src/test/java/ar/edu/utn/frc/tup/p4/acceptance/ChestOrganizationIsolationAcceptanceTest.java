package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.repositories.ChestRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.IsolationHttp;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import ar.edu.utn.frc.tup.p4.support.OrganizationPermissionTestConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every chest route through HTTP security and the real scoped service, A to B and B to A. */
@SpringBootTest(properties = "authz.mode=on")
@Transactional
@Import(OrganizationPermissionTestConfig.class)
@ParameterizedClass
@MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
class ChestOrganizationIsolationAcceptanceTest {

    private static final String BASE = "/api/market/courses/same-chest-course/chests";
    private static final String COURSE = "same-chest-course";
    private static final String USER = TestUsers.id("chest-admin");
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private WebApplicationContext context;
    @Autowired private ChestRepository chests;
    @Autowired private ChestRewardRepository rewards;
    @Autowired private CourseCatalogOfferRepository offers;
    @Autowired private OutboxEventRepository outbox;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private CourseMembershipService memberships;

    private final UUID owner;
    private final UUID foreign;
    private MockMvc mvc;

    ChestOrganizationIsolationAcceptanceTest(UUID owner, UUID foreign) {
        this.owner = owner;
        this.foreign = foreign;
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void foreignDetailAndEveryMutationAreTheMissingChestErrorWithoutEffects() throws Exception {
        for (String action : List.of("detail", "update", "publish", "deactivate", "discard")) {
            ChestEntity chest = chest(owner, "Privado");
            long messages = outbox.count();
            MvcResult hidden = mvc.perform(as(operation(action, chest.getId()), foreign))
                    .andExpect(status().isNotFound()).andReturn();
            assertThat(chests.findById(chest.getId())).get().satisfies(stored -> {
                assertThat(stored.getName()).isEqualTo("Privado");
                assertThat(stored.getDeleted()).isFalse();
                assertThat(stored.getVersion()).isZero();
            });
            chests.delete(chest);
            chests.flush();
            MvcResult missing = mvc.perform(as(operation(action, chest.getId()), foreign))
                    .andExpect(status().isNotFound()).andReturn();
            assertThat(IsolationHttp.comparable(hidden.getResponse().getContentAsString()))
                    .isEqualTo(IsolationHttp.comparable(missing.getResponse().getContentAsString()));
            assertThat(outbox.count()).isEqualTo(messages);
        }
    }

    @Test
    void listAndDetailSeeOnlyTheCallerOrganizationOnTheSameCourse() throws Exception {
        prize(chest(owner, "Privado"), 40);
        ChestEntity own = chest(foreign, "Propio");
        prize(own, 90);

        mvc.perform(as(get(BASE), foreign)).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].chest_id").value(own.getId()))
                .andExpect(jsonPath("$.content[0].prizes[0].item_value").value(90));
        mvc.perform(as(get(BASE + "/" + own.getId()), foreign)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Propio"));
    }

    @Test
    void createAndEditCannotCopyAnOfferFromAnotherOrganization() throws Exception {
        Long foreignOffer = offer(owner);
        mvc.perform(as(post(BASE).contentType(MediaType.APPLICATION_JSON).content(body(foreignOffer)), foreign))
                .andExpect(status().isBadRequest());
        assertThat(chests.count()).isZero();

        Long ownOffer = offer(foreign);
        MvcResult created = mvc.perform(as(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content(body(ownOffer)), foreign)).andExpect(status().isCreated()).andReturn();
        long id = JSON.readTree(created.getResponse().getContentAsString()).path("chest_id").asLong();
        assertThat(chests.findById(id)).get().extracting(ChestEntity::getOrganizationId).isEqualTo(foreign);
        mvc.perform(as(put(BASE + "/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0," + body(foreignOffer).substring(1)), foreign))
                .andExpect(status().isBadRequest());
        assertThat(chests.findById(id)).get().extracting(ChestEntity::getVersion).isEqualTo(0L);
    }

    @Test
    void everyRouteWithoutOrganizationIsRouteNotFound() throws Exception {
        for (String action : List.of("detail", "update", "publish", "deactivate", "discard", "list", "create")) {
            mvc.perform(as(operation(action, 987654L), null)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"));
        }
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, UUID organizationId) {
        return IsolationHttp.as(request, organizationId, USER, "ADMIN");
    }

    private static MockHttpServletRequestBuilder operation(String action, long id) {
        String path = BASE + "/" + id;
        return switch (action) {
            case "detail" -> get(path);
            case "list" -> get(BASE);
            case "update" -> put(path).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"version\":0," + body(987654L).substring(1));
            case "create" -> post(BASE).contentType(MediaType.APPLICATION_JSON).content(body(987654L));
            case "discard" -> delete(path);
            default -> post(path + "/" + action);
        };
    }

    private ChestEntity chest(UUID organizationId, String name) {
        return chests.saveAndFlush(ChestEntity.builder().organizationId(organizationId).courseId(COURSE)
                .createdBy(USER).name(name).coinPrice(100).build());
    }

    private Long offer(UUID organizationId) {
        return offers.saveAndFlush(CourseCatalogOfferEntity.builder().organizationId(organizationId).courseId(COURSE)
                .templateId("chest-shield").itemType(ItemType.SHIELD).customName("Escudo").coinPrice(40)
                .charges(3).applicableChallenges(ChallengeApplicability.ALL).active(true).deleted(false).build()).getId();
    }

    private void prize(ChestEntity chest, int value) {
        rewards.saveAndFlush(ChestRewardEntity.builder().organizationId(chest.getOrganizationId())
                .chestId(chest.getId()).rewardKind(ChestRewardKind.ITEM).rarity(ChestRarity.COMMON)
                .position(0).itemValue(value).itemSnapshot(AuctionItemSnapshot.builder()
                        .templateId("chest-shield").itemType(ItemType.SHIELD).itemName("Escudo").charges(3)
                        .applicableChallenges(ChallengeApplicability.ALL).build()).build());
    }

    private static String body(long offerId) {
        return "{\"name\":\"Cofre\",\"coin_price\":100,\"prizes\":[{\"reward_kind\":\"ITEM\","
                + "\"source_offer_id\":" + offerId + "}]}";
    }
}
