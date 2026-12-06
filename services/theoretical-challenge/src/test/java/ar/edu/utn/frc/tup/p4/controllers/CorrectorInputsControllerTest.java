package ar.edu.utn.frc.tup.p4.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.dtos.corrections.KeyTermDto;
import ar.edu.utn.frc.tup.p4.dtos.corrections.KeyTermsResponse;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.KeyTermsService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * llm 4.109.0 - Las rutas de los terminos clave del profesor: el contrato del cuerpo, los permisos y los codigos. La logica esta en {@code KeyTermsServiceTest}.
 */
@SpringBootTest
class CorrectorInputsControllerTest {

    private static final String TEACHER = "b76ec63a-7200-57be-8d2b-3e8f7943ab96";
    private static final UUID CORRECTION = UUID.fromString("5b1f0c2e-8d4a-4f6b-9c3e-2a7d1e0b4c58");
    private static final String KEY_TERMS = "/api/theoretical-challenge/corrections/" + CORRECTION + "/key-terms";
    private static final String PROFESSOR = "PROFESSOR";
    private static final String FIRST_ERROR_FIELD = "$.errors[0].field";

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private KeyTermsService keyTerms;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private ResultActions as(final String role, final MockHttpServletRequestBuilder request, final String body)
            throws Exception {
        final MockHttpServletRequestBuilder withIdentity = request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, role);
        return mockMvc.perform(body == null ? withIdentity
                : withIdentity.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    @DisplayName("llm 4.109.0 - el profesor lee los terminos de la pregunta de una correccion")
    void aTeacherReadsTheKeyTerms() throws Exception {
        when(keyTerms.read(TEACHER, CORRECTION)).thenReturn(new KeyTermsResponse(7L,
                List.of(new KeyTermDto("sube", List.of("aumenta"))), 2, 0));

        as(PROFESSOR, get(KEY_TERMS), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_item_id").value(7))
                .andExpect(jsonPath("$.key_terms[0].term").value("sube"))
                .andExpect(jsonPath("$.key_terms[0].synonyms[0]").value("aumenta"))
                .andExpect(jsonPath("$.revision").value(2));
    }

    @Test
    @DisplayName("llm 4.109.0 - el profesor reemplaza los terminos y ve cuantas respuestas se vuelven a pedir")
    void aTeacherReplacesTheKeyTerms() throws Exception {
        final List<KeyTermDto> terms = List.of(new KeyTermDto("sube", List.of("aumenta")),
                new KeyTermDto("valor puntual", null));
        when(keyTerms.replace(TEACHER, CORRECTION, terms)).thenReturn(new KeyTermsResponse(7L, terms, 3, 4));

        as(PROFESSOR, put(KEY_TERMS), "{\"key_terms\":[{\"term\":\"sube\",\"synonyms\":[\"aumenta\"]},"
                + "{\"term\":\"valor puntual\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key_terms[1].synonyms").isEmpty())
                .andExpect(jsonPath("$.requested").value(4));
        verify(keyTerms).replace(TEACHER, CORRECTION, terms);
    }

    @Test
    @DisplayName("llm 4.109.0 - una lista vacia vuelve a los terminos del Tema 07")
    void anEmptyListGoesBackToTheAutomaticTerms() throws Exception {
        when(keyTerms.replace(TEACHER, CORRECTION, List.of())).thenReturn(new KeyTermsResponse(7L, List.of(), 1, 0));

        as(PROFESSOR, put(KEY_TERMS), "{\"key_terms\":[]}").andExpect(status().isOk());
        verify(keyTerms).replace(TEACHER, CORRECTION, List.of());
    }

    @Test
    @DisplayName("llm 4.109.0 - sin key_terms, un termino vacio o demasiado largo da 400 y no se guarda nada")
    void anInvalidListIsABadRequest() throws Exception {
        as(PROFESSOR, put(KEY_TERMS), "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath(FIRST_ERROR_FIELD).value("key_terms"));
        as(PROFESSOR, put(KEY_TERMS), "{\"key_terms\":[{\"term\":\"  \"}]}").andExpect(status().isBadRequest());
        as(PROFESSOR, put(KEY_TERMS), "{\"key_terms\":[{\"term\":\"" + "a".repeat(KeyTermDto.MAX_LENGTH + 1)
                + "\"}]}").andExpect(status().isBadRequest());
        as(PROFESSOR, put(KEY_TERMS), "{\"key_terms\":[{\"term\":\"sube\",\"synonyms\":[\"\"]}]}")
                .andExpect(status().isBadRequest());
        verify(keyTerms, never()).replace(anyString(), any(), any());
    }

    @Test
    @DisplayName("llm 4.109.0 - un alumno no puede cambiar los terminos: 403 y no se guarda nada")
    void aStudentCannotReplaceTheKeyTerms() throws Exception {
        as("STUDENT", put(KEY_TERMS), "{\"key_terms\":[]}").andExpect(status().isForbidden());
        verify(keyTerms, never()).replace(anyString(), any(), any());
    }

    @Test
    @DisplayName("llm 4.109.0 - una pregunta que no es abierta da 422 y una correccion ajena 404")
    void theServiceErrorsKeepTheirStatus() throws Exception {
        when(keyTerms.read(TEACHER, CORRECTION))
                .thenThrow(new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "no es abierta"));
        when(keyTerms.replace(eq(TEACHER), eq(CORRECTION), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe"));

        as(PROFESSOR, get(KEY_TERMS), null).andExpect(status().isUnprocessableContent());
        as(PROFESSOR, put(KEY_TERMS), "{\"key_terms\":[]}").andExpect(status().isNotFound());
    }
}
