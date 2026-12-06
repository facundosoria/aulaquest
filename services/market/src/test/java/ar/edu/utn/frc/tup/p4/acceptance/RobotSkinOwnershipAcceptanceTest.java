package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.RobotSkins;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.RobotSkinOfferSeeder;
import ar.edu.utn.frc.tup.p4.support.AuthzRoutes;
import ar.edu.utn.frc.tup.p4.support.AuthzTestConfig;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Robot skin ownership against the real schema of the tests (H2): the query that joins the order with its
 * offer, the HTTP routes with their authorization, and the idempotent offer seeding.
 */
@SpringBootTest
@Import(AuthzTestConfig.class)
@DisplayName("Robot skins: ownership, routes and offer seeding")
class RobotSkinOwnershipAcceptanceTest {

    private static final String OTHER_COURSE = "COURSE_SKIN_OTHER";
    private static final String ARCHIVED_COURSE = "COURSE_SKIN_ARCHIVED_AFTER_PURCHASE";
    private static final String SERVICE_SCOPE = "market.robot-skins.read";

    @MockitoBean private CourseCohortClient cohorts;

    @Autowired private WebApplicationContext context;
    @Autowired private CourseCatalogOfferRepository offerRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private RobotSkinOfferSeeder seeder;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        CourseCohortClientStub.install(cohorts);
    }

    private CourseCatalogOfferEntity skinOffer(UUID organization, String course, String templateId) {
        return offerRepository.saveAndFlush(CourseCatalogOfferEntity.builder()
                .organizationId(organization).courseId(course).templateId(templateId)
                .itemType(ItemType.ROBOT_SKIN).customName("Skin").coinPrice(150).active(true).deleted(false).build());
    }

    private void order(UUID organization, String course, String student, CourseCatalogOfferEntity offer,
                       OrderStatus status) {
        orderRepository.saveAndFlush(OrderEntity.builder().organizationId(organization).orderRef(UUID.randomUUID())
                .courseId(course).studentId(student).offerId(offer.getId()).itemType(ItemType.ROBOT_SKIN)
                .offerName("Skin").quantity(1).appliedPrice(new BigDecimal("150.00")).status(status)
                .idempotencyKey(UUID.randomUUID().toString()).deleted(false).build());
    }

    private MvcResult asStudent(String path, String student) throws Exception {
        return mvc.perform(get(path)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, student)
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())).andReturn();
    }

    private MvcResult asService(String path, String scopes) throws Exception {
        MockHttpServletRequestBuilder request = get(path)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, "roadmap-service")
                .header(IdentityHeaders.SERVICE_SCOPES, scopes)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
        return mvc.perform(request).andReturn();
    }

    @Test
    @DisplayName("A skin bought in any course counts, even if that course was archived later; blue never appears")
    void ownershipAcrossCourses() throws Exception {
        String student = AuthzRoutes.uuidOf("skin-owner").toString();
        order(TestOrganizations.ORG_A, OTHER_COURSE, student,
                skinOffer(TestOrganizations.ORG_A, OTHER_COURSE, "tpl-skin-robot-red"), OrderStatus.CONFIRMED);
        order(TestOrganizations.ORG_A, ARCHIVED_COURSE, student,
                skinOffer(TestOrganizations.ORG_A, ARCHIVED_COURSE, "tpl-skin-robot-gold"), OrderStatus.CONFIRMED);

        MvcResult result = asStudent("/api/market/students/me/robot-skins", student);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString())
                .isEqualTo("{\"owned\":[\"ROBOT_SKIN_RED\",\"ROBOT_SKIN_GOLD\"]}");
    }

    @Test
    @DisplayName("Orders not CONFIRMED, from another student or from another organization do not count")
    void onlyConfirmedOrdersOfTheStudentInTheOrganization() throws Exception {
        String student = AuthzRoutes.uuidOf("skin-pending").toString();
        String other = AuthzRoutes.uuidOf("skin-someone-else").toString();
        CourseCatalogOfferEntity red = skinOffer(TestOrganizations.ORG_A, "COURSE_SKIN_A", "tpl-skin-robot-red");
        order(TestOrganizations.ORG_A, "COURSE_SKIN_A", student, red, OrderStatus.HOLD_GRANTED);
        order(TestOrganizations.ORG_A, "COURSE_SKIN_A", student, red, OrderStatus.CANCELLED);
        order(TestOrganizations.ORG_A, "COURSE_SKIN_A", other, red, OrderStatus.CONFIRMED);
        order(TestOrganizations.ORG_B, "COURSE_SKIN_B", student,
                skinOffer(TestOrganizations.ORG_B, "COURSE_SKIN_B", "tpl-skin-robot-silver"), OrderStatus.CONFIRMED);

        MvcResult result = asStudent("/api/market/students/me/robot-skins", student);

        assertThat(result.getResponse().getContentAsString()).isEqualTo("{\"owned\":[]}");
    }

    @Test
    @DisplayName("A service with market.robot-skins.read reads a student's skins in its organization")
    void serviceWithTheScope() throws Exception {
        String student = AuthzRoutes.uuidOf("skin-for-service").toString();
        order(TestOrganizations.ORG_A, "COURSE_SKIN_S", student,
                skinOffer(TestOrganizations.ORG_A, "COURSE_SKIN_S", "tpl-skin-robot-silver"), OrderStatus.CONFIRMED);

        MvcResult result = asService("/api/market/students/" + student + "/robot-skins", SERVICE_SCOPE);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).isEqualTo("{\"owned\":[\"ROBOT_SKIN_SILVER\"]}");
    }

    @Test
    @DisplayName("A service without the scope, and a person, are refused on the service route")
    void serviceRouteRefusesEveryoneElse() throws Exception {
        String student = AuthzRoutes.uuidOf("skin-private").toString();
        String path = "/api/market/students/" + student + "/robot-skins";

        assertThat(asService(path, "MS,market.catalog.read").getResponse().getStatus()).isEqualTo(403);
        assertThat(asStudent(path, student).getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get(path)).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("A service never gets the student's own route: refused (403), or 400 for the missing X-User-Id")
    void ownRouteRefusesServices() throws Exception {
        assertThat(asService("/api/market/students/me/robot-skins", SERVICE_SCOPE + ",MS")
                .getResponse().getStatus()).isIn(400, 403);
    }

    @Test
    @DisplayName("Seeding twice leaves exactly one active, unlimited offer per skin, at the template price")
    void seedingIsIdempotent() {
        String course = "COURSE_SKIN_SEED";

        seeder.ensureOffers(TestOrganizations.ORG_A, course);
        seeder.ensureOffers(TestOrganizations.ORG_A, course);

        List<CourseCatalogOfferEntity> offers = offerRepository.findForManagementByCourseIdAndItemType(
                TestOrganizations.ORG_A, course, ItemType.ROBOT_SKIN);
        assertThat(offers).extracting(CourseCatalogOfferEntity::getTemplateId)
                .containsExactlyInAnyOrderElementsOf(RobotSkins.templateIds());
        assertThat(offers).allSatisfy(offer -> {
            assertThat(offer.getActive()).isTrue();
            assertThat(offer.getTotalStock()).isNull();
        });
        assertThat(offers).extracting(CourseCatalogOfferEntity::getCoinPrice).containsExactlyInAnyOrder(150, 400, 900);
        assertThat(offerRepository.findRobotSkinTemplateIdsByCourse(TestOrganizations.ORG_B, course)).isEmpty();
    }
}
