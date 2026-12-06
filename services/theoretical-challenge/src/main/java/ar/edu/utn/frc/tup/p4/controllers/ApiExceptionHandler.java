package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.models.DeferredItemType;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.security.OrganizationContextException;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService;
import ar.edu.utn.frc.tup.p4.validation.impl.ItemPayloadNormalizer;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.exc.InvalidFormatException;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Los errores de los controllers en el mismo {@link ErrorApi} que ya usan los 401
 * y 403 de la seguridad, con {@code Content-Type: application/problem+json} (issue #93).
 *
 * <p>Todos llevan {@code code}, {@code params} y {@code errors}, el contrato comun de los 13
 * servicios; {@code message} conserva el formato de siempre hasta que el front lea el {@code code}.
 * Un rechazo que no trae codigo propio ({@code TheoryException}) sale con el generico de su status.</p>
 *
 * <p>El {@code message} dice <em>que falta</em> para que el pedido pase, no solo
 * que es invalido: el que nos llama tiene que poder arreglarlo sin leer el
 * codigo.</p>
 *
 * <p>Un error sin handler propio termina en el de {@link Exception}. Si es un error de
 * Spring MVC que ya sabe su status (406, 503, ...), sale con ese status; si no, es un
 * 500 con un mensaje generico y el detalle solo en el log. Antes esos casos salian con
 * el body por defecto de Spring, en otro formato y a veces con nombres de tablas.</p>
 */
@Slf4j
@RestControllerAdvice
@SuppressWarnings("PMD.GodClass")
public class ApiExceptionHandler {

    /** El reloj de la aplicacion, para que el instante del error sea el mismo que el del resto. */
    private final Clock clock;

    /** Registro de accesos rechazados, sin identificadores como etiquetas. */
    private final MeterRegistry meterRegistry;

    /**
     * Crea el handler.
     *
     * @param appClock el reloj UTC de la aplicacion
     * @param registry registro de metricas
     */
    public ApiExceptionHandler(final Clock appClock, final MeterRegistry registry) {
        this.clock = appClock;
        this.meterRegistry = registry;
    }

    /**
     * Un body con la forma correcta pero con valores que no cumplen el contrato.
     *
     * @param ex lo que junto Bean Validation
     * @return 400 con cada problema, en orden alfabetico para que sea estable
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorApi> invalidBody(final MethodArgumentNotValidException ex) {
        final String problems = ex.getBindingResult().getAllErrors().stream()
                .map(error -> error instanceof FieldError field
                        ? field.getField() + ": " + field.getDefaultMessage()
                        : error.getDefaultMessage())
                .sorted()
                .collect(Collectors.joining("; "));
        final List<FieldErrorApi> fields = ex.getBindingResult().getAllErrors().stream()
                .map(ValidationErrors::of)
                .toList();
        return validation(problems, fields);
    }

    /**
     * Un body que ni siquiera se puede leer: JSON roto o un numero donde no va. El
     * detalle de Jackson no se devuelve porque nombra clases internas.
     *
     * <p>La excepcion es un {@code type} de pregunta diferido (HU13): no es un valor de
     * {@link ItemType}, asi que Jackson lo rechaza como a cualquier tipo desconocido,
     * pero el que llama tiene que leer que el tipo existe y no se puede usar todavia
     * (CA2), no que su JSON esta mal. Va con WARN porque el front no deberia ofrecerlo:
     * si aparece, alguien lo esta forzando (CA4).</p>
     *
     * @param ex      el error de lectura
     * @param request el pedido
     * @return 422 si el problema es un tipo diferido, 400 si no
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorApi> unreadableBody(final HttpMessageNotReadableException ex,
                                                   final HttpServletRequest request) {
        final Optional<DeferredItemType> deferred = deferredItemType(ex);
        if (deferred.isPresent()) {
            log.warn("[HU13] Pregunta con tipo diferido rechazada: {} en {}",
                    deferred.get(), request.getRequestURI());
            return error(TheoryErrorCode.THEORY_ITEM_TYPE_DEFERRED, "type: item.type.deferred",
                    Map.of("type", deferred.get().name()));
        }
        return error(HttpStatus.BAD_REQUEST, TheoryErrorCode.BAD_REQUEST,
                "el cuerpo no es un JSON valido o tiene un campo con el tipo equivocado", Map.of());
    }

    /**
     * Un parametro que no se pudo convertir al tipo esperado: por ejemplo un
     * {@code ?type=} que no es ninguno de los valores del enum.
     *
     * @param ex el error de conversion
     * @return 400 con el nombre del parametro y, si es un enum, los valores validos
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorApi> typeMismatch(final MethodArgumentTypeMismatchException ex) {
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("parameter", wireName(ex.getName()));
        final Class<?> required = ex.getRequiredType();
        if (required != null && required.isEnum()) {
            params.put("allowed", Arrays.stream(required.getEnumConstants()).map(Object::toString).toList());
        }
        return error(HttpStatus.BAD_REQUEST, TheoryErrorCode.BAD_REQUEST,
                wireName(ex.getName()) + ": valor invalido" + expectedValues(ex), params);
    }

    /**
     * Un parametro de la request que no cumple sus restricciones: por ejemplo un
     * {@code ?size=} fuera del rango 1..50 o un {@code ?page=} negativo (HU58).
     *
     * @param ex lo que junto Bean Validation sobre los parametros
     * @return 400 con cada parametro y su problema, en orden alfabetico para que sea estable
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorApi> invalidParams(final ConstraintViolationException ex) {
        final String problems = ex.getConstraintViolations().stream()
                .map(violation -> wireName(lastNode(violation.getPropertyPath())) + ": " + violation.getMessage())
                .sorted()
                .collect(Collectors.joining("; "));
        final List<FieldErrorApi> fields = ex.getConstraintViolations().stream()
                .map(violation -> ValidationErrors.of(wireName(lastNode(violation.getPropertyPath())), violation))
                .toList();
        return validation(problems, fields);
    }

    /**
     * Falta un parametro, un header o una parte del multipart obligatorios.
     *
     * @param ex el faltante
     * @return 400 nombrando lo que falta
     */
    @ExceptionHandler({MissingServletRequestParameterException.class, MissingRequestHeaderException.class,
            MissingServletRequestPartException.class})
    public ResponseEntity<ErrorApi> missingInput(final Exception ex) {
        final String name;
        if (ex instanceof MissingServletRequestParameterException param) {
            // El nombre tal como lo lee Spring (cohortId, o el que fija @RequestParam): es la query que se manda.
            name = param.getParameterName();
        } else if (ex instanceof MissingServletRequestPartException part) {
            // HU93: la parte de un multipart, como el archivo de la importacion.
            name = part.getRequestPartName();
        } else {
            name = ((MissingRequestHeaderException) ex).getHeaderName();
        }
        return validation(name + ": es obligatorio",
                List.of(new FieldErrorApi(name, ValidationErrors.REQUIRED, Map.of())));
    }

    /**
     * Un error que ya trae su status y su mensaje. Los headers del error se respetan: el 503 de
     * Cursos (HU23) lleva un {@code Retry-After} que quien nos llamo necesita.
     *
     * @param ex el error
     * @return el status, los headers y el mensaje del error
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorApi> withStatus(final ResponseStatusException ex) {
        if (ex instanceof OwnershipDeniedException || ex.getStatusCode().equals(HttpStatus.FORBIDDEN)) {
            meterRegistry.counter("teoricos.access.denied", "reason", RejectionCode.forbiddenReason(ex)).increment();
        }
        final RejectionCode resolved = RejectionCode.of(ex);
        return error(HttpStatus.valueOf(ex.getStatusCode().value()), ex.getHeaders(), resolved.code(), ex.getReason(),
                resolved.params(), RuleErrors.fieldsOf(ex));
    }

    /**
     * Rechazo tipado de la organizacion del contexto, compartido con el contrato de plataforma.
     *
     * @param ex el rechazo de organizacion
     * @return problema RFC 9457 con tipo absoluto
     */
    @ExceptionHandler(OrganizationContextException.class)
    public ResponseEntity<ErrorApi> organizationContext(final OrganizationContextException ex) {
        meterRegistry.counter("teoricos.access.denied", "reason", "organization").increment();
        final ErrorApi body = ProblemBody.of(clock.instant(), ex.status(), TheoryErrorCode.FORBIDDEN,
                ex.getMessage(), Map.of(), List.of(), ex.type());
        return ResponseEntity.status(ex.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
    }

    /**
     * Otro pedido modifico el mismo recurso entre la lectura y la escritura.
     *
     * @param ex      el error de la base
     * @param request el pedido
     * @return 409, para que quien llama relea y reintente
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorApi> concurrentChange(final OptimisticLockingFailureException ex,
                                                     final HttpServletRequest request) {
        log.warn("Choque de escritura en {}: {}", request.getRequestURI(), ex.getClass().getSimpleName());
        return error(HttpStatus.CONFLICT, TheoryErrorCode.CONFLICT,
                "otro pedido modifico el mismo recurso al mismo tiempo; volve a leerlo y reintenta", Map.of());
    }

    /**
     * La base rechazo la escritura por una restriccion: una clave repetida por dos pedidos
     * simultaneos, pero tambien una clave foranea o un CHECK que la validacion no llego a
     * ver. Desde aca no se sabe cual fue, asi que el mensaje no afirma que hubo concurrencia;
     * el caso que si se sabe (dos ediciones de una pregunta) tiene su propio mensaje en el
     * servicio. El detalle de la base, con nombres de tablas, queda solo en el log.
     *
     * @param ex      el error de la base
     * @param request el pedido
     * @return 409
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorApi> integrityViolation(final DataIntegrityViolationException ex,
                                                       final HttpServletRequest request) {
        log.warn("Restriccion de la base violada en {}: {}", request.getRequestURI(),
                ex.getMostSpecificCause().getMessage());
        return error(HttpStatus.CONFLICT, TheoryErrorCode.CONFLICT,
                "el pedido choca con datos que ya existen o con una regla de la base; relee el recurso y reintenta",
                Map.of());
    }

    /**
     * La fila que hay que bloquear estuvo tomada mas tiempo que el limite de espera.
     * Cortar antes que los 3 s del gateway evita contestar 503 mientras la
     * transaccion sigue viva.
     *
     * @param ex      el error de la base
     * @param request el pedido
     * @return 409, que se resuelve reintentando
     */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ErrorApi> busy(final PessimisticLockingFailureException ex,
                                         final HttpServletRequest request) {
        log.warn("Espera de bloqueo vencida en {}", request.getRequestURI());
        return error(HttpStatus.CONFLICT, TheoryErrorCode.CONFLICT,
                "el recurso esta ocupado por otro pedido; reintenta en unos segundos", Map.of());
    }

    /**
     * Una ruta que no existe.
     *
     * @param ex el error
     * @return 404
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorApi> noRoute(final NoResourceFoundException ex) {
        return error(HttpStatus.NOT_FOUND, TheoryErrorCode.ROUTE_NOT_FOUND, "no existe la ruta pedida", Map.of());
    }

    /**
     * Un metodo HTTP que la ruta no acepta.
     *
     * @param ex el error
     * @return 405, con el header {@code Allow} que pide la RFC 9110
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorApi> methodNotAllowed(final HttpRequestMethodNotSupportedException ex) {
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("method", ex.getMethod());
        final Set<HttpMethod> allowed = ex.getSupportedHttpMethods();
        if (allowed != null && !allowed.isEmpty()) {
            params.put("allowed", allowed.stream().map(HttpMethod::name).sorted().toList());
        }
        return error(HttpStatus.METHOD_NOT_ALLOWED, ex.getHeaders(), TheoryErrorCode.METHOD_NOT_ALLOWED,
                "la ruta no acepta el metodo " + ex.getMethod(), params, List.of());
    }

    /**
     * Un body en un formato que el endpoint no lee.
     *
     * @param ex el error
     * @return 415
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorApi> unsupportedMediaType(final HttpMediaTypeNotSupportedException ex) {
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, TheoryErrorCode.UNSUPPORTED_MEDIA_TYPE,
                "el cuerpo tiene que ser application/json", Map.of());
    }

    /**
     * HU93 (spike): un archivo que pasa el tope del multipart. Sin este handler, el de
     * {@link Exception} lo convertiria en 500, y no es un error del servicio sino del archivo.
     *
     * @param ex el rechazo del contenedor
     * @return 400 con el campo y el motivo, como el resto de los rechazos del archivo
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorApi> fileTooLarge(final MaxUploadSizeExceededException ex) {
        return withStatus(RuleErrors.fileTooLarge(ex));
    }

    /**
     * HU90 (H-22): un multipart que no se puede partir, por ejemplo con el boundary roto o ausente. Igual
     * que el tope de arriba, es un error del archivo y no del servicio. El tope tiene su propio handler,
     * que Spring prefiere por ser la excepcion mas especifica.
     *
     * @param ex el rechazo del resolver de multipart
     * @return 400 con el campo y el motivo, sin el detalle del contenedor
     */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ErrorApi> malformedMultipart(final MultipartException ex) {
        return withStatus(new FieldRuleViolationException(HttpStatus.BAD_REQUEST, ItemFileImportService.FILE_FIELD,
                "item_import.file.malformed"));
    }

    /**
     * Los rechazos de {@code @PreAuthorize} los contesta la cadena de seguridad
     * ({@code AccessDeniedResponse}), que distingue 401 de 403. Sin este handler, el de
     * {@link Exception} los atraparia primero y los convertiria en 500.
     *
     * @param ex el rechazo
     */
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    @SuppressWarnings("PMD.AvoidRethrowingException")
    public void securityRejection(final RuntimeException ex) {
        throw ex;
    }

    /**
     * Cualquier otro error. Los de Spring MVC ({@link ErrorResponse}: 406, 503 por timeout,
     * binding, ...) ya saben su status y sus headers, y se respetan: sin esto, todos los que
     * no tienen handler propio salian como 500. Un 5xx de Spring MVC (salvo el 503) es un
     * error nuestro y va como cualquier otro: 500 generico, con el detalle solo en el log.
     *
     * @param ex      el error
     * @param request el pedido
     * @return el status del error de Spring MVC, o 500
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorApi> unexpected(final Exception ex, final HttpServletRequest request) {
        if (ex instanceof ErrorResponse known && known.getStatusCode().is4xxClientError()) {
            log.warn("Pedido rechazado por Spring MVC en {}: {}", request.getRequestURI(), ex.getMessage());
            final HttpStatus status = HttpStatus.valueOf(known.getStatusCode().value());
            return error(status, known.getHeaders(), TheoryErrorCode.genericFor(status),
                    "el pedido no se puede atender tal como llego (" + status.getReasonPhrase() + ")", Map.of(),
                    List.of());
        }
        if (ex instanceof ErrorResponse known
                && known.getStatusCode().value() == HttpStatus.SERVICE_UNAVAILABLE.value()) {
            log.warn("Servicio no disponible en {}: {}", request.getRequestURI(), ex.getMessage());
            return error(HttpStatus.SERVICE_UNAVAILABLE, known.getHeaders(), TheoryErrorCode.SERVICE_UNAVAILABLE,
                    "el servicio no pudo responder a tiempo; reintenta en unos segundos", Map.of(), List.of());
        }
        log.error("Error no controlado en {}", request.getRequestURI(), ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, TheoryErrorCode.INTERNAL_ERROR,
                "ocurrio un error inesperado; si persiste, avisa con el X-Request-Id de esta respuesta", Map.of());
    }

    /**
     * El tipo diferido que hizo fallar la lectura, si fue eso: un valor que Jackson no
     * pudo convertir a {@link ItemType} y que nombra un {@link DeferredItemType}.
     *
     * @param ex el error de lectura
     * @return el tipo diferido, o vacio si el error es otro
     */
    private static Optional<DeferredItemType> deferredItemType(final HttpMessageNotReadableException ex) {
        for (Throwable cause = ex.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof InvalidFormatException invalid
                    && invalid.getTargetType() == ItemType.class
                    && invalid.getValue() instanceof String raw) {
                return DeferredItemType.named(raw);
            }
        }
        return Optional.empty();
    }

    private static String lastNode(final Path path) {
        String name = "";
        for (final Path.Node node : path) {
            name = node.getName();
        }
        return name;
    }

    /**
     * El nombre de un parametro como lo nombran el resto de los errores, en snake_case.
     *
     * <p>Los path variables se llaman en Java como el campo ({@code attemptId}), pero los
     * errores nombran los campos como viajan ({@code attempt_id}): un 400 que mezcle las
     * dos formas obliga al cliente a buscar el error por dos nombres. Se usa la misma
     * conversion que el JSON libre, para que haya una sola regla. Los headers no pasan por
     * aca: su nombre es el del header.</p>
     *
     * @param name el nombre del parametro en Java
     * @return el mismo nombre en snake_case
     */
    private static String wireName(final String name) {
        return ItemPayloadNormalizer.camelToSnake(name);
    }

    private static String expectedValues(final MethodArgumentTypeMismatchException ex) {
        final Class<?> required = ex.getRequiredType();
        if (required != null && required.isEnum()) {
            return ", esperado uno de " + Arrays.stream(required.getEnumConstants())
                    .map(Object::toString)
                    .collect(Collectors.joining(", "));
        }
        return "";
    }

    /**
     * Un 400 de validacion: {@code message} concatenado como siempre y un elemento de {@code errors} por campo.
     *
     * @param message el {@code message} con el formato {@code campo: codigo; ...}
     * @param fields  un error por campo, que se ordena por nombre para que el body sea estable
     * @return el 400 con {@code VALIDATION_ERROR}
     */
    private ResponseEntity<ErrorApi> validation(final String message, final List<FieldErrorApi> fields) {
        final List<FieldErrorApi> sorted = new ArrayList<>(fields);
        sorted.sort(Comparator.comparing(FieldErrorApi::field, Comparator.nullsFirst(Comparator.naturalOrder())));
        return error(HttpStatus.BAD_REQUEST, HttpHeaders.EMPTY, TheoryErrorCode.VALIDATION_ERROR, message, Map.of(),
                sorted);
    }

    private ResponseEntity<ErrorApi> error(final TheoryErrorCode code, final String message,
                                           final Map<String, Object> params) {
        return error(code.status(), HttpHeaders.EMPTY, code, message, params, List.of());
    }

    private ResponseEntity<ErrorApi> error(final HttpStatus status, final TheoryErrorCode code, final String message,
                                           final Map<String, Object> params) {
        return error(status, HttpHeaders.EMPTY, code, message, params, List.of());
    }

    private ResponseEntity<ErrorApi> error(final HttpStatus status, final HttpHeaders headers,
                                           final TheoryErrorCode code, final String message,
                                           final Map<String, Object> params, final List<FieldErrorApi> errors) {
        final ErrorApi body = ProblemBody.of(clock.instant(), status, code, message, params, errors);
        return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(body);
    }
}
