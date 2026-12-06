package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.AuthzTestConfig;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Set;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Full staff ranking must not bypass the permission required by the bid history. */
@SpringBootTest(properties = "authz.mode=on")
@Import(AuthzTestConfig.class)
class AuctionRankingAuthorizationTest {

    @Autowired private WebApplicationContext context;
    @Autowired private AuthzTestConfig.StubPermissionSource users;
    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "GESTOR", "ADMIN"})
    void staffWithOnlyStudentRead_should_beDenied(String role) throws Exception {
        call(role, Set.of(MarketPermissions.AUCTION_READ)).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "GESTOR", "ADMIN"})
    void staffWithBothReads_should_reachTheAuctionLookup(String role) throws Exception {
        call(role, Set.of(MarketPermissions.AUCTION_READ, MarketPermissions.AUCTION_MANAGEMENT_READ))
                .andExpect(status().isNotFound());
    }

    @Test
    void student_should_requireOnlyStudentRead() throws Exception {
        call("STUDENT", Set.of(MarketPermissions.AUCTION_READ)).andExpect(status().isNotFound());
    }

    private ResultActions call(String role, Set<String> granted) throws Exception {
        UUID user = UUID.randomUUID();
        users.grant(user, TestOrganizations.ORG_A, granted);
        return mvc.perform(get("/api/market/courses/ranking-authz/auctions/" + UUID.randomUUID() + "/ranking")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, user.toString())
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, role));
    }
}
