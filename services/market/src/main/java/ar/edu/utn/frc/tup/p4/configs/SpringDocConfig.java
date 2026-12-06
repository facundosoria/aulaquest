package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionLaunchDto.BoostPerExamConfigurationSchema;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionLaunchDto.BoostTtlConfigurationSchema;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionLaunchDto.ShieldConfigurationSchema;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.converter.ResolvedSchema;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.examples.Example;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Spring Doc configuration class.
 */
@Configuration
public class SpringDocConfig {

    /** Problem title shared by every rejection problem. */
    private static final String CONFLICT_TITLE = "Conflict";

    /** Problem type shared by the auction-bid admission rejections. */
    private static final String AUCTION_BID_REJECTED_PROBLEM = "auction-bid-rejected";

    /** Numeric status codes in ascending order, then the other keys by name. */
    private static final Comparator<String> BY_STATUS_CODE = Comparator
            .comparing((String key) -> !isStatusCode(key))
            .thenComparing(key -> isStatusCode(key) ? Integer.parseInt(key) : 0)
            .thenComparing(Comparator.naturalOrder());

    /**
     * The app name mapped from application config.
     */
    @Value("${app.url}") private String url;

    /**
     * The developer name mapped from application config.
     */
    @Value("${app.dev-name}")private String devName;

    /**
     * The open api bean. The registered error examples show the common error
     * contract (US-9515): {@code code}, {@code params} and {@code errors}
     * next to the legacy fields; the contribution examples document every
     * error of US-9473.
     * @param appName the name of this app to be added in Open API
     * @param appDescription the description to be added in Open API
     * @param appVersion the version to be added in Open API
     * @return the open api configuration.
     */
    @Bean
    public OpenAPI openApi(@Value("${app.name}") String appName,
                            @Value("${app.desc}") String appDescription,
                            @Value("${app.version}") String appVersion) {
        Info info = new Info()
                .title(appName)
                .version(appVersion)
                .description(appDescription)
                .contact(new Contact().name(devName));

        Server server = new Server()
                .url(url)
                .description(appDescription);

        Components components = new Components();
        addClientErrorExamples(components);
        addOtherErrorExamples(components);
        addGoalContributionExamples(components);
        addAuctionExamples(components);
        addChestExamples(components);
        addAuctionBidExamples(components);

        return new OpenAPI()
                .components(components)
                .info(info)
                .addServersItem(server);
    }

    /**
     * Registers auction configuration types after SpringDoc has discovered the
     * request models, preventing its schema merge from dropping these manually
     * supplied components.
     *
     * @return customizer that completes the auction request schema graph
     */
    @Bean
    public OpenApiCustomizer auctionLaunchSchemaCustomizer() {
        return openApi -> addAuctionLaunchSchemas(openApi.getComponents());
    }

    /**
     * Publishes the {@code JsonNode} schema properties sorted. SpringDoc lists
     * them in the order the JVM reflection returns the getters, which can
     * differ between runs and made a regeneration of {@code swagger.json}
     * rewrite that block.
     *
     * @return customizer sorting the properties of the {@code JsonNode} schema
     */
    @Bean
    @SuppressWarnings({"rawtypes", "unchecked"})
    public OpenApiCustomizer jsonNodeSchemaCustomizer() {
        return openApi -> {
            Components components = openApi.getComponents();
            Schema<?> jsonNode = components == null || components.getSchemas() == null
                    ? null : components.getSchemas().get("JsonNode");
            if (jsonNode != null && jsonNode.getProperties() != null) {
                Map<String, Schema> sorted = new TreeMap<>(jsonNode.getProperties());
                jsonNode.setProperties(new LinkedHashMap<>(sorted));
            }
        };
    }

    /**
     * Publishes the responses of every operation by status code and the
     * component schemas by name. SpringDoc lists them in discovery order,
     * which depends on the JVM and the OS, so regenerating
     * {@code swagger.json} elsewhere rewrote those blocks. It runs last so
     * the schemas added by other customizers are sorted too.
     *
     * <p>SpringDoc receives the customizers as a {@code Set}, which Spring
     * does not sort, so {@code @Order} has no effect on them and the run order
     * is the bean registration order. That is why this bean must stay the last
     * one declared in this class, and why any customizer registered elsewhere
     * is not guaranteed to run before it: keep those declared before this one
     * or fold them into this class.
     *
     * @return customizer giving the document a stable order
     */
    @Bean
    public OpenApiCustomizer stableOrderCustomizer() {
        return openApi -> {
            if (openApi.getPaths() != null) {
                openApi.getPaths().values().forEach(SpringDocConfig::sortResponses);
            }
            Components components = openApi.getComponents();
            if (components != null && components.getSchemas() != null) {
                components.setSchemas(new LinkedHashMap<>(new TreeMap<>(components.getSchemas())));
            }
        };
    }

    /**
     * Sorts the responses of every operation of a path.
     *
     * @param item path whose operations are sorted
     */
    private static void sortResponses(PathItem item) {
        item.readOperations().forEach(operation -> {
            Map<String, ApiResponse> responses = operation.getResponses();
            if (responses != null) {
                List<String> codes = responses.keySet().stream().sorted(BY_STATUS_CODE).toList();
                Map<String, ApiResponse> sorted = new LinkedHashMap<>();
                codes.forEach(code -> sorted.put(code, responses.get(code)));
                responses.clear();
                responses.putAll(sorted);
            }
        });
    }

    /**
     * Whether a response key is a numeric status code ({@code default} is not).
     *
     * @param key response key
     * @return true for {@code 200}, false for {@code default}
     */
    private static boolean isStatusCode(String key) {
        return !key.isEmpty() && key.chars().allMatch(Character::isDigit);
    }

    /**
     * Registers schemas referenced only through the auction configuration
     * {@code anyOf}. SpringDoc emits those references but does not discover the
     * nested types as standalone components from a {@code JsonNode} property.
     *
     * @param components components to add the schemas to
     */
    private static void addAuctionLaunchSchemas(Components components) {
        addSchema(components, "AuctionLaunchShieldConfiguration", ShieldConfigurationSchema.class);
        addSchema(components, "AuctionLaunchBoostTtlConfiguration", BoostTtlConfigurationSchema.class);
        addSchema(components, "AuctionLaunchBoostPerExamConfiguration", BoostPerExamConfigurationSchema.class);
    }

    /**
     * Resolves a documented Java type and registers every schema it references.
     *
     * @param components components to add the schemas to
     * @param name component name referenced by the auction request schema
     * @param type documented Java type
     */
    private static void addSchema(Components components, String name, Class<?> type) {
        ResolvedSchema resolved = ModelConverters.getInstance().resolveAsResolvedSchema(new AnnotatedType(type));
        resolved.referencedSchemas.forEach(components::addSchemas);
        components.addSchemas(name, resolved.schema);
    }

    /**
     * Registers the 400, 401 and 403 error examples.
     *
     * @param components components to add the examples to
     */
    private static void addClientErrorExamples(Components components) {
        components
                .addExamples(OpenApiExamples.BAD_REQUEST_400, new Example()
                        .summary("Solicitud Invalida (400)")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/validation-error",
                                  "title": "Bad Request",
                                  "status": 400,
                                  "detail": "La solicitud contiene campos inválidos.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/catalog/offers",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-05T13:00:00Z",
                                  "error": "Bad Request",
                                  "message": "La solicitud contiene campos inválidos.",
                                  "code": "VALIDATION_ERROR",
                                  "params": {},
                                  "errors": [
                                    {
                                      "field": "coinPrice",
                                      "message": "El precio no puede superar las 999.999 monedas.",
                                      "code": "VALIDATION_OUT_OF_RANGE",
                                      "params": {"max": 999999}
                                    }
                                  ]
                                }"""))
                .addExamples(OpenApiExamples.UNAUTHORIZED_401, new Example()
                        .summary("No Autorizado (401)")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/not-authenticated",
                                  "title": "Not authenticated",
                                  "status": 401,
                                  "detail": "The request does not contain validated identity headers.",
                                  "instance": "/api/market/...",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-05T13:00:00Z",
                                  "error": "Unauthorized",
                                  "code": "UNAUTHENTICATED",
                                  "params": {},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.FORBIDDEN_403, new Example()
                        .summary("Acceso Denegado (403)")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/access-denied",
                                  "title": "Forbidden",
                                  "status": 403,
                                  "detail": "Acceso denegado: permisos insuficientes para la operación solicitada.",
                                  "instance": "/api/market/...",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-05T13:00:00Z",
                                  "error": "Forbidden",
                                  "code": "FORBIDDEN",
                                  "params": {},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.COURSE_MARKET_DISABLED_403, new Example()
                        .summary("Mercado del curso deshabilitado (403)")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/course-market-disabled",
                                  "title": "Mercado del curso deshabilitado",
                                  "status": 403,
                                  "detail": "El Mercado del curso COURSE_PROG4_2026 no está habilitado: \
                                la cohorte no está activa. No se puede ver el catálogo, publicar, editar ni comprar.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/catalog",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-05T13:00:00Z",
                                  "error": "COURSE_MARKET_DISABLED",
                                  "code": "MARKET_COURSE_DISABLED",
                                  "params": {"courseId": "COURSE_PROG4_2026"},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.STUDENT_NOT_ENROLLED_403, new Example()
                        .summary("Alumno no matriculado o dado de baja (403)")
                        .description("Cursos no reconoce al usuario como alumno activo de la cohorte: "
                                + "nunca se inscribió o se dio de baja. Sus compras anteriores no cambian.")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/student-not-enrolled",
                                  "title": "Forbidden",
                                  "status": 403,
                                  "detail": "El alumno con id 'usr-student-001' no está matriculado \
                                en el curso 'COURSE_PROG4_2026'.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/orders",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-05T13:00:00Z",
                                  "error": "Forbidden",
                                  "code": "MARKET_STUDENT_NOT_ENROLLED",
                                  "params": {"courseId": "COURSE_PROG4_2026"},
                                  "errors": []
                                }"""));
    }

    /**
     * Registers the 404, 409, 422, 500 and 503 error examples.
     *
     * @param components components to add the examples to
     */
    private static void addOtherErrorExamples(Components components) {
        components
                .addExamples(OpenApiExamples.NOT_FOUND_404, new Example()
                        .summary("No Encontrado (404)")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/catalog-offer-not-found",
                                  "title": "Not Found",
                                  "status": 404,
                                  "detail": "La oferta con id '34' no existe en el curso 'COURSE_PROG4_2026'.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/orders",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-05T13:00:00Z",
                                  "error": "Not Found",
                                  "code": "MARKET_OFFER_NOT_FOUND",
                                  "params": {"offerId": 34, "courseId": "COURSE_PROG4_2026"},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.CONFLICT_409, new Example()
                        .summary("Conflicto (409)")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/catalog-offer-out-of-stock",
                                  "title": "Conflict",
                                  "status": 409,
                                  "detail": "La oferta con id '34' no tiene stock disponible.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/orders",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-05T13:00:00Z",
                                  "error": "Conflict",
                                  "code": "MARKET_OFFER_OUT_OF_STOCK",
                                  "params": {"offerId": 34},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.ORDER_NOT_CANCELLABLE_409, new Example()
                        .summary("Orden no cancelable (409)")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/order-not-cancellable",
                                  "title": "Conflict",
                                  "status": 409,
                                  "detail": "La orden 42 no puede cancelarse porque su estado actual es ITEM_PROVISIONED.",
                                  "instance": "/api/market/orders/42/cancel",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-05T13:00:00Z",
                                  "error": "Conflict",
                                  "code": "MARKET_ORDER_NOT_CANCELLABLE",
                                  "params": {"orderId": 42, "currentStatus": "ITEM_PROVISIONED"},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.UNPROCESSABLE_ENTITY_422, new Example()
                        .summary("Entidad no Procesable (422)")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/life-cap-reached",
                                  "title": "Unprocessable Content",
                                  "status": 422,
                                  "detail": "Esta oferta otorga 2 vidas y solo podés sumar 1 más sin superar \
                                el máximo de 3. No se te cobró nada.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/orders",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-05T13:00:00Z",
                                  "error": "LIFE_CAP_REACHED",
                                  "code": "MARKET_LIFE_CAP_REACHED",
                                  "params": {"requestedLives": 2, "purchasableLives": 1, "maxLives": 3, "reservedLives": 0},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.INTERNAL_ERROR_500, new Example()
                        .summary("Error Interno (500)")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/unexpected-error",
                                  "title": "Internal Server Error",
                                  "status": 500,
                                  "detail": "Ocurrió un error inesperado al procesar la solicitud.",
                                  "instance": "/api/market/...",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-05T13:00:00Z",
                                  "error": "Internal Server Error",
                                  "code": "INTERNAL_ERROR",
                                  "params": {},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.SERVICE_UNAVAILABLE_503, new Example()
                        .summary("Servicio No Disponible (503)")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/course-service-unavailable",
                                  "title": "Service Unavailable",
                                  "status": 503,
                                  "detail": "No se pudo verificar la matrícula en este momento. \
                                Por favor, intente nuevamente más tarde.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/orders",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-05T13:00:00Z",
                                  "error": "Service Unavailable",
                                  "code": "SERVICE_UNAVAILABLE",
                                  "params": {"dependency": "courses"},
                                  "errors": []
                                }"""));
    }

    /**
     * Registers the error examples of a student's contribution to a collective
     * goal (US-9473): one per business error, so the frontend can tell them
     * apart by {@code code}.
     *
     * @param components components to add the examples to
     */
    private static void addGoalContributionExamples(Components components) {
        addContributionClientErrorExamples(components);
        addContributionConflictExamples(components);
    }

    /**
     * Registers the coded business failures of pending auction bids.
     * @param components components receiving the examples
     */
    private static void addAuctionBidExamples(Components components) {
        components
                .addExamples(OpenApiExamples.AUCTION_BID_EXCLUDED_403, new Example()
                        .summary("Alumno excluido de la subasta (403)")
                        .description("Se excluye al alumno que se desmatriculó o que retiró su oferta en una "
                                + "subasta que no permite volver a ofertar tras un retiro; si la subasta lo "
                                + "permite (allow_rebid_after_withdrawal), el retiro no excluye.")
                        .value(auctionBidProblem("auction-bid-student-excluded", "Forbidden",
                                HttpStatus.FORBIDDEN.value(),
                                "No podés ofertar en esta subasta.", "MARKET_AUCTION_BID_STUDENT_EXCLUDED")))
                .addExamples(OpenApiExamples.AUCTION_BID_PENDING_409, new Example()
                        .summary("Oferta pendiente en curso (409)")
                        .value(auctionBidProblem("auction-bid-attempt-in-progress", CONFLICT_TITLE,
                                HttpStatus.CONFLICT.value(),
                                "Ya tenés una oferta pendiente en esta subasta. Esperá a que termine.",
                                "MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS")))
                .addExamples(OpenApiExamples.AUCTION_BID_IDEMPOTENCY_CONFLICT_409, new Example()
                        .summary("Clave de idempotencia reutilizada (409)")
                        .value(auctionBidProblem("idempotency-key-conflict", CONFLICT_TITLE,
                                HttpStatus.CONFLICT.value(),
                                "La clave de idempotencia 'bid-req-001' ya fue utilizada para una oferta distinta.",
                                "MARKET_IDEMPOTENCY_KEY_CONFLICT")))
                .addExamples(OpenApiExamples.AUCTION_BID_BELOW_BASE_409, new Example()
                        .summary("Oferta por debajo de la base (409)")
                        .value(auctionBidProblem(AUCTION_BID_REJECTED_PROBLEM, CONFLICT_TITLE,
                                HttpStatus.CONFLICT.value(),
                                "La primera oferta debe alcanzar el monto base de 10.00.",
                                "MARKET_AUCTION_BID_BELOW_BASE")))
                .addExamples(OpenApiExamples.AUCTION_BID_WITHDRAWAL_MODE_409, new Example()
                        .summary("Retiro en una subasta visible (409)")
                        .value(auctionBidProblem(AUCTION_BID_REJECTED_PROBLEM, CONFLICT_TITLE,
                                HttpStatus.CONFLICT.value(),
                                "Solo podés retirar una oferta confirmada en una subasta a ciegas.",
                                "MARKET_AUCTION_BID_WITHDRAWAL_MODE_NOT_ALLOWED")))
                .addExamples(OpenApiExamples.AUCTION_BID_WITHDRAWAL_LOSING_BIDS_PAY_409, new Example()
                        .summary("Retiro en una subasta donde pagan las ofertas perdedoras (409)")
                        .value(auctionBidProblem(AUCTION_BID_REJECTED_PROBLEM, CONFLICT_TITLE,
                                HttpStatus.CONFLICT.value(),
                                "En esta subasta las ofertas perdedoras pagan: no podés retirar tu oferta.",
                                "MARKET_AUCTION_BID_WITHDRAWAL_LOSING_BIDS_PAY")))
                .addExamples(OpenApiExamples.AUCTION_BID_WITHDRAWAL_CLOSED_409, new Example()
                        .summary("Retiro fuera de la ventana de la subasta (409)")
                        .value(auctionBidProblem(AUCTION_BID_REJECTED_PROBLEM, CONFLICT_TITLE,
                                HttpStatus.CONFLICT.value(),
                                "La subasta ya no admite el retiro de ofertas.",
                                "MARKET_AUCTION_BID_WITHDRAWAL_CLOSED")))
                .addExamples(OpenApiExamples.AUCTION_BID_NOT_WITHDRAWABLE_409, new Example()
                        .summary("Oferta no retirable en su estado (409)")
                        .value(auctionBidProblem(AUCTION_BID_REJECTED_PROBLEM, CONFLICT_TITLE,
                                HttpStatus.CONFLICT.value(),
                                "La oferta no se puede retirar en su estado actual.",
                                "MARKET_AUCTION_BID_NOT_WITHDRAWABLE")))
                .addExamples(OpenApiExamples.AUCTION_OWN_BID_NOT_FOUND_404, new Example()
                        .summary("Propia oferta no encontrada (404)")
                        .value(auctionBidProblem("auction-own-bid-not-found", "Not Found",
                                HttpStatus.NOT_FOUND.value(),
                                "No tenés una oferta confirmada en esta subasta.",
                                "MARKET_AUCTION_OWN_BID_NOT_FOUND")))
                .addExamples(OpenApiExamples.AUCTION_BID_FINAL_PHASE_INCREMENT_409, new Example()
                        .summary("Incremento sobre mejor oferta congelada no alcanzado (409)")
                        .value(auctionBidProblem(AUCTION_BID_REJECTED_PROBLEM, CONFLICT_TITLE,
                                HttpStatus.CONFLICT.value(),
                                "La oferta no alcanza el incremento mínimo sobre la mejor oferta visible congelada.",
                                "MARKET_AUCTION_BID_FINAL_PHASE_INCREMENT_NOT_MET")))
                .addExamples(OpenApiExamples.AUCTION_BID_FINAL_PHASE_NOT_ALLOWED_409, new Example()
                        .summary("Fase final no permitida sin oferta previa (409)")
                        .value(auctionBidProblem(AUCTION_BID_REJECTED_PROBLEM, CONFLICT_TITLE,
                                HttpStatus.CONFLICT.value(),
                                "Solo podés ofertar en la fase final si ya ofertaste en la fase visible.",
                                "MARKET_AUCTION_BID_FINAL_PHASE_NOT_ALLOWED")));
    }

    private static String auctionBidProblem(String slug, String title, int status, String detail, String code) {
        return """
                {
                  "type": "https://tpi.utn.frc/errors/%s",
                  "title": "%s",
                  "status": %d,
                  "detail": "%s",
                  "instance": "/api/market/courses/COURSE_PROG4_2026/auctions/b79e6bd3-4217-4a6c-bae9-739ce8db1831/bids",
                  "request_id": "a1b2c3d4-e5f6",
                  "timestamp": "2026-10-21T12:00:00Z",
                  "error": "%s",
                  "code": "%s",
                  "params": {},
                  "errors": []
                }""".formatted(slug, title, status, detail, title, code);
    }

    /**
     * Registers the 400 minimum and 404 goal not found contribution examples.
     *
     * @param components components to add the examples to
     */
    private static void addContributionClientErrorExamples(Components components) {
        components
                .addExamples(OpenApiExamples.CONTRIBUTION_BELOW_MINIMUM_400, new Example()
                        .summary("Aporte por debajo del mínimo (400)")
                        .description("El primer aporte del alumno no llega al mínimo de la meta (D14). "
                                + "El último aporte, cuando falta menos que el mínimo, queda exento.")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/contribution-below-minimum",
                                  "title": "Bad Request",
                                  "status": 400,
                                  "detail": "El primer aporte a la meta '1' tiene que ser de al menos 50 monedas.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/goals/1/contributions",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-17T13:00:00Z",
                                  "error": "Bad Request",
                                  "code": "MARKET_CONTRIBUTION_BELOW_MINIMUM",
                                  "params": {"min": 50},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.GOAL_NOT_FOUND_404, new Example()
                        .summary("Meta colectiva no encontrada (404)")
                        .description("La meta no existe, fue borrada o pertenece a otro curso.")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/goal-not-found",
                                  "title": "Not Found",
                                  "status": 404,
                                  "detail": "La meta colectiva con id '1' no existe en el curso 'COURSE_PROG4_2026'.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/goals/1/contributions",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-17T13:00:00Z",
                                  "error": "Not Found",
                                  "code": "MARKET_GOAL_NOT_FOUND",
                                  "params": {},
                                  "errors": []
                                }"""));
    }

    /**
     * Registers the six 409 contribution examples.
     *
     * @param components components to add the examples to
     */
    private static void addContributionConflictExamples(Components components) {
        components
                .addExamples(OpenApiExamples.GOAL_NOT_OPEN_409, new Example()
                        .summary("Meta no abierta a aportes (409)")
                        .description("La meta no está OPEN o ya venció. También sale cuando el aporte del alumno "
                                + "ya se cobró o se liberó.")
                        .value(conflict("goal-not-open", "La meta '1' no está abierta a aportes.",
                                "MARKET_GOAL_NOT_OPEN", "{}")))
                .addExamples(OpenApiExamples.GOAL_ALREADY_FUNDED_409, new Example()
                        .summary("Meta ya cumplida (409)")
                        .description("Lo comprometido ya alcanza el monto de la meta: no queda faltante.")
                        .value(conflict("goal-already-funded", "La meta '1' ya alcanzó su monto.",
                                "MARKET_GOAL_ALREADY_FUNDED", "{}")))
                .addExamples(OpenApiExamples.CONTRIBUTION_IN_PROGRESS_409, new Example()
                        .summary("Aporte en curso (409)")
                        .description("El aporte anterior del alumno espera la respuesta de Accounting (D15).")
                        .value(conflict("contribution-in-progress",
                                "Ya tenés un aporte en curso en la meta '1'. Esperá a que termine.",
                                "MARKET_CONTRIBUTION_IN_PROGRESS", "{}")))
                .addExamples(OpenApiExamples.CONTRIBUTION_ABOVE_STUDENT_MAX_409, new Example()
                        .summary("Tope por alumno alcanzado (409)")
                        .description("En monto libre, el alumno ya aportó su tope (max_per_student).")
                        .value(conflict("contribution-above-student-max",
                                "Ya alcanzaste el tope de 300 monedas por alumno en la meta '1'.",
                                "MARKET_CONTRIBUTION_ABOVE_STUDENT_MAX", "{\"max\": 300}")))
                .addExamples(OpenApiExamples.FIXED_CONTRIBUTION_ALREADY_MADE_409, new Example()
                        .summary("Cuota fija ya pagada (409)")
                        .description("En cuota fija, cada alumno aporta una sola vez.")
                        .value(conflict("fixed-contribution-already-made",
                                "Ya hiciste tu aporte de cuota fija en la meta '1'.",
                                "MARKET_FIXED_CONTRIBUTION_ALREADY_MADE", "{}")))
                .addExamples(OpenApiExamples.CONTRIBUTION_IDEMPOTENCY_CONFLICT_409, new Example()
                        .summary("Clave de idempotencia reutilizada (409)")
                        .description("La misma idempotency_key se usó para un aporte con otro cuerpo. "
                                + "Con el mismo cuerpo se repite la respuesta original.")
                        .value(conflict("idempotency-key-conflict",
                                "La clave de idempotencia '9f8a84a3-7bf1-4e8c-9c3f-9189bfa8102d' "
                                        + "ya fue utilizada para un aporte distinto.",
                                "MARKET_IDEMPOTENCY_KEY_CONFLICT", "{}")));
    }

    /**
     * Builds the value of a 409 contribution example.
     *
     * @param typeSlug problem type slug
     * @param detail human-readable explanation, as the exception says it
     * @param code market error code
     * @param params JSON object with the message parameters
     * @return the example JSON
     */
    private static String conflict(String typeSlug, String detail, String code, String params) {
        return """
                {
                  "type": "https://tpi.utn.frc/errors/%s",
                  "title": "Conflict",
                  "status": 409,
                  "detail": "%s",
                  "instance": "/api/market/courses/COURSE_PROG4_2026/goals/1/contributions",
                  "request_id": "a1b2c3d4-e5f6",
                  "timestamp": "2026-10-17T13:00:00Z",
                  "error": "Conflict",
                  "code": "%s",
                  "params": %s,
                  "errors": []
                }""".formatted(typeSlug, detail, code, params);
    }

    /**
     * Registers the error examples of the chest management routes (US-12002
     * T06), with the bodies the handlers return for each chest exception.
     *
     * @param components components to add the examples to
     */
    private static void addChestExamples(Components components) {
        components
                .addExamples(OpenApiExamples.CHEST_INVALID_PARAMETERS_400, new Example()
                        .summary("Parámetros del cofre inválidos (400)")
                        .description("Reglas del cofre o de sus premios, todas juntas en errors[]. También lo usan "
                                + "la versión faltante al editar, publicar un cofre que no se puede sortear y el "
                                + "listado con page, size o status inválidos.")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/chest-invalid-parameters",
                                  "title": "Bad Request",
                                  "status": 400,
                                  "detail": "Los parámetros del cofre son inválidos.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/chests/1",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-22T13:00:00Z",
                                  "error": "Bad Request",
                                  "code": "VALIDATION_ERROR",
                                  "params": {},
                                  "errors": [
                                    {
                                      "field": "prizes[0].sourceOfferId",
                                      "message": "La oferta no existe en este curso.",
                                      "code": "VALIDATION_INVALID_VALUE",
                                      "params": {}
                                    },
                                    {
                                      "field": "prizes[1].rewardKind",
                                      "message": "Los premios de XP todavía no están disponibles.",
                                      "code": "VALIDATION_INVALID_VALUE",
                                      "params": {}
                                    }
                                  ]
                                }"""))
                .addExamples(OpenApiExamples.CHEST_NOT_FOUND_404, new Example()
                        .summary("Cofre no encontrado (404)")
                        .description("El cofre no existe, pertenece a otro curso o fue descartado.")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/chest-not-found",
                                  "title": "Not Found",
                                  "status": 404,
                                  "detail": "El cofre 1 no existe en el curso COURSE_PROG4_2026.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/chests/1",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-22T13:00:00Z",
                                  "error": "Not Found",
                                  "code": "MARKET_CHEST_NOT_FOUND",
                                  "params": {"chestId": 1, "courseId": "COURSE_PROG4_2026"},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.CHEST_STATE_CONFLICT_409, new Example()
                        .summary("Estado del cofre (409)")
                        .description("La acción no se permite en el estado actual. Cuando el rechazo es por "
                                + "cambiar pesos o premios de un cofre publicado o desactivado, errors[] trae el "
                                + "campo (rarityWeights o prizes).")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/chest-state-conflict",
                                  "title": "Conflict",
                                  "status": 409,
                                  "detail": "No se pueden cambiar los pesos de un cofre publicado o desactivado.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/chests/1",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-22T13:00:00Z",
                                  "error": "Conflict",
                                  "code": "MARKET_CHEST_STATE_CONFLICT",
                                  "params": {"status": "PUBLISHED", "field": "rarityWeights"},
                                  "errors": [
                                    {
                                      "field": "rarityWeights",
                                      "message": "No se pueden cambiar los pesos de un cofre publicado o desactivado.",
                                      "code": "MARKET_CHEST_STATE_CONFLICT",
                                      "params": {"status": "PUBLISHED", "field": "rarityWeights"}
                                    }
                                  ]
                                }"""))
                .addExamples(OpenApiExamples.CHEST_VERSION_CONFLICT_409, new Example()
                        .summary("Versión del cofre desactualizada (409)")
                        .description("La version enviada no es la guardada u otra edición ganó; no cambió nada. "
                                + "params.currentVersion trae la versión actual solo cuando la version enviada "
                                + "está desactualizada; si otra edición ganó al guardar, params viene vacío.")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/chest-version-conflict",
                                  "title": "Conflict",
                                  "status": 409,
                                  "detail": "El cofre fue modificado por otra operación. Volvé a consultarlo y \
                                reintentá con su versión actual.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/chests/1",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-22T13:00:00Z",
                                  "error": "Conflict",
                                  "code": "MARKET_CHEST_VERSION_CONFLICT",
                                  "params": {"currentVersion": 4},
                                  "errors": []
                                }"""));
    }

    /**
     * Registers the error examples of launching and listing auctions
     * (US-5347): the course access denials and one 400 per auction rule, so
     * the frontend can tell them apart by {@code code} or {@code errors[].code}.
     *
     * @param components components to add the examples to
     */
    private static void addAuctionExamples(Components components) {
        components
                .addExamples(OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403, new Example()
                        .summary("Docente no asignado al curso (403)")
                        .description("Cursos no reconoce al docente como asignado a la cohorte.")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/professor-not-assigned",
                                  "title": "Forbidden",
                                  "status": 403,
                                  "detail": "El docente no está asignado al curso COURSE_PROG4_2026",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/auctions",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-20T13:00:00Z",
                                  "error": "Forbidden",
                                  "code": "MARKET_PROFESSOR_NOT_ASSIGNED",
                                  "params": {"courseId": "COURSE_PROG4_2026"},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.PROFESSOR_READ_ONLY_403, new Example()
                        .summary("Docente con acceso de solo lectura (403)")
                        .description("El docente dicta el curso pero no tiene permiso de escritura: "
                                + "puede consultar, no lanzar.")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/professor-read-only",
                                  "title": "Forbidden",
                                  "status": 403,
                                  "detail": "El docente tiene acceso de solo lectura al curso COURSE_PROG4_2026",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/auctions",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-20T13:00:00Z",
                                  "error": "Forbidden",
                                  "code": "MARKET_PROFESSOR_READ_ONLY",
                                  "params": {"courseId": "COURSE_PROG4_2026"},
                                  "errors": []
                                }"""))
                .addExamples(OpenApiExamples.AUCTION_DURATION_OUT_OF_RANGE_400, new Example()
                        .summary("Duración fuera de rango (400)")
                        .description("La duración va de 60 minutos (1 hora) a 20160 minutos (14 días).")
                        .value(auctionValidation("La duración no puede superar los 20160 minutos (14 días).",
                                "duration_minutes", "VALIDATION_OUT_OF_RANGE", "{\"max\": 20160}")))
                .addExamples(OpenApiExamples.AUCTION_FINAL_PHASE_INVALID_400, new Example()
                        .summary("Fase final inválida (400)")
                        .description("En la puja visible la fase final es obligatoria, mayor que 0 y menor que "
                                + "la duración; en la puja ciega no se informa.")
                        .value(auctionValidation("La fase final es obligatoria en la puja visible, mayor que 0 "
                                        + "y menor que la duración; en la puja ciega no se informa.",
                                "final_phase_minutes", "MARKET_AUCTION_FINAL_PHASE_INVALID", "{}")))
                .addExamples(OpenApiExamples.AUCTION_MIN_INCREMENT_INVALID_400, new Example()
                        .summary("Incremento mínimo inválido (400)")
                        .description("El incremento mínimo es opcional, solo existe en la puja visible y, "
                                + "si viene, es mayor que 0.")
                        .value(auctionValidation("El incremento mínimo solo aplica en la puja visible y, "
                                        + "si viene, debe ser mayor que 0.",
                                "min_increment", "MARKET_AUCTION_MIN_INCREMENT_INVALID", "{}")))
                .addExamples(OpenApiExamples.AUCTION_REBID_AFTER_WITHDRAWAL_INVALID_400, new Example()
                        .summary("Volver a ofertar tras un retiro en una subasta que no lo admite (400)")
                        .description("allow_rebid_after_withdrawal solo puede ser true en la puja ciega cuando "
                                + "las ofertas perdedoras no pagan, porque es el único caso donde se puede retirar "
                                + "una oferta.")
                        .value(auctionValidation("Volver a ofertar tras un retiro solo aplica en la puja ciega "
                                        + "y cuando las ofertas perdedoras no pagan.",
                                "allow_rebid_after_withdrawal", "MARKET_AUCTION_REBID_AFTER_WITHDRAWAL_INVALID",
                                "{}")))
                .addExamples(OpenApiExamples.AUCTION_OFFER_TYPE_NOT_ALLOWED_400, new Example()
                        .summary("Tipo de ítem no subastable (400)")
                        .description("Las vidas no se subastan (épica #577).")
                        .value("""
                                {
                                  "type": "https://tpi.utn.frc/errors/auction-offer-type-not-allowed",
                                  "title": "Bad Request",
                                  "status": 400,
                                  "detail": "La plantilla tpl-life-potion es una vida y no puede subastarse.",
                                  "instance": "/api/market/courses/COURSE_PROG4_2026/auctions",
                                  "request_id": "a1b2c3d4-e5f6",
                                  "timestamp": "2026-10-20T13:00:00Z",
                                  "error": "Bad Request",
                                  "message": "La plantilla tpl-life-potion es una vida y no puede subastarse.",
                                  "code": "MARKET_AUCTION_OFFER_TYPE_NOT_ALLOWED",
                                  "params": {},
                                  "errors": [
                                    {
                                      "field": "lot.template_id",
                                      "message": "La plantilla tpl-life-potion es una vida y no puede subastarse.",
                                      "code": "MARKET_AUCTION_OFFER_TYPE_NOT_ALLOWED",
                                      "params": {}
                                    }
                                  ]
                                }"""));
    }

    /**
     * Builds the value of a 400 auction launch rule example: the top-level
     * code is {@code VALIDATION_ERROR} and the rule travels in the single
     * {@code errors[]} entry, as the launch service reports it.
     *
     * @param message human-readable explanation, as the rule says it
     * @param field offending wire field
     * @param fieldCode code of the violated rule
     * @param fieldParams JSON object with the rule parameters
     * @return the example JSON
     */
    private static String auctionValidation(String message, String field, String fieldCode, String fieldParams) {
        return """
                {
                  "type": "https://tpi.utn.frc/errors/bad-request",
                  "title": "Bad Request",
                  "status": 400,
                  "detail": "%1$s",
                  "instance": "/api/market/courses/COURSE_PROG4_2026/auctions",
                  "request_id": "a1b2c3d4-e5f6",
                  "timestamp": "2026-10-20T13:00:00Z",
                  "error": "Bad Request",
                  "message": "%1$s",
                  "code": "VALIDATION_ERROR",
                  "params": {},
                  "errors": [
                    {
                      "field": "%2$s",
                      "message": "%1$s",
                      "code": "%3$s",
                      "params": %4$s
                    }
                  ]
                }""".formatted(message, field, fieldCode, fieldParams);
    }

}
