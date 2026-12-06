package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestUsers;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementAdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real security chain checks for settlement administration. */
@SpringBootTest
class AuctionSettlementAdminHttpTest {
    /** Administrator of the requests, as the gateway sends it: a user id is a UUID. */
    private static final String ADMIN = TestUsers.id("admin-1");

    @Autowired private WebApplicationContext context;
    @MockitoBean private AuctionSettlementAdminService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void settlement_shouldRejectNonAdmins() throws Exception {
        for (String role : new String[]{"STUDENT", "PROFESSOR", "GESTOR"}) {
            for (String action : new String[]{"retry", "cancel"}) {
                mvc.perform(post("/api/market/admin/auctions/" + UUID.randomUUID() + "/settlement/" + action)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("actor-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, role)).andExpect(status().isForbidden());
            }
        }
        verifyNoInteractions(service);
    }

    @Test
    void retry_shouldReturnNotFound_forAdmin() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.retry(TestOrganizations.ORG_A, id, ADMIN)).thenThrow(new AuctionNotFoundException("Unknown auction"));
        mvc.perform(post("/api/market/admin/auctions/" + id + "/settlement/retry")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, ADMIN)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "ADMIN")).andExpect(status().isNotFound());
    }
    @Test
    void cancel_shouldReturnConflict_forUnsafeSettlement() throws Exception {
        UUID id = UUID.randomUUID();
        org.mockito.Mockito.when(service.cancel(TestOrganizations.ORG_A, id, ADMIN)).thenThrow(
                new ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException(
                        ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.FAILED_SETTLEMENT, "Charge uncertain"));
        mvc.perform(post("/api/market/admin/auctions/" + id + "/settlement/cancel")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, ADMIN)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "ADMIN")).andExpect(status().isConflict());
    }

    @Test
    void retry_shouldReturnAcceptedSummary_withSnakeCaseFields() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.retry(TestOrganizations.ORG_A, id, ADMIN)).thenReturn(
                ar.edu.utn.frc.tup.p4.dtos.auction.AuctionSettlementAdminResponseDto.builder()
                        .auctionId(id).action(ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementAdminActionType.RETRY)
                        .applied(true).status(ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus.CONFIRMING_LEDGER)
                        .steps(java.util.List.of()).build());
        mvc.perform(post("/api/market/admin/auctions/" + id + "/settlement/retry")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, ADMIN)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "ADMIN")).andExpect(status().isAccepted())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.auction_id").value(id.toString()));
    }

}
