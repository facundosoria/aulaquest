package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentSummaryResponse;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ContentCatalog;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU14 / HU60 - El borde HTTP de contenidos: composicion y listado propio del profesor.
 *
 * <p>La composicion y el catalogo estan mockeados: lo que se prueba aca es el contrato
 * HTTP, la seguridad por roles/identidad y los codigos de estado.</p>
 */
@SpringBootTest
class ContentControllerTest {

    private static final String PATH = "/api/theoretical-challenge/contents";
    private static final long FIRST = 7L;
    private static final long SECOND = 9L;
    private static final UUID CONTENT = UUID.fromString("c2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c6d");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private ContentComposer composer;

    @MockitoBean
    private ContentCatalog catalog;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void aTeacherComposesAContentAndGets201WithIdTotalAndCorrection() throws Exception {
        when(composer.compose(eq(TestOrganizations.PRIMARY), anyString(), any()))
                .thenReturn(new ComposedContentResponse(CONTENT, new BigDecimal("100.00"), CorrectionMode.IMMEDIATE, 100,
                        QuizMode.STANDARD, PresentationMode.CLASSIC, NavigationMode.FREE, LevelKind.WALKWAY));

        asTeacher(twoItems())
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith(PATH + "/" + CONTENT + "/teacher-view")))
                .andExpect(jsonPath("$.content_id").value(CONTENT.toString()))
                .andExpect(jsonPath("$.total_points").value(100.00))
                .andExpect(jsonPath("$.correction").value("IMMEDIATE"));
    }

    @Test
    void composingOnAnotherTeachersChallengeAnswers403WithTheReason() throws Exception {
        when(composer.compose(eq(TestOrganizations.PRIMARY), anyString(), any())).thenThrow(new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "el desafio es de otro profesor"));

        asTeacher(twoItems())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("el desafio es de otro profesor"));
    }

    @Test
    void theItemsReachTheComposerInTheOrderTheyWereSent() throws Exception {
        when(composer.compose(eq(TestOrganizations.PRIMARY), anyString(), any()))
                .thenReturn(new ComposedContentResponse(CONTENT, new BigDecimal("100.00"), CorrectionMode.IMMEDIATE, 100,
                        QuizMode.STANDARD, PresentationMode.CLASSIC, NavigationMode.FREE, LevelKind.WALKWAY));

        asTeacher(twoItems()).andExpect(status().isCreated());

        ArgumentCaptor<ComposeContentRequest> sent = ArgumentCaptor.forClass(ComposeContentRequest.class);
        verify(composer).compose(eq(TestOrganizations.PRIMARY), eq("b76ec63a-7200-57be-8d2b-3e8f7943ab96"), sent.capture());
        assertEquals(FIRST, sent.getValue().items().get(0).itemVersionId().longValue());
        assertEquals(2, sent.getValue().items().get(1).order());
        assertEquals(0, new BigDecimal("40.00").compareTo(sent.getValue().items().get(1).points()));
    }

    /**
     * El interceptor global del front pasa a snake_case las claves compuestas del
     * cuerpo: {@code item_version_id} tiene que llegar igual que {@code itemVersionId}.
     */
    @Test
    void theFrontSnakeCaseVersionIdIsAccepted() throws Exception {
        when(composer.compose(eq(TestOrganizations.PRIMARY), anyString(), any()))
                .thenReturn(new ComposedContentResponse(CONTENT, new BigDecimal("100.00"), CorrectionMode.IMMEDIATE, 100,
                        QuizMode.STANDARD, PresentationMode.CLASSIC, NavigationMode.FREE, LevelKind.WALKWAY));

        asTeacher("""
                {"challenge_id": "8f14e45f-ceea-467a-9a36-dedd4b3b7e11", "items": [{"item_version_id": %s, "order": 1, "points": 100.00}]}
                """.formatted(FIRST)).andExpect(status().isCreated());

        ArgumentCaptor<ComposeContentRequest> sent = ArgumentCaptor.forClass(ComposeContentRequest.class);
        verify(composer).compose(eq(TestOrganizations.PRIMARY), eq("b76ec63a-7200-57be-8d2b-3e8f7943ab96"), sent.capture());
        assertEquals(FIRST, sent.getValue().items().get(0).itemVersionId().longValue());
        assertEquals(UUID.fromString("8f14e45f-ceea-467a-9a36-dedd4b3b7e11"), sent.getValue().challengeId());
    }

    /**
     * HU71: la escala de nota llega al composer tal como se envio, tambien con la clave
     * snake_case que manda el interceptor del front. Un {@code null} explicito o una clave
     * desconocida la dejan en {@code null}, y el composer aplica la escala por defecto.
     *
     * @param key      la clave JSON de la escala
     * @param raw      el valor JSON enviado
     * @param expected lo que tiene que recibir el composer
     */
    @ParameterizedTest(name = "\"{0}\": {1}")
    @CsvSource({"grade_scale, 10, 10", "grade_scale, 100, 100", "grade_scale, null, ",
        "gradeScale, 10, ", "notSent, 10, "})
    void theGradeScaleReachesTheComposer(final String key, final String raw, final Integer expected)
            throws Exception {
        when(composer.compose(eq(TestOrganizations.PRIMARY), anyString(), any()))
                .thenReturn(new ComposedContentResponse(CONTENT, new BigDecimal("100.00"), CorrectionMode.IMMEDIATE, 100,
                        QuizMode.STANDARD, PresentationMode.CLASSIC, NavigationMode.FREE, LevelKind.WALKWAY));

        asTeacher("""
                {"challenge_id": "8f14e45f-ceea-467a-9a36-dedd4b3b7e11", "%s": %s, "items": [
                  {"item_version_id": %s, "order": 1, "points": 100.00}]}
                """.formatted(key, raw, FIRST)).andExpect(status().isCreated());

        ArgumentCaptor<ComposeContentRequest> sent = ArgumentCaptor.forClass(ComposeContentRequest.class);
        verify(composer).compose(eq(TestOrganizations.PRIMARY), eq("b76ec63a-7200-57be-8d2b-3e8f7943ab96"), sent.capture());
        assertEquals(expected, sent.getValue().gradeScale());
    }

    /**
     * CI-73 / escenario 4: el cliente declara IMMEDIATE y la respuesta dice lo que
     * calculo el servicio. El pedido no tiene donde guardar el valor del cliente.
     */
    @Test
    void ci73TheCorrectionSentByTheClientIsIgnored() throws Exception {
        when(composer.compose(eq(TestOrganizations.PRIMARY), anyString(), any()))
                .thenReturn(new ComposedContentResponse(CONTENT, new BigDecimal("100.00"), CorrectionMode.DEFERRED, 100,
                        QuizMode.STANDARD, PresentationMode.CLASSIC, NavigationMode.FREE, LevelKind.WALKWAY));

        asTeacher("""
                {"challenge_id": "8f14e45f-ceea-467a-9a36-dedd4b3b7e11", "correction": "IMMEDIATE", "items": [
                  {"item_version_id": %s, "order": 1, "points": 60.00}]}
                """.formatted(FIRST))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.correction").value("DEFERRED"));
    }

    @Test
    void anEmptyContentIsRejected() throws Exception {
        asTeacher("{\"items\": []}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString("al menos una pregunta")));
        verify(composer, never()).compose(eq(TestOrganizations.PRIMARY), anyString(), any());
    }

    @Test
    void theMessageSaysWhichFieldIsWrong() throws Exception {
        asTeacher("""
                {"challenge_id": "8f14e45f-ceea-467a-9a36-dedd4b3b7e11", "items": [{"item_version_id": %s, "order": 1, "points": 0}]}
                """.formatted(FIRST))
                .andExpect(status().isBadRequest())
                // El nombre del JSON, no el de Java (points): es el que mando el cliente.
                .andExpect(jsonPath("$.message", containsString("items[0].points")))
                .andExpect(jsonPath("$.message", containsString("el puntaje tiene que ser mayor a 0")));
    }

    /** HU64: sin el desafio del motor no hay alta. */
    @Test
    void aContentWithoutChallengeIdIsRejected() throws Exception {
        asTeacher("""
                {"items": [{"item_version_id": %s, "order": 1, "points": 100.00}]}
                """.formatted(FIRST))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("falta el challenge_id del desafio")));
    }

    /** HU67 escenario 2: la ruta vieja en castellano ya no existe. */
    @Test
    void theOldSpanishRouteIsGone() throws Exception {
        mockMvc.perform(get("/api/theoretical-challenge/contenidos")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96").header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isNotFound());
    }

    @Test
    void anItemWithoutVersionIsRejected() throws Exception {
        asTeacher("{\"items\": [{\"order\": 1, \"points\": 10}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("falta el item_version_id")));
    }

    @Test
    void twoItemsInTheSamePositionAreRejected() throws Exception {
        asTeacher("""
                {"challenge_id": "8f14e45f-ceea-467a-9a36-dedd4b3b7e11", "items": [{"item_version_id": %s, "order": 1, "points": 60.00},
                           {"item_version_id": %s, "order": 1, "points": 40.00}]}
                """.formatted(FIRST, SECOND))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("mismo orden")));
    }

    @Test
    void theSameItemTwiceIsRejected() throws Exception {
        asTeacher("""
                {"challenge_id": "8f14e45f-ceea-467a-9a36-dedd4b3b7e11", "items": [{"item_version_id": %s, "order": 1, "points": 60.00},
                           {"item_version_id": %s, "order": 2, "points": 40.00}]}
                """.formatted(FIRST, FIRST))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("dos veces")));
    }

    @Test
    void aMalformedIdIsABadRequestAndDoesNotLeakJacksonDetails() throws Exception {
        asTeacher("{\"items\": [{\"item_version_id\": \"no-es-un-numero\", \"order\": 1, \"points\": 10}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", not(containsString("java."))));
    }

    @Test
    void withoutIdentityItIs401() throws Exception {
        this.mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(twoItems()))
                .andExpect(status().isUnauthorized());
        verify(composer, never()).compose(eq(TestOrganizations.PRIMARY), anyString(), any());
    }

    @Test
    void aStudentCannotCompose() throws Exception {
        this.mockMvc.perform(post(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(twoItems()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        verify(composer, never()).compose(eq(TestOrganizations.PRIMARY), anyString(), any());
    }

    /**
     * Un servicio no compone contenidos aunque diga tener el rol: el profesor es
     * siempre una persona, y su id es el dueno del banco.
     */
    @Test
    void aServiceCannotComposeEvenClaimingTheTeacherRole() throws Exception {
        this.mockMvc.perform(post(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "motor-desafios")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(twoItems()))
                .andExpect(status().isForbidden());
        verify(composer, never()).compose(eq(TestOrganizations.PRIMARY), anyString(), any());
    }

    private ResultActions asTeacher(final String body) throws Exception {
        return this.mockMvc.perform(post(PATH)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private static String twoItems() {
        return """
                {"challenge_id": "8f14e45f-ceea-467a-9a36-dedd4b3b7e11", "items": [{"item_version_id": %s, "order": 1, "points": 60.00},
                           {"item_version_id": %s, "order": 2, "points": 40.00}]}
                """.formatted(FIRST, SECOND);
    }

    @Test
    void aTeacherListsOwnContentsAndGets200WithPage() throws Exception {
        final ContentSummaryResponse item = new ContentSummaryResponse(
                CONTENT, new BigDecimal("100.00"), CorrectionMode.IMMEDIATE, 3L, Instant.now(), 10,
                QuizMode.STANDARD, PresentationMode.CLASSIC, NavigationMode.FREE, LevelKind.WALKWAY, false);
        final ContentPageResponse pageResponse = new ContentPageResponse(List.of(item), 0, 20, 1L, 1);

        when(catalog.listCourse(eq(TestOrganizations.PRIMARY), eq("b76ec63a-7200-57be-8d2b-3e8f7943ab96"), eq(null), eq(0), eq(20))).thenReturn(pageResponse);

        this.mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.total_pages").value(1))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].content_id").value(CONTENT.toString()))
                .andExpect(jsonPath("$.items[0].total_points").value(100.00))
                .andExpect(jsonPath("$.items[0].correction").value("IMMEDIATE"))
                .andExpect(jsonPath("$.items[0].item_count").value(3));
    }

    @Test
    void customPaginationParametersAreForwardedToCatalog() throws Exception {
        final ContentPageResponse emptyPage = new ContentPageResponse(List.of(), 2, 5, 0L, 0);
        when(catalog.listCourse(eq(TestOrganizations.PRIMARY), eq("b76ec63a-7200-57be-8d2b-3e8f7943ab96"), eq(null), eq(2), eq(5))).thenReturn(emptyPage);

        this.mockMvc.perform(get(PATH)
                        .param("page", "2")
                        .param("size", "5")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(5));

        verify(catalog).listCourse(eq(TestOrganizations.PRIMARY), eq("b76ec63a-7200-57be-8d2b-3e8f7943ab96"), eq(null), eq(2), eq(5));
    }

    @Test
    void withoutIdentityListingContentsIs401() throws Exception {
        this.mockMvc.perform(get(PATH))
                .andExpect(status().isUnauthorized());
        verify(catalog, never()).listOwn(eq(TestOrganizations.PRIMARY), anyString(), anyInt(), anyInt());
    }

    @Test
    void aStudentCannotListContents() throws Exception {
        this.mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        verify(catalog, never()).listOwn(eq(TestOrganizations.PRIMARY), anyString(), anyInt(), anyInt());
    }

    @Test
    void aServiceCannotListContentsEvenWithProfessorRole() throws Exception {
        this.mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "motor-desafios")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isForbidden());
        verify(catalog, never()).listOwn(eq(TestOrganizations.PRIMARY), anyString(), anyInt(), anyInt());
    }

    @Test
    void invalidPaginationReturns400() throws Exception {
        when(catalog.listCourse(eq(TestOrganizations.PRIMARY), eq("b76ec63a-7200-57be-8d2b-3e8f7943ab96"), eq(null), eq(-1), eq(20)))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "la pagina no puede ser negativa"));

        this.mockMvc.perform(get(PATH)
                        .param("page", "-1")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString("pagina no puede ser negativa")));
    }
}
