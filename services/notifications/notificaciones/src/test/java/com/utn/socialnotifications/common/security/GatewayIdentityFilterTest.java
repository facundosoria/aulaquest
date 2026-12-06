package com.utn.socialnotifications.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.servlet.MockMvc;
import com.utn.socialnotifications.support.WireMockMvc;

class GatewayIdentityFilterTest {

    private final MockMvc mvc = WireMockMvc.standalone(new WhoAmIController())
            .addFilters(new GatewayIdentityFilter())
            .build();

    @BeforeEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void leavesRequestAnonymousWithoutIdentityHeaders() throws Exception {
        mvc.perform(get("/who"))
                .andExpect(status().isOk())
                .andExpect(content().string("anonymous"));
    }

    @Test
    void buildsRolesFromServiceScopes() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "ms-1")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,audit"))
                .andExpect(status().isOk())
                .andExpect(content().string("ROLE_MS,audit"));
    }

    @Test
    void mapsEmptyScopesToNoAuthorities() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "ms-1")
                        .header(IdentityHeaders.SERVICE_SCOPES, "  "))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
    }

    @Test
    void buildsUserPrincipalFromIdentityHeaders() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "u-1")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(content().string("ROLE_STUDENT"));

        GatewayPrincipal principal = WhoAmIController.SEEN.get();
        assertEquals("user", principal.type());
        assertEquals("u-1", principal.subjectId());
        assertFalse(principal.isService());
        assertTrue(principal.isUser());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void grantsNoRoleWhenUserRolesHeaderIsAbsent() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "u-1"))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
    }

    @Test
    void buildsMultipleRolesFromUserRolesHeader() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "u-1")
                        .header(IdentityHeaders.USER_ROLES, "ADMIN,GESTOR"))
                .andExpect(status().isOk())
                .andExpect(content().string("ROLE_ADMIN,ROLE_GESTOR"));
    }

    @Test
    void gatewayPrincipalFlagsServiceType() {
        GatewayPrincipal principal = new GatewayPrincipal("service", "ms-1");
        assertTrue(principal.isService());
        assertFalse(principal.isUser());
        assertFalse(new GatewayPrincipal("user", "u-1").isService());
    }

    @Test
    void gatewayPrincipalFlagsUserType() {
        GatewayPrincipal principal = new GatewayPrincipal("user", "u-1");
        assertTrue(principal.isUser());
        assertFalse(principal.isService());
    }

    @Test
    void identityHeadersDefineExpectedNames() {
        assertTrue(IdentityHeaders.PRINCIPAL_TYPE.contains("Principal"));
        assertTrue(IdentityHeaders.SERVICE_ID.contains("Service"));
        assertTrue(IdentityHeaders.SERVICE_SCOPES.contains("Scopes"));
        assertTrue(IdentityHeaders.USER_ID.contains("User"));
        assertTrue(IdentityHeaders.USER_ROLES.contains("Roles"));
    }

    @Test
    void identityHeadersDefineUserIdName() {
        assertTrue(IdentityHeaders.USER_ID.contains("User"));
    }

    @Test
    void buildsAdminRoleFromPrincipalTypeHeader() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "11111111-1111-1111-1111-111111111111")
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(content().string("ROLE_ADMIN"));
    }

    @Test
    void staysAnonymousWithoutPrincipalType() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.USER_ID, "22222222-2222-2222-2222-222222222222")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(content().string("anonymous"));
    }

    @Test
    void serviceHeadersStillTakePrecedenceOverUserId() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "ms-1")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS")
                        .header(IdentityHeaders.USER_ID, "33333333-3333-3333-3333-333333333333"))
                .andExpect(status().isOk())
                .andExpect(content().string("ROLE_MS"));
    }

    @Test
    void mapsAdminScopeToRoleAdmin() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "gateway-1")
                        .header(IdentityHeaders.SERVICE_SCOPES, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(content().string("ROLE_ADMIN"));
    }

    @Test
    void mapsMsAndAdminScopesToBothRoles() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "gateway-1")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,ADMIN"))
                .andExpect(status().isOk())
                .andExpect(content().string("ROLE_ADMIN,ROLE_MS"));
    }

    @Test
    void keepsUnknownScopesVerbatim() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "gateway-1")
                        .header(IdentityHeaders.SERVICE_SCOPES, "audit"))
                .andExpect(status().isOk())
                .andExpect(content().string("audit"));
    }

    @Test
    void mapsMsScopeToRoleMsRegression() throws Exception {
        mvc.perform(get("/who")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "ms-1")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS"))
                .andExpect(status().isOk())
                .andExpect(content().string("ROLE_MS"));
    }

    @RestController
    static final class WhoAmIController {

        static final AtomicReference<GatewayPrincipal> SEEN = new AtomicReference<>();

        @GetMapping("/who")
        String who() {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null) {
                return "anonymous";
            }
            if (authentication.getPrincipal() instanceof GatewayPrincipal principal) {
                SEEN.set(principal);
            }
            return authentication.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .sorted()
                    .reduce((first, second) -> first + "," + second)
                    .orElse("");
        }
    }
}