package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestStateConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestVersionConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.ChestManageService;
import ar.edu.utn.frc.tup.p4.services.ChestQueryService;
import ar.edu.utn.frc.tup.p4.services.impl.ChestAccessGate;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller tests for {@link CourseChestManageController}: routes, status
 * codes, strict and validated bodies, the access gate that runs before each
 * service call, and problem+json errors (US-12002 T06).
 * The {@code @PreAuthorize} role filter does not run in standalone MockMvc;
 * the role matrix over HTTP belongs to #12011.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("CourseChestManageController (US-12002 T06)")
class CourseChestManageControllerTest {

    private static final String COURSE = "cohort-a";
    private static final String USER = ar.edu.utn.frc.tup.p4.support.TestUsers.id("chest-professor");
    private static final Long CHEST_ID = 5L;
    private static final String BASE = "/api/market/courses/{courseId}/chests";
    private static final String CHEST = BASE + "/{chestId}";
    private static final Set<UserRole> PROFESSOR_ROLES = Set.of(UserRole.PROFESSOR);
    private static final String ERRORS = "https://tpi.utn.frc/errors/";
    private static final String VALID_BODY = """
            {"name": "Cofre de bronce", "coin_price": 100,
             "prizes": [{"reward_kind": "ITEM", "source_offer_id": 7}]}""";
    private static final String VALID_EDIT = """
            {"name": "Cofre de bronce", "coin_price": 100, "version": 3,
             "prizes": [{"reward_kind": "ITEM", "source_offer_id": 7}]}""";

    @Mock
    private ChestManageService manageService;

    @Mock
    private ChestQueryService queryService;

    @Mock
    private ChestAccessGate accessGate;

    @InjectMocks
    private CourseChestManageController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setMessageConverters(RestWire.strictConverter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .setValidator(new LocalValidatorFactoryBean())
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .build();
    }

    @Nested
    @DisplayName("routes")
    class Routes {

        @Test
        void create_should_answer201_withoutLocation_andPassCourseUserAndRoles() throws Exception {
            when(manageService.create(eq(ORG_A), eq(COURSE), eq(USER), any())).thenReturn(response(ChestStatus.DRAFT));

            mockMvc.perform(as(post(BASE, COURSE).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY),
                            "ROLE_PROFESSOR"))
                    .andExpect(status().isCreated())
                    .andExpect(header().doesNotExist("Location"))
                    .andExpect(jsonPath("$.chest_id").value(CHEST_ID))
                    .andExpect(jsonPath("$.coin_price").value(100))
                    .andExpect(jsonPath("$.status").value("DRAFT"));

            ArgumentCaptor<ChestRequestDto> request = ArgumentCaptor.forClass(ChestRequestDto.class);
            verify(accessGate).require(COURSE, USER, PROFESSOR_ROLES, CourseAccessLevel.WRITE);
            verify(manageService).create(eq(ORG_A), eq(COURSE), eq(USER), request.capture());
            assertThat(request.getValue().coinPrice()).isEqualTo(100);
            assertThat(request.getValue().prizes()).hasSize(1);
        }

        @Test
        void update_should_answer200_withTheBodyAndChest() throws Exception {
            when(manageService.update(eq(ORG_A), eq(COURSE), eq(CHEST_ID), any()))
                    .thenReturn(response(ChestStatus.DRAFT));

            mockMvc.perform(as(put(CHEST, COURSE, CHEST_ID).contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_EDIT), "ROLE_ADMIN"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(3));

            ArgumentCaptor<ChestRequestDto> request = ArgumentCaptor.forClass(ChestRequestDto.class);
            verify(accessGate).require(COURSE, USER, Set.of(UserRole.ADMIN), CourseAccessLevel.WRITE);
            verify(manageService).update(eq(ORG_A), eq(COURSE), eq(CHEST_ID), request.capture());
            assertThat(request.getValue().version()).isEqualTo(3L);
        }

        @Test
        void publish_should_answer200() throws Exception {
            when(manageService.publish(ORG_A, COURSE, CHEST_ID))
                    .thenReturn(response(ChestStatus.PUBLISHED));

            mockMvc.perform(as(post(CHEST + "/publish", COURSE, CHEST_ID), "ROLE_PROFESSOR"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PUBLISHED"));
        }

        @Test
        void deactivate_should_answer200() throws Exception {
            when(manageService.deactivate(ORG_A, COURSE, CHEST_ID))
                    .thenReturn(response(ChestStatus.DEACTIVATED));

            mockMvc.perform(as(post(CHEST + "/deactivate", COURSE, CHEST_ID), "ROLE_PROFESSOR"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("DEACTIVATED"));
        }

        @Test
        void discard_should_answer204_withoutBody() throws Exception {
            mockMvc.perform(as(delete(CHEST, COURSE, CHEST_ID), "ROLE_PROFESSOR"))
                    .andExpect(status().isNoContent())
                    .andExpect(content().string(""));

            verify(accessGate).require(COURSE, USER, PROFESSOR_ROLES, CourseAccessLevel.WRITE);
            verify(manageService).discard(ORG_A, COURSE, CHEST_ID);
        }

        @Test
        void detail_should_answer200() throws Exception {
            when(queryService.detail(ORG_A, COURSE, CHEST_ID))
                    .thenReturn(response(ChestStatus.PUBLISHED));

            mockMvc.perform(as(get(CHEST, COURSE, CHEST_ID), "ROLE_GESTOR"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.chest_id").value(CHEST_ID));

            verify(accessGate).require(COURSE, USER, Set.of(UserRole.GESTOR), CourseAccessLevel.READ);
        }

        @Test
        void list_should_useDefaultPaging_andAnswerAPage() throws Exception {
            when(queryService.list(ORG_A, COURSE, 0, 20, null, null)).thenReturn(PageResponseDto.from(
                    new PageImpl<>(List.of(response(ChestStatus.DRAFT)), PageRequest.of(0, 20), 1)));

            mockMvc.perform(as(get(BASE, COURSE), "ROLE_PROFESSOR"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].chest_id").value(CHEST_ID))
                    .andExpect(jsonPath("$.page.total_elements").value(1));
        }

        @Test
        void withoutPrincipal_should_passNoRoles_soTheGateDeniesIt() throws Exception {
            mockMvc.perform(delete(CHEST, COURSE, CHEST_ID).header(IdentityHeaders.USER_ID, USER))
                    .andExpect(status().isNoContent());

            verify(accessGate).require(COURSE, USER, Set.of(), CourseAccessLevel.WRITE);
            verify(manageService).discard(ORG_A, COURSE, CHEST_ID);
        }

        @Test
        void list_should_passPageSizeAndStatus() throws Exception {
            when(queryService.list(ORG_A, COURSE, 2, 5, "PUBLISHED", null)).thenReturn(PageResponseDto.from(
                    new PageImpl<>(List.of(), PageRequest.of(2, 5), 0)));

            mockMvc.perform(as(get(BASE, COURSE).param("page", "2").param("size", "5").param("status", "PUBLISHED"),
                            "ROLE_PROFESSOR"))
                    .andExpect(status().isOk());

            verify(accessGate).require(COURSE, USER, PROFESSOR_ROLES, CourseAccessLevel.READ);
            verify(queryService).list(ORG_A, COURSE, 2, 5, "PUBLISHED", null);
        }

        @Test
        void list_should_passTheSearchAsReceived_withStatus() throws Exception {
            when(queryService.list(ORG_A, COURSE, 0, 20, "DRAFT", " Práctica ")).thenReturn(PageResponseDto.from(
                    new PageImpl<>(List.of(), PageRequest.of(0, 20), 0)));

            mockMvc.perform(as(get(URI.create("/api/market/courses/" + COURSE
                            + "/chests?status=DRAFT&search=%20Pr%C3%A1ctica%20")), "ROLE_PROFESSOR"))
                    .andExpect(status().isOk());

            verify(accessGate).require(COURSE, USER, PROFESSOR_ROLES, CourseAccessLevel.READ);
            verify(queryService).list(ORG_A, COURSE, 0, 20, "DRAFT", " Práctica ");
        }

        @Test
        void list_should_passAnEmptySearch_asReceived() throws Exception {
            when(queryService.list(ORG_A, COURSE, 0, 20, null, "")).thenReturn(PageResponseDto.from(
                    new PageImpl<>(List.of(), PageRequest.of(0, 20), 0)));

            mockMvc.perform(as(get(BASE + "?search=", COURSE), "ROLE_PROFESSOR"))
                    .andExpect(status().isOk());

            verify(queryService).list(ORG_A, COURSE, 0, 20, null, "");
        }
    }

    @Nested
    @DisplayName("body")
    class Body {

        @Test
        void nullPrizes_should_be400_withoutCallingTheService() throws Exception {
            expectBadBody("""
                    {"name": "Cofre", "coin_price": 100, "prizes": null}""", "prizes");
        }

        @Test
        void halfPurchaseLimit_should_be400_withoutCallingTheService() throws Exception {
            expectBadBody("""
                    {"name": "Cofre", "coin_price": 100, "purchase_limit": {"max_per_student": 2},
                     "prizes": [{"reward_kind": "ITEM", "source_offer_id": 7}]}""", "purchaseLimit.period");
        }

        @Test
        void unknownProperty_should_be400_withoutCallingTheService() throws Exception {
            expectBadBody("""
                    {"name": "Cofre", "coin_price": 100, "publish": true,
                     "prizes": [{"reward_kind": "ITEM", "source_offer_id": 7}]}""", "publish");
        }

        @Test
        void nonExactInteger_should_be400_withoutCallingTheService() throws Exception {
            expectBadBody("""
                    {"name": "Cofre", "coin_price": 100.5,
                     "prizes": [{"reward_kind": "ITEM", "source_offer_id": 7}]}""", "coinPrice");
        }

        @Test
        void invalidEditBody_should_be400_withoutCallingTheService() throws Exception {
            mockMvc.perform(as(put(CHEST, COURSE, CHEST_ID).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\": \"Cofre\", \"coin_price\": 100, \"prizes\": null, \"version\": 1}"),
                            "ROLE_PROFESSOR"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(manageService);
        }

        @Test
        void missingUserId_should_be400_missingHeader() throws Exception {
            mockMvc.perform(post(BASE, COURSE).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY)
                            .principal(principal("ROLE_PROFESSOR")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value(ERRORS + "missing-header"))
                    .andExpect(jsonPath("$.errors[0].field").value(IdentityHeaders.USER_ID));

            verifyNoInteractions(manageService);
        }

        private void expectBadBody(String body, String field) throws Exception {
            mockMvc.perform(as(post(BASE, COURSE).contentType(MediaType.APPLICATION_JSON).content(body),
                            "ROLE_PROFESSOR"))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.errors[*].field").value(hasItem(field)));

            verifyNoInteractions(manageService);
        }
    }

    @Nested
    @DisplayName("authorization")
    class Authorization {

        @ParameterizedTest(name = "{0}")
        @MethodSource("ar.edu.utn.frc.tup.p4.controllers.CourseChestManageControllerTest#routes")
        void denial_should_answer403_withoutReachingTheService(String name,
                                                               Supplier<MockHttpServletRequestBuilder> request,
                                                               CourseAccessLevel level) throws Exception {
            doThrow(new ProfessorNotAssignedToCourseException("no")).when(accessGate)
                    .require(COURSE, USER, PROFESSOR_ROLES, level);

            mockMvc.perform(request.get())
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.type").value(ERRORS + "professor-not-assigned"));

            verifyNoInteractions(manageService, queryService);
        }

        @Test
        void invalidBody_should_be400_beforeAnyCursosCall() throws Exception {
            mockMvc.perform(as(post(BASE, COURSE).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\": \"Cofre\", \"coin_price\": 100, \"prizes\": null}"),
                            "ROLE_PROFESSOR"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(accessGate, manageService);
        }
    }

    @Nested
    @DisplayName("errors")
    class Errors {

        @ParameterizedTest(name = "{0}")
        @MethodSource("ar.edu.utn.frc.tup.p4.controllers.CourseChestManageControllerTest#serviceErrors")
        void serviceException_should_beProblemJson(String name, RuntimeException error, int status, String type)
                throws Exception {
            doThrow(error).when(manageService).publish(eq(ORG_A), anyString(), anyLong());

            mockMvc.perform(as(post(CHEST + "/publish", COURSE, CHEST_ID), "ROLE_PROFESSOR"))
                    .andExpect(status().is(status))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value(endsWith(type)));
        }

        @Test
        void stateConflictOnAField_should_carryTheFieldError() throws Exception {
            doThrow(new ChestStateConflictException(ChestStatus.PUBLISHED, "rarityWeights", "No se cambian los pesos."))
                    .when(manageService).update(eq(ORG_A), anyString(), anyLong(), any());

            mockMvc.perform(as(put(CHEST, COURSE, CHEST_ID).contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_EDIT), "ROLE_PROFESSOR"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.type").value(ERRORS + "chest-state-conflict"))
                    .andExpect(jsonPath("$.errors[0].field").value("rarityWeights"));
        }

        @Test
        void staleVersion_should_be409_withTheCurrentVersion() throws Exception {
            doThrow(new ChestVersionConflictException(4L, null))
                    .when(manageService).update(eq(ORG_A), anyString(), anyLong(), any());

            mockMvc.perform(as(put(CHEST, COURSE, CHEST_ID).contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_EDIT), "ROLE_PROFESSOR"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.type").value(ERRORS + "chest-version-conflict"))
                    .andExpect(jsonPath("$.params.currentVersion").value(4));
        }

        @Test
        void missingVersion_should_be400_onTheVersionField() throws Exception {
            doThrow(new ChestInvalidParametersException(List.of(FieldErrorApi.of("version", "Falta la versión.",
                    MarketErrorCode.VALIDATION_REQUIRED))))
                    .when(manageService).update(eq(ORG_A), anyString(), anyLong(), any());

            mockMvc.perform(as(put(CHEST, COURSE, CHEST_ID).contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_BODY), "ROLE_PROFESSOR"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value(ERRORS + "chest-invalid-parameters"))
                    .andExpect(jsonPath("$.errors[0].field").value("version"));
        }

        @Test
        void invalidListQuery_should_be400_onTheField() throws Exception {
            when(queryService.list(eq(ORG_A), eq(COURSE), anyInt(), anyInt(), isNull(), isNull()))
                    .thenThrow(new ChestInvalidParametersException(List.of(FieldErrorApi.of("size", "No válido.",
                            MarketErrorCode.VALIDATION_OUT_OF_RANGE))));

            mockMvc.perform(as(get(BASE, COURSE).param("size", "0"), "ROLE_PROFESSOR"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("size"));
        }

        @Test
        void tooLongSearch_should_be400_onTheSearchField() throws Exception {
            String search = "a".repeat(101);
            when(queryService.list(ORG_A, COURSE, 0, 20, null, search))
                    .thenThrow(new ChestInvalidParametersException(List.of(FieldErrorApi.of("search", "No válido.",
                            MarketErrorCode.VALIDATION_TOO_LONG))));

            mockMvc.perform(as(get(BASE, COURSE).param("search", search), "ROLE_PROFESSOR"))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(jsonPath("$.type").value(ERRORS + "chest-invalid-parameters"))
                    .andExpect(jsonPath("$.errors[0].field").value("search"))
                    .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_TOO_LONG"));
        }

        @Test
        void notFoundOnRead_should_be404() throws Exception {
            when(queryService.detail(eq(ORG_A), anyString(), anyLong()))
                    .thenThrow(new ChestNotFoundException(CHEST_ID, COURSE));

            mockMvc.perform(as(get(CHEST, COURSE, CHEST_ID), "ROLE_PROFESSOR"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.type").value(ERRORS + "chest-not-found"));
        }
    }

    static Stream<Arguments> routes() {
        Supplier<MockHttpServletRequestBuilder> create = () -> as(post(BASE, COURSE)
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY), "ROLE_PROFESSOR");
        Supplier<MockHttpServletRequestBuilder> update = () -> as(put(CHEST, COURSE, CHEST_ID)
                .contentType(MediaType.APPLICATION_JSON).content(VALID_EDIT), "ROLE_PROFESSOR");
        Supplier<MockHttpServletRequestBuilder> publish = () -> as(post(CHEST + "/publish", COURSE, CHEST_ID),
                "ROLE_PROFESSOR");
        Supplier<MockHttpServletRequestBuilder> deactivate = () -> as(post(CHEST + "/deactivate", COURSE, CHEST_ID),
                "ROLE_PROFESSOR");
        Supplier<MockHttpServletRequestBuilder> discard = () -> as(delete(CHEST, COURSE, CHEST_ID), "ROLE_PROFESSOR");
        Supplier<MockHttpServletRequestBuilder> detail = () -> as(get(CHEST, COURSE, CHEST_ID), "ROLE_PROFESSOR");
        Supplier<MockHttpServletRequestBuilder> list = () -> as(get(BASE, COURSE), "ROLE_PROFESSOR");
        return Stream.of(
                Arguments.of("create", create, CourseAccessLevel.WRITE),
                Arguments.of("update", update, CourseAccessLevel.WRITE),
                Arguments.of("publish", publish, CourseAccessLevel.WRITE),
                Arguments.of("deactivate", deactivate, CourseAccessLevel.WRITE),
                Arguments.of("discard", discard, CourseAccessLevel.WRITE),
                Arguments.of("detail", detail, CourseAccessLevel.READ),
                Arguments.of("list", list, CourseAccessLevel.READ));
    }

    static Stream<Arguments> serviceErrors() {
        return Stream.of(
                Arguments.of("not a professor of the course", new ProfessorNotAssignedToCourseException("no"),
                        403, "professor-not-assigned"),
                Arguments.of("read-only professor", new ProfessorReadOnlyException("solo lectura"), 403,
                        "professor-read-only"),
                Arguments.of("market disabled", new CourseMarketDisabledException(COURSE), 403,
                        "course-market-disabled"),
                Arguments.of("chest of another course or deleted", new ChestNotFoundException(CHEST_ID, COURSE), 404,
                        "chest-not-found"),
                Arguments.of("wrong state", new ChestStateConflictException(ChestStatus.PUBLISHED, null, "Ya publicado."),
                        409, "chest-state-conflict"),
                Arguments.of("nothing to draw", new ChestInvalidParametersException(List.of(FieldErrorApi.of("prizes",
                        "Nada para sortear.", MarketErrorCode.VALIDATION_REQUIRED))), 400, "chest-invalid-parameters"),
                Arguments.of("Cursos down", new CourseServiceUnavailableException(), 503, "course-service-unavailable"));
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String... roles) {
        return request.header(IdentityHeaders.USER_ID, USER).principal(principal(roles));
    }

    private static Authentication principal(String... roles) {
        return new UsernamePasswordAuthenticationToken(USER, "N/A",
                Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList());
    }

    private static ChestResponseDto response(ChestStatus status) {
        return ChestResponseDto.builder().chestId(CHEST_ID).courseId(COURSE).name("Cofre de bronce").coinPrice(100)
                .status(status).showProbabilities(true).prizes(List.of()).warnings(List.of()).version(3L).build();
    }
}
