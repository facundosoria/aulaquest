package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifica la linea de log por request y, sobre todo, que el contenido del body
 * no termine en el log.
 *
 * <p>Esto ultimo no se puede comprobar leyendo el filtro: el filtro solo
 * garantiza que ese filtro no loguea el body. El body se escapa por otros lados
 * -- Hibernate con show-sql, el binding de parametros en TRACE, un log.debug de
 * alguien. Por eso el test sube TODO a DEBUG y revisa la output completa, no la
 * del filtro.</p>
 *
 * <p>Lo que hay adentro del body no es un detalle: son las respuestas de los
 * alumnos a una evaluacion.</p>
 *
 * <p>El MockMvc viene inyectado y NO armado a mano con
 * {@code addFilters(new RequestLogFilter())}. La diferencia importa: asi
 * arriba, los filtros son los que registro la aplicacion de verdad, y si
 * alguien borra el {@code FilterRegistrationBean} de {@code FiltersConfig}
 * estos tests se ponen rojos. Armandolo a mano seguian verdes mientras
 * produccion dejaba de loguear.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class RequestLogFilterTest {

    private static final String BODY_MARKER = "RESPUESTA-SECRETA-DEL-ALUMNO-9137";
    private static final String TOKEN_MARKER = "TOKEN-QUE-NO-DEBE-APARECER-4471";
    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String HARMLESS_BODY = "{\"respuesta\":\"hola\"}";

    @Autowired
    private MockMvc mockMvc;
    private ListAppender<ILoggingEvent> captured;
    private ch.qos.logback.classic.Logger root;
    private Level originalLevel;

    @BeforeEach
    void setUp() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        this.root = context.getLogger(ch.qos.logback.classic.Logger.ROOT_LOGGER_NAME);
        this.originalLevel = this.root.getLevel();
        this.captured = new ListAppender<>();
        this.captured.setContext(context);
        this.captured.start();
        this.root.addAppender(this.captured);
        this.root.setLevel(Level.DEBUG);
    }

    @AfterEach
    void tearDown() {
        this.root.setLevel(this.originalLevel);
        this.root.detachAppender(this.captured);
        this.captured.stop();
    }

    @Test
    void theBodyNeverAppearsInAnyLogNotEvenAtDebug() throws Exception {
        this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42")
                        .header("Authorization", "Bearer " + TOKEN_MARKER)
                        .content("{\"respuesta\":\"" + BODY_MARKER + "\"}"))
                .andExpect(status().isOk());

        String output = wholeLog();
        assertFalse(output.contains(BODY_MARKER),
                "El contenido del body aparecio en el log: " + output);
        assertFalse(output.contains(TOKEN_MARKER),
                "El token del header Authorization aparecio en el log: " + output);
    }

    @Test
    void leavesASingleLinePerRequest() throws Exception {
        this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42")
                        .content(HARMLESS_BODY))
                .andExpect(status().isOk());

        List<ILoggingEvent> fromTheFilter = this.captured.list.stream()
                .filter(e -> e.getLoggerName().equals(RequestLogFilter.class.getName()))
                .collect(Collectors.toList());

        assertEquals(1, fromTheFilter.size(), "Se esperaba una linea por request, hubo " + fromTheFilter.size());
        assertTrue(fromTheFilter.get(0).getFormattedMessage().contains("POST /test-log -> 200"),
                "La linea no dice que paso: " + fromTheFilter.get(0).getFormattedMessage());
    }

    @Test
    void theLineCarriesTheCorrelationInTheMdc() throws Exception {
        this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42")
                        .header(IdentityHeaders.REQUEST_ID, "pedido-123")
                        .header("traceparent", TRACEPARENT)
                        .content(HARMLESS_BODY))
                .andExpect(status().isOk());

        ILoggingEvent line = filterLine();
        assertEquals("pedido-123", line.getMDCPropertyMap().get(RequestLogFilter.MDC_REQUEST_ID));
        assertEquals(TRACE_ID, line.getMDCPropertyMap().get(RequestLogFilter.MDC_TRACE_ID));
    }

    @Test
    void aMissingRequestIdIsGeneratedAndReturnedInTheResponse() throws Exception {
        String returned = this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42")
                        .content(HARMLESS_BODY))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(IdentityHeaders.REQUEST_ID);

        assertNotNull(returned, "No se devolvio X-Request-Id");
        assertEquals(returned, filterLine().getMDCPropertyMap().get(RequestLogFilter.MDC_REQUEST_ID));
    }

    @Test
    void aMalformedTraceparentStartsANewTraceInsteadOfBreakingTheRequest() throws Exception {
        this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42")
                        .header("traceparent", "esto-no-es-un-traceparent")
                        .content(HARMLESS_BODY))
                .andExpect(status().isOk());

        String traceId = filterLine().getMDCPropertyMap().get(RequestLogFilter.MDC_TRACE_ID);
        assertNotNull(traceId, "La linea quedo sin traza");
        assertTrue(traceId.matches("[0-9a-f]{32}"), "traceId armado a partir de basura: " + traceId);
    }

    @Test
    void aRequestIdOutsideTheContractFormatIsReplaced() throws Exception {
        // Un X-Request-Id libre termina textual en cada linea de log: con
        // caracteres de control adentro alcanza para fabricar lineas falsas.
        String forged = "abc;INFO falso";
        String returned = this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42")
                        .header(IdentityHeaders.REQUEST_ID, forged)
                        .content(HARMLESS_BODY))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(IdentityHeaders.REQUEST_ID);

        assertNotNull(returned);
        assertFalse(forged.equals(returned), "Se acepto un X-Request-Id fuera de formato");
        assertTrue(RequestLogFilter.VALID_REQUEST_ID.matcher(returned).matches(),
                "El generado no cumple el formato: " + returned);
    }

    /**
     * HU23: un id valido para el gateway se conserva tal cual, en el log y en la respuesta. Si se
     * reemplazara, la llamada a otro servicio saldria con otro numero y se cortaria la correlacion.
     *
     * @param received un X-Request-Id que el gateway acepta
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("idsTheGatewayAccepts")
    @DisplayName("HU23: un X-Request-Id que acepta el gateway (con ':' o de hasta 128) se conserva")
    void aRequestIdTheGatewayAcceptsIsKept(final String received) throws Exception {
        String returned = this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42")
                        .header(IdentityHeaders.REQUEST_ID, received)
                        .content(HARMLESS_BODY))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(IdentityHeaders.REQUEST_ID);

        assertEquals(received, returned);
        assertEquals(received, filterLine().getMDCPropertyMap().get(RequestLogFilter.MDC_REQUEST_ID));
    }

    /**
     * HU23: lo que el gateway no aceptaria se reemplaza por un id nuevo: muy largo, con espacios o
     * con caracteres de control.
     *
     * @param received un X-Request-Id fuera del formato del gateway
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("idsOutsideTheGatewayFormat")
    @DisplayName("HU23: un X-Request-Id fuera del formato del gateway se reemplaza")
    void aRequestIdOutsideTheGatewayFormatIsReplaced(final String received) throws Exception {
        String returned = this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42")
                        .header(IdentityHeaders.REQUEST_ID, received)
                        .content(HARMLESS_BODY))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(IdentityHeaders.REQUEST_ID);

        assertFalse(received.equals(returned), "Se acepto un X-Request-Id fuera de formato");
        assertTrue(RequestLogFilter.VALID_REQUEST_ID.matcher(returned).matches(),
                "El generado no cumple el formato: " + returned);
    }

    static Stream<String> idsTheGatewayAccepts() {
        return Stream.of("svc:llm-service:7f3a", "a.b_c-d:e", "x".repeat(128), "x".repeat(65));
    }

    static Stream<String> idsOutsideTheGatewayFormat() {
        return Stream.of("x".repeat(129), "dos palabras", "tab\tadentro", "barra/no", "");
    }

    @Test
    void anIdentityOutsideTheFormatIsNotLoggedVerbatim() throws Exception {
        // Detras del gateway nunca llega, pero si alguien alcanza el micro puede
        // escribir los headers de identidad a mano (CI-77).
        String forged = "42 INFO usuario=admin " + "x".repeat(80);
        this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, forged)
                        .content(HARMLESS_BODY))
                .andExpect(status().isOk());

        String line = filterLine().getFormattedMessage();
        assertFalse(line.contains("usuario=admin"), "El id fuera de formato aparecio textual: " + line);
        assertTrue(line.contains("principal=user:invalido"), "No se marco el id invalido: " + line);
    }

    @Test
    void anIdentityWithSurroundingSpacesIsLoggedLikeTheSecurityFilterReadsIt() throws Exception {
        // GatewayIdentityFilter recorta el tipo y el id: el log tiene que decir lo mismo.
        this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, " user ")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, " 42 ")
                        .content(HARMLESS_BODY))
                .andExpect(status().isOk());

        String line = filterLine().getFormattedMessage();
        assertTrue(line.contains("principal=user:42"), "El tipo o el id recortado no se reconocio: " + line);
    }

    @Test
    void aServiceIdentityIsLoggedAsService() throws Exception {
        this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, "gateway-1")
                        .content(HARMLESS_BODY))
                .andExpect(status().isOk());

        assertTrue(filterLine().getFormattedMessage().contains("principal=service:gateway-1"),
                "No se logueo la identidad de servicio: " + filterLine().getFormattedMessage());
    }

    @Test
    void aServiceWithoutIdIsRejectedButStillLoggedWithoutId() throws Exception {
        // La seguridad rechaza un servicio sin id (401), pero el filtro igual deja su
        // linea con la identidad reclamada (CI-77): loguea a todos, tambien a los rechazados.
        this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .content(HARMLESS_BODY))
                .andExpect(status().isUnauthorized());

        assertTrue(filterLine().getFormattedMessage().contains("principal=service:sin-id"),
                "No se marco el servicio sin id: " + filterLine().getFormattedMessage());
    }

    @Test
    void anUnknownPrincipalTypeIsRejectedButLoggedAsInvalidType() throws Exception {
        this.mockMvc.perform(post("/test-log")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "robot")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42")
                        .content(HARMLESS_BODY))
                .andExpect(status().isUnauthorized());

        assertTrue(filterLine().getFormattedMessage().contains("principal=tipo-invalido"),
                "No se marco el tipo de principal invalido: " + filterLine().getFormattedMessage());
    }

    private ILoggingEvent filterLine() {
        return this.captured.list.stream()
                .filter(e -> e.getLoggerName().equals(RequestLogFilter.class.getName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("El filtro no dejo ninguna linea"));
    }

    private String wholeLog() {
        return this.captured.list.stream()
                .map(e -> e.getFormattedMessage() + " " + e.getMDCPropertyMap())
                .collect(Collectors.joining("\n"));
    }

    @TestConfiguration
    static class FakeEndpoint {

        @Bean
        LogController logController() {
            return new LogController();
        }
    }

    @RestController
    static class LogController {

        @PostMapping("/test-log")
        String receive(@RequestBody final String body) {
            return "ok";
        }
    }
}
