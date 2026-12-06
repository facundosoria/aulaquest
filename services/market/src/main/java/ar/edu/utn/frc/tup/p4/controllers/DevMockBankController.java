package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.impl.MockBankBalances;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankDeactivationSimulator;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ProfileEnvironmentGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.dev.MockBankBalanceResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.dev.MockBankCreditRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.dev.MockBankDeactivationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.dev.MockBankDeactivationResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.dev.MockBankSetBalanceRequestDto;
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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Dev-only "god mode" over the in-memory mock Bank: lets the authenticated
 * caller read, credit and set their own coin balance in a course, so purchases
 * can be tried locally (including insufficient funds) without restarting. It
 * also simulates that Accounting deactivated the caller's account, releasing
 * their pending holds (US-9472 T06).
 *
 * <p><strong>Dev-only:</strong> registered solely with the {@code dev}
 * profile (US-9727 T03) and
 * {@code market.messaging.transport=mock} (the dev default), the condition of
 * {@link MockBankBalances}. In {@code prod}, or in {@code dev} with
 * {@code kafka}, these routes do not
 * exist and answer 404.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/dev/mock-bank/balance")
@Profile(ProfileEnvironmentGuard.DEV_PROFILE)
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
@Tag(name = "Dev Mock Bank",
        description = "Solo desarrollo: manipula el saldo del Banco simulado del usuario autenticado")
public class DevMockBankController {

    /**
     * OpenAPI response code of a successful call.
     */
    private static final String OK_CODE = "200";

    /**
     * OpenAPI response code of an invalid request.
     */
    private static final String BAD_REQUEST_CODE = "400";

    /**
     * Mock Bank balances shared with the simulated hold client.
     */
    private final MockBankBalances balances;

    /**
     * Simulator that releases the holds of a deactivated account.
     */
    private final MockBankDeactivationSimulator deactivationSimulator;

    /**
     * Reads the caller's available balance in a course.
     *
     * @param courseId course whose balance is read
     * @param authentication principal built by the gateway identity filter
     * @return the caller's balance
     */
    @Operation(
            summary = "Consultar mi saldo simulado (solo dev)",
            description = "Devuelve las monedas disponibles del usuario autenticado en el curso. "
                    + "Si no tiene un saldo finito responde balance null y unlimited true."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_CODE,
                    description = "Saldo recuperado con éxito",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = MockBankBalanceResponseDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_CODE,
                    description = "Falta el parámetro obligatorio course_id",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            )
    })
    @GetMapping
    public ResponseEntity<MockBankBalanceResponseDto> getBalance(
            @Parameter(description = "Identificador del curso-cohorte", required = true, example = "COURSE_PROG4_2026")
            @RequestParam("course_id") String courseId,
            Authentication authentication) {
        if (courseId.isBlank()) {
            throw new InvalidRequestException("course_id", "El course_id es obligatorio",
                    MarketErrorCode.VALIDATION_REQUIRED, Map.of());
        }
        return ResponseEntity.ok(view(authentication.getName(), courseId));
    }

    /**
     * Adds coins to the caller's balance in a course.
     *
     * @param request course and amount to add
     * @param authentication principal built by the gateway identity filter
     * @return the caller's balance after the credit
     */
    @Operation(
            summary = "Acreditar monedas al saldo simulado (solo dev)",
            description = "Suma monedas al saldo del usuario autenticado. Si era ilimitado, parte de cero."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_CODE,
                    description = "Saldo actualizado",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = MockBankBalanceResponseDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_CODE,
                    description = "El monto no es mayor a cero o falta course_id",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            )
    })
    @PostMapping(value = "/credit", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<MockBankBalanceResponseDto> credit(
            @Valid @RequestBody MockBankCreditRequestDto request,
            Authentication authentication) {
        balances.credit(authentication.getName(), request.courseId(), request.amount());
        return ResponseEntity.ok(view(authentication.getName(), request.courseId()));
    }

    /**
     * Sets the caller's available balance in a course to an exact value.
     *
     * @param request course and exact balance
     * @param authentication principal built by the gateway identity filter
     * @return the caller's balance after the change
     */
    @Operation(
            summary = "Fijar el saldo simulado (solo dev)",
            description = "Establece exactamente las monedas disponibles del usuario autenticado. "
                    + "Con 0 sirve para probar fondos insuficientes."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_CODE,
                    description = "Saldo actualizado",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = MockBankBalanceResponseDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_CODE,
                    description = "El saldo es negativo o falta course_id",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            )
    })
    @PutMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<MockBankBalanceResponseDto> updateBalance(
            @Valid @RequestBody MockBankSetBalanceRequestDto request,
            Authentication authentication) {
        balances.setBalance(authentication.getName(), request.courseId(), request.balance());
        return ResponseEntity.ok(view(authentication.getName(), request.courseId()));
    }

    /**
     * Simulates that Accounting deactivated the caller's account in a course:
     * releases every pending hold of the account with an uncorrelated
     * {@code HOLD_RELEASED} (US-9472 T06).
     *
     * @param request the course of the account
     * @param authentication the authenticated caller
     * @return the released holds and the resulting balance
     */
    @Operation(
            summary = "Simular la baja de mi cuenta en un curso (solo dev)",
            description = "Libera todos los holds pendientes del usuario autenticado en el curso, como hace "
                    + "Accounting con ACCOUNT_DEACTIVATED, y emite un HOLD_RELEASED sin correlation_id por cada uno."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_CODE,
                    description = "Holds liberados y saldo resultante",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = MockBankDeactivationResponseDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = BAD_REQUEST_CODE,
                    description = "Falta course_id",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            )
    })
    @PostMapping(value = "/account-deactivation", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<MockBankDeactivationResponseDto> deactivateAccount(
            @Valid @RequestBody MockBankDeactivationRequestDto request,
            Authentication authentication) {
        String studentId = authentication.getName();
        List<String> released = deactivationSimulator.deactivateAccount(studentId, request.courseId());
        BigDecimal balance = balances.balanceOf(studentId, request.courseId()).orElse(null);
        return ResponseEntity.ok(new MockBankDeactivationResponseDto(studentId, request.courseId(), released,
                balance, balance == null));
    }

    /**
     * Builds the response from the current balance of the pair.
     *
     * @param studentId caller identifier
     * @param courseId course identifier
     * @return balance view; {@code unlimited} when no finite balance applies
     */
    private MockBankBalanceResponseDto view(String studentId, String courseId) {
        BigDecimal balance = balances.balanceOf(studentId, courseId).orElse(null);
        return new MockBankBalanceResponseDto(studentId, courseId, balance, balance == null);
    }
}
