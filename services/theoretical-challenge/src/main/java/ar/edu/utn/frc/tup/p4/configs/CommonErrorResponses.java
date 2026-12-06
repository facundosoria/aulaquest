package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * HU30: las respuestas de error comunes del contrato, declaradas una sola vez.
 *
 * <p>Antes cada controller documentaba sus errores a mano y quedaba despareja: el banco de items no
 * declaraba ni 401 ni 403, y el borrador declaraba sus errores sin cuerpo. Un grupo que genera un
 * cliente a partir del contrato no sabia que esas rutas podian rechazarlo, ni con que forma. Este
 * customizer hace tres cosas:</p>
 * <ol>
 *   <li>Registra en {@code components.responses} las cinco respuestas que pide la HU (401, 403, 404,
 *       409 y 422), todas con {@code ErrorApi} y un ejemplo con el mensaje real que devuelve el
 *       servicio. Quedan disponibles para referenciar con {@code $ref} desde cualquier operacion.</li>
 *   <li>Declara como {@code application/problem+json} (issue #93) los errores que springdoc publica como {@code *}{@code /*}.
 *       Pasa en los controllers sin {@code produces} (items, contenidos, evaluaciones): springdoc no sabe
 *       que tipo devuelven y pone el comodin. Pero un error siempre sale de {@code ApiExceptionHandler}
 *       o de {@code AccessDeniedResponse}, y los dos escriben {@code ErrorApi} en JSON. Se corrige en el
 *       contrato y no agregando {@code produces} a los controllers, porque eso cambiaria que pedidos
 *       aceptan (un {@code Accept} distinto pasaria a dar 406).</li>
 *   <li>Le agrega 401 y 403 a toda operacion privada que no los declare. No es una suposicion: el
 *       {@code SecurityConfig} exige identidad en todo lo que no cuelga de {@code public-path}, y
 *       {@code EndpointsDeclareAuthorizationTest} exige un {@code @PreAuthorize} en cada endpoint,
 *       asi que cualquier ruta privada puede contestar las dos cosas, con el {@code ErrorApi} que
 *       arma {@code AccessDeniedResponse}.</li>
 * </ol>
 *
 * <p>404, 409 y 422 no se agregan solos: no los da cualquier ruta, y documentar un error que una ruta
 * no puede devolver es otra forma de contrato desactualizado. Esos tres los declara cada operacion
 * con su descripcion propia, y lo que este customizer garantiza es que la forma sea la misma.</p>
 *
 * <p>Cuando una operacion ya declara 401 o 403 con una descripcion propia (por ejemplo "quien llama no
 * es el motor"), se respeta: es mas precisa que la general.</p>
 */
@Component
public class CommonErrorResponses implements OpenApiCustomizer {

    /** El nombre del componente de la respuesta 401. */
    public static final String UNAUTHORIZED = "Unauthorized";

    /** El nombre del componente de la respuesta 403. */
    public static final String FORBIDDEN = "Forbidden";

    /** El nombre del componente de la respuesta 404. */
    public static final String NOT_FOUND = "NotFound";

    /** El nombre del componente de la respuesta 409. */
    public static final String CONFLICT = "Conflict";

    /** El nombre del componente de la respuesta 422. */
    public static final String UNPROCESSABLE = "UnprocessableEntity";

    /** El esquema del cuerpo de todos los errores. */
    public static final String ERROR_SCHEMA = "#/components/schemas/ErrorApi";

    /** Donde viven las respuestas reutilizables. */
    public static final String RESPONSES_REF = "#/components/responses/";

    /** Codigo HTTP de falta de identidad. */
    private static final String CODE_401 = "401";

    /** Codigo HTTP de rechazo por rol, scope o propietario. */
    private static final String CODE_403 = "403";

    /** El tipo de contenido de todos los errores: RFC 9457 (issue #93). */
    private static final String JSON = "application/problem+json";

    /** El tipo de contenido anterior al contrato comun (issue #93), que algunas operaciones aun declaran a mano. */
    private static final String LEGACY_JSON = "application/json";

    /** El comodin que pone springdoc cuando el controller no declara {@code produces}. */
    private static final String ANY = "*/*";

    /** El primer digito de los errores del cliente. */
    private static final String CLIENT_ERROR = "4";

    /** Un instante fijo para los ejemplos: el contrato no cambia cada vez que se regenera. */
    private static final String EXAMPLE_TIMESTAMP = "2026-10-07T12:00:00Z";

    /** La ruta de los ejemplos. */
    private static final String EXAMPLE_PATH = "/api/theoretical-challenge/example";

    /** Las rutas anonimas: no piden identidad, asi que no contestan 401 ni 403. */
    private final String publicPath;

    /**
     * Crea el customizer.
     *
     * @param path el prefijo de las rutas anonimas, {@code app.api.public-path}
     */
    public CommonErrorResponses(@Value("${app.api.public-path}") final String path) {
        this.publicPath = path;
    }

    /**
     * Registra las respuestas comunes y completa 401 y 403 en las operaciones privadas.
     *
     * @param openApi el contrato que arma springdoc
     */
    @Override
    public void customise(final OpenAPI openApi) {
        if (openApi.getComponents() == null) {
            openApi.setComponents(new Components());
        }
        commonResponses().forEach(openApi.getComponents()::addResponses);
        documentCodes(openApi.getComponents());
        if (openApi.getPaths() == null) {
            return;
        }
        openApi.getPaths().forEach((path, item) -> {
            if (!path.startsWith(publicPath)) {
                item.readOperations().forEach(CommonErrorResponses::completeSecurityErrors);
            }
            item.readOperations().forEach(CommonErrorResponses::declareErrorsAsJson);
        });
    }

    /**
     * Las cinco respuestas de la HU, en el orden del codigo.
     *
     * <p>Los mensajes de los ejemplos son los que devuelve hoy el servicio, para que quien lee el
     * contrato reconozca el error cuando lo vea: el de 401 y 403 sale de {@code AccessDeniedResponse},
     * y el resto de {@code ApiExceptionHandler} y de los servicios. El formato del mensaje es
     * {@code campo: codigo; dato: valor}, con el campo como viaja en el wire (AGENTS.md §6.6).</p>
     *
     * @return las respuestas por nombre de componente
     */
    static Map<String, ApiResponse> commonResponses() {
        final Map<String, ApiResponse> responses = new LinkedHashMap<>();
        responses.put(UNAUTHORIZED, errorResponse(
                "Falta la identidad de quien llama: el pedido no paso por el gateway o el gateway no "
                        + "mando X-Principal-Type. No depende del recurso pedido.",
                HttpStatus.UNAUTHORIZED, TheoryErrorCode.UNAUTHENTICATED, "Falta la identidad de quien llama",
                Map.of()));
        responses.put(FORBIDDEN, errorResponse(
                "Quien llama tiene identidad pero no puede hacer esto: el rol, el scope del servicio o el "
                        + "propietario del recurso no coinciden. No revela si el recurso existe.",
                HttpStatus.FORBIDDEN, TheoryErrorCode.FORBIDDEN, "No tenes permiso para esta operacion",
                Map.of("reason", "role")));
        responses.put(NOT_FOUND, errorResponse(
                "El recurso no existe. En el banco de items tambien es la respuesta para un item ajeno "
                        + "(HU11, D8), para no revelar que ids existen. Un intento inexistente (o de otra "
                        + "organizacion) lleva code THEORY_ATTEMPT_NOT_FOUND (issue #189). Al motor, en /correction, "
                        + "el code NOT_FOUND quiere decir 'todavia no hay nota': es un caso esperado, no una falla "
                        + "(HU30-CA2).",
                HttpStatus.NOT_FOUND, TheoryErrorCode.THEORY_ATTEMPT_NOT_FOUND, AttemptNotFoundException.MESSAGE, Map.of()));
        responses.put(CONFLICT, errorResponse(
                "El pedido es valido pero choca con el estado actual: un intento ya entregado, un item en "
                        + "uso, un contenido con intentos abiertos, una edicion concurrente o una regla de "
                        + "negocio que todavia no se cumple. Reintentar el mismo pedido da el mismo 409 hasta "
                        + "que cambie el estado.",
                HttpStatus.CONFLICT, TheoryErrorCode.CONFLICT, "la entrega ya fue cerrada", Map.of()));
        responses.put(UNPROCESSABLE, errorResponse(
                "El pedido esta bien formado pero no se puede procesar: un tipo de pregunta diferido "
                        + "(CONVERSATION, STRUCTURED_DEBATE) o una pregunta calculada que no se pudo sortear.",
                // UNPROCESSABLE_CONTENT y no UNPROCESSABLE_ENTITY: ApiExceptionHandler resuelve el codigo con
                // HttpStatus.valueOf(422), que en Spring 7 da la frase nueva ("Unprocessable Content").
                // La constante vieja esta deprecada y conserva la frase vieja; con ella el ejemplo mentia.
                HttpStatus.UNPROCESSABLE_CONTENT, TheoryErrorCode.THEORY_ITEM_TYPE_DEFERRED,
                "type: item.type.deferred", Map.of("type", "CONVERSATION")));
        return responses;
    }

    /**
     * Una respuesta de error con el esquema comun y un ejemplo.
     *
     * @param description cuando se devuelve
     * @param status      el codigo HTTP del ejemplo; la frase sale de {@code getReasonPhrase()}, igual que en
     *                    {@code ApiExceptionHandler} y {@code AccessDeniedResponse}
     * @param code        el codigo estable del ejemplo
     * @param message     un mensaje real del servicio
     * @param params      los datos variables del ejemplo
     * @return la respuesta lista para registrar
     */
    private static ApiResponse errorResponse(final String description, final HttpStatus status,
                                             final TheoryErrorCode code, final String message,
                                             final Map<String, Object> params) {
        final Map<String, Object> example = new LinkedHashMap<>();
        example.put("type", "about:blank");
        example.put("title", status.getReasonPhrase());
        example.put("status", status.value());
        example.put("detail", message);
        example.put("instance", EXAMPLE_PATH);
        example.put("code", code.name());
        example.put("params", params);
        example.put("errors", List.of());
        example.put("timestamp", EXAMPLE_TIMESTAMP);
        example.put("error", status.getReasonPhrase());
        example.put("message", message);
        final MediaType json = new MediaType()
                .schema(new Schema<>().$ref(ERROR_SCHEMA))
                .example(example);
        return new ApiResponse()
                .description(description)
                .content(new Content().addMediaType(JSON, json));
    }

    /**
     * Documenta el {@code enum} del campo {@code code} de {@code ErrorApi} (regla 8 del issue #93).
     *
     * @param components los componentes del contrato
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void documentCodes(final Components components) {
        if (components.getSchemas() == null || components.getSchemas().get("ErrorApi") == null) {
            return;
        }
        final Map<String, Schema> properties = components.getSchemas().get("ErrorApi").getProperties();
        final Schema code = properties == null ? null : properties.get("code");
        if (code != null) {
            code.setEnum(Arrays.stream(TheoryErrorCode.values()).map(TheoryErrorCode::name).toList());
        }
    }

    /**
     * Cambia {@code *}{@code /*} por {@code application/problem+json} en los errores del cliente.
     *
     * <p>Solo los 4xx: lo que devuelve bien cada endpoint lo decide su controller, y no se toca.</p>
     *
     * @param operation una operacion cualquiera
     */
    private static void declareErrorsAsJson(final Operation operation) {
        if (operation.getResponses() == null) {
            return;
        }
        operation.getResponses().forEach((code, response) -> {
            final Map<String, MediaType> content = response.getContent();
            if (code.startsWith(CLIENT_ERROR) && content != null && !content.containsKey(JSON)) {
                final String declared = content.containsKey(ANY) ? ANY : LEGACY_JSON;
                if (content.containsKey(declared)) {
                    content.put(JSON, content.remove(declared));
                }
            }
        });
    }

    /**
     * Agrega 401 y 403 si la operacion no los declara, y deja las respuestas ordenadas por codigo.
     *
     * <p>El orden importa por el chequeo de HU30: el {@code swagger.json} publicado se compara con el
     * generado, y un orden que dependiera del orden de las anotaciones haria ruido en cada diff.</p>
     *
     * @param operation una operacion privada
     */
    private static void completeSecurityErrors(final Operation operation) {
        if (operation.getResponses() == null) {
            operation.setResponses(new ApiResponses());
        }
        // Se reordena la misma instancia y no una copia: asi conserva las extensiones que ya tenia.
        final Map<String, ApiResponse> responses = operation.getResponses();
        final Map<String, ApiResponse> sorted = new TreeMap<>(responses);
        sorted.putIfAbsent(CODE_401, new ApiResponse().$ref(RESPONSES_REF + UNAUTHORIZED));
        sorted.putIfAbsent(CODE_403, new ApiResponse().$ref(RESPONSES_REF + FORBIDDEN));
        responses.clear();
        responses.putAll(sorted);
    }
}
