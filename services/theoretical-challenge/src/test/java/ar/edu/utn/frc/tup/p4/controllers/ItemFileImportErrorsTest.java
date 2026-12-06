package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.unit.DataSize;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.UUID;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;

/**
 * HU93 (spike) - El tope del multipart lo aplica el resolver de Spring antes de llegar al controller, y MockMvc
 * no lo reproduce. Como el {@code @RestControllerAdvice} atiende la excepcion venga de donde venga, se la hace
 * lanzar al servicio para probar que el handler la convierte en el 400 del archivo.
 */
@SpringBootTest
class ItemFileImportErrorsTest {

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    /** HU111: el curso del banco en el que se cargan las preguntas del test. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");
    private static final String URL = "/api/theoretical-challenge/items/imports";

    /** El tope del multipart por defecto (2 MB, el corte del nginx de borde), en bytes. */
    private static final long MULTIPART_MAX = 2L * 1024 * 1024;

    /** El {@code client_max_body_size} de las rutas /api/ del nginx de borde (SkillHub, local-front-through-tailscale-mesh). */
    private static final long EDGE_MAX = 2L * 1024 * 1024;

    @Autowired
    private WebApplicationContext context;

    @Value("${app.import.max-bytes}")
    private long maxBytes;

    @Value("${spring.servlet.multipart.max-request-size}")
    private DataSize multipartMax;

    @MockitoBean
    private ItemFileImportService service;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("HU93: pasar el tope del multipart es un 400 del archivo, no un 500 del servicio")
    void exceedingTheMultipartLimitIsABadRequest() throws Exception {
        when(service.importFile(eq(TestOrganizations.PRIMARY), anyString(), any(byte[].class), anyString(), any(UUID.class), any()))
                .thenThrow(new MaxUploadSizeExceededException(MULTIPART_MAX));

        mvc.perform(asTeacher(upload()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.errors[0].field").value("file"))
                .andExpect(jsonPath("$.errors[0].params.rule").value("item_import.file.too_large"))
                .andExpect(jsonPath("$.errors[0].params.maxBytes").value(MULTIPART_MAX))
                .andExpect(jsonPath("$.message").value("file: item_import.file.too_large"))
                .andExpect(jsonPath("$.message", not(containsString("Maximum upload size"))));
    }

    /**
     * HU90 (H-22): un multipart que no se puede partir (boundary roto o ausente) lo rechaza el resolver con
     * {@link MultipartException}. MockMvc no parsea el cuerpo crudo, asi que se simula igual que el tope de arriba.
     *
     * @throws Exception si falla el pedido
     */
    @Test
    @DisplayName("HU90-CA3 (H-22): un multipart roto es un 400 del archivo, no un 500 del servicio")
    void hu90Ca3AMalformedMultipartIsABadRequest() throws Exception {
        when(service.importFile(eq(TestOrganizations.PRIMARY), anyString(), any(byte[].class), anyString(), any(UUID.class), any()))
                .thenThrow(new MultipartException("Failed to parse multipart servlet request"));

        mvc.perform(asTeacher(upload()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("file: item_import.file.malformed"))
                .andExpect(jsonPath("$.message", not(containsString("Failed to parse"))));
    }

    @Test
    @DisplayName("HU93: el tope propio queda por debajo del multipart, y el multipart no pasa el corte del nginx de borde")
    void theOwnLimitIsBelowTheMultipartAndTheEdgeLimit() {
        // Si el tope propio alcanzara al multipart o al nginx, el profesor veria su error y no el 400 con motivo.
        assertThat(maxBytes).isLessThan(multipartMax.toBytes());
        assertThat(multipartMax.toBytes()).isLessThanOrEqualTo(EDGE_MAX);
    }

    @Test
    @DisplayName("HU107-CA1 · un archivo que no se puede leer es un 500 generico y no llega al servicio")
    void anUnreadableFileIsAnInternalErrorAndNeverReachesTheService() throws Exception {
        final MockMultipartFile unreadable = new MockMultipartFile(ItemFileImportService.FILE_FIELD, "preguntas.csv",
                "text/csv", new byte[0]) {
            @Override
            public byte[] getBytes() throws IOException {
                throw new IOException("disco roto");
            }
        };

        mvc.perform(asTeacher(multipart(URL).file(unreadable)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message", not(containsString("disco roto"))));

        verifyNoInteractions(service);
    }

    private static MockMultipartHttpServletRequestBuilder upload() {
        return multipart(URL).file(new MockMultipartFile(ItemFileImportService.FILE_FIELD, "preguntas.csv", "text/csv",
                "type,statement,correct_value\nTRUE_FALSE,Uno,true\n".getBytes(StandardCharsets.UTF_8)));
    }

    private static MockMultipartHttpServletRequestBuilder asTeacher(final MockMultipartHttpServletRequestBuilder request) {
        return (MockMultipartHttpServletRequestBuilder) request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "395c867e-ed69-534b-8e9e-c8d9763a85c9")
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
