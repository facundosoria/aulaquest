package ar.edu.utn.frc.tup.p4.exceptions;

import jakarta.validation.Valid;

import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The global advice answers the common body and yields to the scoped advices. */
class GlobalExceptionHandlerTest {

    private static final String TYPE_PREFIX = "https://tpi.utn.frc/errors/";

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private final MockMvc mvc = standalone();

    private static MockMvc standalone() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        // The global advice is listed first on purpose: the order of the advices decides, not the list.
        return MockMvcBuilders.standaloneSetup(new FixtureController(), new ScopedFixtureController())
                .setControllerAdvice(new GlobalExceptionHandler(), new FixtureAdvice())
                .setValidator(validator).build();
    }

    @Test
    void answersAnUnexpectedExceptionWithAFixedDetail() throws Exception {
        mvc.perform(get("/fixture/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.type").value(TYPE_PREFIX + "unexpected-error"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
                .andExpect(jsonPath("$.instance").value("/fixture/boom"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred."));
    }

    @Test
    void neverShowsTheMessageOfTheException() throws Exception {
        String body = mvc.perform(get("/fixture/boom")).andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("jdbc:secret");
    }

    @Test
    void keepsTheStatusOfAResponseStatusException() throws Exception {
        mvc.perform(get("/fixture/teapot"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value("The request is not valid."));
    }

    @Test
    void listsTheSupportedMethodsOfAWrongMethodAndKeepsAllow() throws Exception {
        mvc.perform(delete("/fixture/boom"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "GET"))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.params.method").value("DELETE"))
                .andExpect(jsonPath("$.params.allowed[0]").value("GET"));
    }

    @Test
    void answersAnUnsupportedMediaType() throws Exception {
        mvc.perform(post("/fixture/body").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void answersAnUnacceptableRepresentation() throws Exception {
        mvc.perform(get("/fixture/ok").accept(MediaType.IMAGE_PNG))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.code").value("NOT_ACCEPTABLE"));
    }

    @Test
    void answersAMistypedAndAMissingParameterWithTheParameterName() throws Exception {
        mvc.perform(get("/fixture/number").param("value", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.params.parameter").value("value"));
        mvc.perform(get("/fixture/number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.params.parameter").value("value"));
    }

    @Test
    void listsTheInvalidFieldsOfABodyAndAnUnreadableBodyIsABadRequest() throws Exception {
        mvc.perform(post("/fixture/body").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
        mvc.perform(post("/fixture/body").contentType(MediaType.APPLICATION_JSON).content("{broken"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.detail").value("The request body is not readable."));
    }

    @Test
    void answersAMissingRouteAsNotFound() {
        ResponseEntity<?> response = handler.routeNotFound(new NoResourceFoundException(
                org.springframework.http.HttpMethod.GET, "/nope", "nope"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(((ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi) response.getBody()).getCode())
                .isEqualTo("ROUTE_NOT_FOUND");
        assertThat(((ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi) response.getBody()).getType())
                .isEqualTo(TYPE_PREFIX + "route-not-found");
    }

    @Test
    void rethrowsTheSecurityExceptionsForSpringSecurity() {
        assertThatThrownBy(() -> handler.security(new AccessDeniedException("denied")))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> handler.security(new BadCredentialsException("bad")))
                .isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> mvc.perform(get("/fixture/denied"))).hasRootCauseInstanceOf(AccessDeniedException.class);
    }

    @Test
    void aScopedAdviceWinsOverTheGlobalOneEvenWhenListedAfterIt() throws Exception {
        mvc.perform(get("/scoped/boom"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        mvc.perform(get("/fixture/boom")).andExpect(status().isInternalServerError());
    }

    @Test
    void everyScopedAdviceOfTheApplicationRunsBeforeTheGlobalOne() {
        var scanner = new org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new org.springframework.core.type.filter.AnnotationTypeFilter(
                org.springframework.web.bind.annotation.ControllerAdvice.class));
        var advices = scanner.findCandidateComponents("ar.edu.utn.frc.tup.p4").stream()
                .map(definition -> definition.getBeanClassName())
                .filter(name -> !name.contains("GlobalExceptionHandler"))
                .filter(name -> !name.contains("GlobalExceptionHandlerTest"))
                .filter(name -> hasExceptionHandlers(name))
                .toList();

        assertThat(advices).isNotEmpty().allSatisfy(name -> {
            Class<?> advice = Class.forName(name);
            Integer order = org.springframework.core.annotation.OrderUtils.getOrder(advice);
            assertThat(order).as(name).isNotNull().isLessThan(
                    org.springframework.core.Ordered.LOWEST_PRECEDENCE);
        });
    }

    private static boolean hasExceptionHandlers(String className) {
        try {
            return new org.springframework.web.method.annotation.ExceptionHandlerMethodResolver(
                    Class.forName(className)).hasExceptionMappings();
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException(missing);
        }
    }

    /** Controller of the fixtures. */
    @RestController
    static class FixtureController {

        @GetMapping("/fixture/boom")
        String boom() {
            throw new IllegalStateException("jdbc:secret://host");
        }

        @GetMapping("/fixture/denied")
        String denied() {
            throw new AccessDeniedException("denied");
        }

        @GetMapping("/fixture/ok")
        java.util.Map<String, String> ok() {
            return java.util.Map.of("ok", "yes");
        }

        @GetMapping("/fixture/teapot")
        String teapot() {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "internal reason");
        }

        @GetMapping("/fixture/number")
        String number(@RequestParam int value) {
            return String.valueOf(value);
        }

        @PostMapping("/fixture/body")
        String body(@Valid @RequestBody Body body) {
            return body.name();
        }
    }

    /** Controller whose failures a scoped advice owns. */
    @RestController
    static class ScopedFixtureController {

        @GetMapping("/scoped/boom")
        String boom() {
            throw new IllegalStateException("scoped");
        }
    }

    /** Body of the validation fixture. */
    record Body(@jakarta.validation.constraints.NotBlank String name) {
    }

    /** Advice scoped to one fixture controller, ordered as the application advices are. */
    @RestControllerAdvice(assignableTypes = ScopedFixtureController.class)
    @Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
    static class FixtureAdvice {

        @ExceptionHandler(IllegalStateException.class)
        ResponseEntity<ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi> conflict() {
            return ProblemResponses.coded(HttpStatus.CONFLICT, PracticalErrorCode.CONFLICT, "scoped");
        }
    }
}
