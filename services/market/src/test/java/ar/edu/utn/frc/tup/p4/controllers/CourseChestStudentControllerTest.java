package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentViewDto;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.ChestStudentQueryService;
import ar.edu.utn.frc.tup.p4.services.StorefrontCatalogService;
import ar.edu.utn.frc.tup.p4.services.impl.ChestStudentAccessGate;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.UUID;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller tests for {@link CourseChestStudentController}: routes, the
 * access gate that runs before the service, problem+json errors and the role
 * expression (US-12003 T03). The {@code @PreAuthorize} filter does not run in
 * standalone MockMvc, so the roles are checked on the annotation; the role
 * matrix over HTTP belongs to #12015.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("CourseChestStudentController (US-12003 T03)")
class CourseChestStudentControllerTest {

    private static final String COURSE = "cohort-a";
    private static final String USER = "501";
    private static final Long CHEST_ID = 7L;
    private static final String BASE = "/api/market/courses/{courseId}/catalog/chests";
    private static final String CHEST = BASE + "/{chestId}";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";
    private static final String[] BUYER_ROLES = {"STUDENT", "ADMIN", "GESTOR"};

    @Mock
    private ChestStudentQueryService queryService;

    @Mock
    private ChestStudentAccessGate accessGate;

    @Mock
    private StorefrontCatalogService storefrontService;

    @Mock
    private ar.edu.utn.frc.tup.p4.services.ChestPurchaseService purchaseService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new CourseChestStudentController(queryService, accessGate, purchaseService),
                        new StorefrontCatalogController(storefrontService))
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .build();
    }

    @Nested
    @DisplayName("routes")
    class Routes {

        @Test
        void list_should_answer200_withTheServiceArray() throws Exception {
            when(queryService.list(TestOrganizations.ORG_A, COURSE, USER)).thenReturn(List.of(view(CHEST_ID), view(8L)));

            mockMvc.perform(as(get(BASE, COURSE), "ROLE_STUDENT"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(2))
                    .andExpect(jsonPath("$[0].chest_id").value(CHEST_ID))
                    .andExpect(jsonPath("$[1].chest_id").value(8))
                    .andExpect(jsonPath("$[0].coin_price").value(100));
        }

        @Test
        void list_should_answerAnEmptyArray_whenThereAreNoChests() throws Exception {
            when(queryService.list(TestOrganizations.ORG_A, COURSE, USER)).thenReturn(List.of());

            mockMvc.perform(as(get(BASE, COURSE), "ROLE_STUDENT"))
                    .andExpect(status().isOk())
                    .andExpect(content().json("[]"));
        }

        @Test
        void detail_should_answer200_withTheServiceChest() throws Exception {
            when(queryService.detail(TestOrganizations.ORG_A, COURSE, CHEST_ID, USER)).thenReturn(view(CHEST_ID));

            mockMvc.perform(as(get(CHEST, COURSE, CHEST_ID), "ROLE_STUDENT"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.chest_id").value(CHEST_ID))
                    .andExpect(jsonPath("$.course_id").value(COURSE));
        }

        @Test
        void gate_should_receiveTheRolesOfThePrincipal() throws Exception {
            mockMvc.perform(as(get(BASE, COURSE), "ROLE_GESTOR", "ROLE_STUDENT"))
                    .andExpect(status().isOk());

            verify(accessGate).require(COURSE, USER, Set.of(UserRole.GESTOR, UserRole.STUDENT));
        }

        @Test
        void gate_should_receiveNoRoles_withoutAPrincipal() throws Exception {
            mockMvc.perform(get(BASE, COURSE).header(IdentityHeaders.USER_ID, USER))
                    .andExpect(status().isOk());

            verify(accessGate).require(COURSE, USER, Set.of());
        }

        @Test
        void admin_should_getTheQuotaOfTheirOwnId() throws Exception {
            mockMvc.perform(get(CHEST, COURSE, CHEST_ID).header(IdentityHeaders.USER_ID, "900")
                            .principal(principal("900", "ROLE_ADMIN")))
                    .andExpect(status().isOk());

            verify(accessGate).require(COURSE, "900", Set.of(UserRole.ADMIN));
            verify(queryService).detail(TestOrganizations.ORG_A, COURSE, CHEST_ID, "900");
        }

        @Test
        void chestsRoute_should_notFallIntoTheStoreOfferDetail() throws Exception {
            when(queryService.list(TestOrganizations.ORG_A, COURSE, USER)).thenReturn(List.of(view(CHEST_ID)));

            mockMvc.perform(as(get("/api/market/courses/{courseId}/catalog/chests", COURSE), "ROLE_STUDENT"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].chest_id").value(CHEST_ID));

            verifyNoInteractions(storefrontService);
        }

        @ParameterizedTest(name = "Accept {0}")
        @ValueSource(strings = {"application/xml", "text/html"})
        void unsupportedAccept_should_answer406_andNeverFallIntoTheStoreOfferDetail(String accept) throws Exception {
            when(queryService.list(TestOrganizations.ORG_A, COURSE, USER)).thenReturn(List.of(view(CHEST_ID)));

            mockMvc.perform(as(get(BASE, COURSE), "ROLE_STUDENT").header("Accept", accept))
                    .andExpect(status().isNotAcceptable());

            verifyNoInteractions(storefrontService);
        }

        @Test
        void anotherJsonAccept_should_stillBeAnsweredByTheChestsRoute() throws Exception {
            when(queryService.list(TestOrganizations.ORG_A, COURSE, USER)).thenReturn(List.of(view(CHEST_ID)));

            mockMvc.perform(as(get(BASE, COURSE), "ROLE_STUDENT").header("Accept", "application/problem+json"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].chest_id").value(CHEST_ID));

            verifyNoInteractions(storefrontService);
        }

        @Test
        void unsupportedAccept_should_answer406_inTheDetail() throws Exception {
            when(queryService.detail(TestOrganizations.ORG_A, COURSE, CHEST_ID, USER)).thenReturn(view(CHEST_ID));

            mockMvc.perform(as(get(CHEST, COURSE, CHEST_ID), "ROLE_STUDENT").header("Accept", "application/xml"))
                    .andExpect(status().isNotAcceptable());

            verifyNoInteractions(storefrontService);
        }

        @Test
        void storeOfferDetail_should_stillAnswer_nextToTheChestsRoute() throws Exception {
            mockMvc.perform(as(get("/api/market/courses/{courseId}/catalog/{itemId}", COURSE, 3L), "ROLE_STUDENT"))
                    .andExpect(status().isOk());

            verify(storefrontService).getOfferDetailForCourse(eq(TestOrganizations.ORG_A), eq(COURSE), eq(3L), eq(USER), any());
            verifyNoInteractions(queryService, accessGate);
        }
    }

    @Nested
    @DisplayName("access before the service")
    class Access {

        @Test
        void gate_should_runBeforeTheService_inTheListing() throws Exception {
            mockMvc.perform(as(get(BASE, COURSE), "ROLE_STUDENT")).andExpect(status().isOk());

            InOrder order = inOrder(accessGate, queryService);
            order.verify(accessGate).require(COURSE, USER, Set.of(UserRole.STUDENT));
            order.verify(queryService).list(TestOrganizations.ORG_A, COURSE, USER);
        }

        @Test
        void gate_should_runBeforeTheService_inTheDetail() throws Exception {
            when(queryService.detail(TestOrganizations.ORG_A, COURSE, CHEST_ID, USER)).thenReturn(view(CHEST_ID));

            mockMvc.perform(as(get(CHEST, COURSE, CHEST_ID), "ROLE_STUDENT")).andExpect(status().isOk());

            InOrder order = inOrder(accessGate, queryService);
            order.verify(accessGate).require(COURSE, USER, Set.of(UserRole.STUDENT));
            order.verify(queryService).detail(TestOrganizations.ORG_A, COURSE, CHEST_ID, USER);
        }

        @Test
        void nonStudent_should_get403_forAChestThatDoesNotExist_withoutReachingTheService() throws Exception {
            doThrow(new StudentNotEnrolledException(USER, COURSE)).when(accessGate)
                    .require(eq(COURSE), eq(USER), any());

            mockMvc.perform(as(get(CHEST, COURSE, 999_999L), "ROLE_STUDENT"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.type").value(ERRORS + "student-not-enrolled"));

            verifyNoInteractions(queryService);
        }
    }

    @Nested
    @DisplayName("errors as problem+json")
    class Errors {

        @ParameterizedTest(name = "{0} en el listado")
        @MethodSource("ar.edu.utn.frc.tup.p4.controllers.CourseChestStudentControllerTest#gateDenials")
        void gateDenial_should_beAProblem_andSkipTheService_inTheListing(String name, MarketException denial,
                                                                          int status, String slug) throws Exception {
            doThrow(denial).when(accessGate).require(eq(COURSE), eq(USER), any());

            mockMvc.perform(as(get(BASE, COURSE), "ROLE_STUDENT"))
                    .andExpect(status().is(status))
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(jsonPath("$.type").value(ERRORS + slug));

            verifyNoInteractions(queryService);
        }

        @ParameterizedTest(name = "{0} en el detalle")
        @MethodSource("ar.edu.utn.frc.tup.p4.controllers.CourseChestStudentControllerTest#gateDenials")
        void gateDenial_should_beAProblem_andSkipTheService_inTheDetail(String name, MarketException denial,
                                                                         int status, String slug) throws Exception {
            doThrow(denial).when(accessGate).require(eq(COURSE), eq(USER), any());

            mockMvc.perform(as(get(CHEST, COURSE, CHEST_ID), "ROLE_STUDENT"))
                    .andExpect(status().is(status))
                    .andExpect(jsonPath("$.type").value(ERRORS + slug));

            verifyNoInteractions(queryService);
        }

        @Test
        void disabledMarket_should_carryTheStoreErrorCode() throws Exception {
            doThrow(new CourseMarketDisabledException(COURSE)).when(accessGate).require(eq(COURSE), eq(USER), any());

            mockMvc.perform(as(get(BASE, COURSE), "ROLE_STUDENT"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value(CourseMarketDisabledException.CODE));
        }

        @Test
        void chestNotVisible_should_answer404() throws Exception {
            when(queryService.detail(TestOrganizations.ORG_A, COURSE, CHEST_ID, USER)).thenThrow(new ChestNotFoundException(CHEST_ID, COURSE));

            mockMvc.perform(as(get(CHEST, COURSE, CHEST_ID), "ROLE_STUDENT"))
                    .andExpect(status().isNotFound())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(jsonPath("$.type").value(ERRORS + "chest-not-found"))
                    .andExpect(jsonPath("$.code").value("MARKET_CHEST_NOT_FOUND"));
        }

        @ParameterizedTest
        @ValueSource(strings = {BASE, CHEST})
        void missingUserId_should_answer400_withoutTheGateOrTheService(String path) throws Exception {
            mockMvc.perform(get(path, COURSE, CHEST_ID).principal(principal(USER, "ROLE_STUDENT")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value(ERRORS + "missing-header"))
                    .andExpect(jsonPath("$.errors[0].field").value(IdentityHeaders.USER_ID));

            verifyNoInteractions(accessGate, queryService);
        }

        @Test
        void nonNumericChestId_should_answer400_withoutTheGateOrTheService() throws Exception {
            mockMvc.perform(as(get(BASE + "/abc", COURSE), "ROLE_STUDENT"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value(ERRORS + "invalid-path-parameter"))
                    .andExpect(jsonPath("$.errors[0].field").value("chestId"));

            verifyNoInteractions(accessGate, queryService);
        }
    }

    @Nested
    @DisplayName("roles")
    class Roles {

        @Test
        void listing_should_allowTheBuyerRolesOnly() throws Exception {
            Method listing = CourseChestStudentController.class
                    .getMethod("listChests", String.class, String.class, UUID.class, Authentication.class);

            assertStoreRead(listing);
        }

        @Test
        void detail_should_allowTheBuyerRolesOnly() throws Exception {
            Method detail = CourseChestStudentController.class
                    .getMethod("getChest", String.class, Long.class, String.class, UUID.class,
                            Authentication.class);

            assertStoreRead(detail);
        }

        private void assertStoreRead(Method route) {
            RequirePermission permission = route.getAnnotation(RequirePermission.class);

            assertThat(permission.value()).isEqualTo(MarketPermissions.STORE_READ);
            assertThat(permission.legacyRoles()).containsExactly(BUYER_ROLES);
            assertThat(route.getAnnotation(PreAuthorize.class).value()).isEqualTo(ServiceCallerGuard.PRE_AUTHORIZE);
        }
    }

    static Stream<Arguments> gateDenials() {
        return Stream.of(
                Arguments.of("No es alumno", new StudentNotEnrolledException(USER, COURSE), 403,
                        "student-not-enrolled"),
                Arguments.of("Mercado deshabilitado", new CourseMarketDisabledException(COURSE), 403,
                        "course-market-disabled"),
                Arguments.of("Cursos caído", new CourseServiceUnavailableException(), 503,
                        "course-service-unavailable"));
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String... roles) {
        return request.header(IdentityHeaders.USER_ID, USER).principal(principal(USER, roles));
    }

    private static Authentication principal(String user, String... roles) {
        return new UsernamePasswordAuthenticationToken(user, "N/A",
                Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList());
    }

    private static ChestStudentViewDto view(Long chestId) {
        return ChestStudentViewDto.builder().chestId(chestId).courseId(COURSE).name("Cofre de bronce")
                .coinPrice(100).showProbabilities(true).prizes(List.of()).build();
    }
}
