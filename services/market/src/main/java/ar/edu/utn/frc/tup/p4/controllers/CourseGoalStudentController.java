package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionResponseDto;
import ar.edu.utn.frc.tup.p4.services.GoalContributionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;

/**
 * Controller providing the student endpoints on a course's collective goals
 * (US-9473, Taiga #9533).
 *
 * <p>Stays thin: the role gate, body validation and the gateway identity
 * live here, while the Cursos guards, the idempotency and the business rules
 * live in {@link GoalContributionService}.</p>
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/goals")
@RequiredArgsConstructor
@Tag(name = "Student Goals",
        description = "Endpoints del alumno sobre las metas colectivas de su curso (US-9473)")
public class CourseGoalStudentController {

    /** JSON media type of the success response. */
    private static final String APPLICATION_JSON_MEDIA_TYPE = "application/json";

    /** RFC 9457 problem+json media type, reused across error response docs. */
    private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";

    /** Service running a student's contribution to a collective goal. */
    private final GoalContributionService goalContributionService;

    /**
     * Contributes coins to an open collective goal of the course (US-9473).
     *
     * @param courseId course cohort identifier
     * @param goalId collective goal identifier
     * @param request requested amount and idempotency key
     * @param userId requesting student ID injected by the API Gateway
     * @param organizationId organization of the caller, from the gateway
     * @return 202 Accepted with the effective amount and the goal progress
     */
    @Operation(
            summary = "Aportar monedas a una meta colectiva",
            description = "El backend recorta el aporte al menor entre lo pedido, lo que le queda al alumno de "
                    + "su tope y lo que le falta a la meta (D13). El mínimo vale solo para el primer aporte y el "
                    + "último queda exento (D14). Cada alumno tiene un solo aporte en curso (D15) y los aportes "
                    + "no se retiran (D7). El 202 muestra el aporte en curso (HOLD_REQUESTED o "
                    + "INCREASE_REQUESTED): Accounting lo confirma después. Repetir la misma idempotency_key con "
                    + "el mismo cuerpo devuelve la misma respuesta."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "202",
                    description = "Aporte aceptado con el monto real y el progreso de la meta",
                    content = @Content(
                            mediaType = APPLICATION_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = GoalContributionResponseDto.class))
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Cuerpo inválido (amount ausente, no positivo, con decimales o de más de 10 "
                            + "dígitos; idempotency_key vacía o de más de 100 caracteres), falta X-User-Id, el "
                            + "goalId no es numérico, o el primer aporte está por debajo del mínimo de la meta "
                            + "(contribution-below-minimum)",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                            ref = OpenApiExamples.BAD_REQUEST_400_REF),
                                    @ExampleObject(name = "Aporte por debajo del mínimo",
                                            ref = OpenApiExamples.CONTRIBUTION_BELOW_MINIMUM_400_REF)
                            })
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "La petición no trae identidad validada por el Gateway",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "El usuario no tiene rol STUDENT (access-denied), el alumno no está "
                            + "matriculado en el curso o se dio de baja (student-not-enrolled), o el Mercado del "
                            + "curso no está habilitado (COURSE_MARKET_DISABLED)",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = "Alumno no matriculado o dado de baja",
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = "Mercado deshabilitado",
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            })
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "La meta colectiva no existe, fue borrada o pertenece a otro curso",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = "Meta no encontrada",
                                    ref = OpenApiExamples.GOAL_NOT_FOUND_404_REF))
            ),
            @ApiResponse(
                    responseCode = "409",
                    description = "La meta no está abierta, ya alcanzó su monto, el alumno tiene un aporte en "
                            + "curso, alcanzó su tope, ya pagó la cuota fija, o la idempotency_key ya se usó "
                            + "para un aporte distinto",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = "Meta no abierta",
                                            ref = OpenApiExamples.GOAL_NOT_OPEN_409_REF),
                                    @ExampleObject(name = "Meta ya cumplida",
                                            ref = OpenApiExamples.GOAL_ALREADY_FUNDED_409_REF),
                                    @ExampleObject(name = "Aporte en curso",
                                            ref = OpenApiExamples.CONTRIBUTION_IN_PROGRESS_409_REF),
                                    @ExampleObject(name = "Tope por alumno alcanzado",
                                            ref = OpenApiExamples.CONTRIBUTION_ABOVE_STUDENT_MAX_409_REF),
                                    @ExampleObject(name = "Cuota fija ya pagada",
                                            ref = OpenApiExamples.FIXED_CONTRIBUTION_ALREADY_MADE_409_REF),
                                    @ExampleObject(name = "Clave de idempotencia reutilizada",
                                            ref = OpenApiExamples.CONTRIBUTION_IDEMPOTENCY_CONFLICT_409_REF)
                            })
            ),
            @ApiResponse(
                    responseCode = "503",
                    description = "El servicio de cursos no está disponible (type course-service-unavailable)",
                    content = @Content(
                            mediaType = PROBLEM_JSON_MEDIA_TYPE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF))
            )
    })
    @RequirePermission(value = MarketPermissions.GOAL_CONTRIBUTE, legacyRoles = {"STUDENT"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping(value = "/{goalId}/contributions", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<GoalContributionResponseDto> contribute(
            @Parameter(description = "Identificador del curso-cohorte", required = true, example = "COURSE_PROG4_2026")
            @PathVariable String courseId,
            @Parameter(description = "Identificador de la meta colectiva", required = true, example = "1")
            @PathVariable Long goalId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(
                            examples = @ExampleObject(
                                    name = "Ejemplo de aporte",
                                    value = "{\n"
                                            + "  \"amount\": 200,\n"
                                            + "  \"idempotency_key\": \"9f8a84a3-7bf1-4e8c-9c3f-9189bfa8102d\"\n"
                                            + "}"
                            )
                    )
            )
            @Valid @RequestBody GoalContributionRequestDto request,
            @Parameter(description = "ID del alumno inyectado por el API Gateway", example = "usr-student-001")
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId) {
        GoalContributionResponseDto response = goalContributionService.contribute(organizationId, courseId, goalId, userId, request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }
}
