package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adapter for direct corrector callbacks.
 * The shared HMAC filter authenticates these requests.
 */
@RestController
@RequestMapping("${app.api.attempts-path}")
public class CorrectionCallbackController {
    /** Academic completion use case. */
    private final AttemptCompletionService completion;

    /** Creates the callback HTTP adapter.
     * @param completionService academic completion use case
     */
    public CorrectionCallbackController(AttemptCompletionService completionService) {
        completion = completionService;
    }

    /** Receives an academic correction result.
     * @param attemptId attempt being corrected
     * @param request validated callback result
     * @return empty success response for an applied, deferred, or duplicate callback
     */
    @PostMapping("/{intentoId}/resultado")
    @Operation(operationId = "receiveResult", summary = "Receive a correction result callback",
            description = "Applies the corrector score to a SUBMITTED attempt and computes the verdict. "
                    + "Idempotent by claveIdempotencia; authenticated with HMAC-SHA256.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Result applied or callback already processed"),
            @ApiResponse(responseCode = "400", description = "Invalid callback body", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid HMAC signature", content = @Content),
            @ApiResponse(responseCode = "404", description = "Attempt does not exist", content = @Content),
            @ApiResponse(responseCode = "409", description = "Attempt cannot receive this result", content = @Content)
    })
    public ResponseEntity<Void> receiveResult(
            @PathVariable("intentoId") UUID attemptId,
            @Valid @RequestBody ResultadoCorreccionRequest request) {
        if (completion.deferIfAwaitingFinalization(attemptId, request)) {
            return ResponseEntity.ok().build();
        }
        completion.process(attemptId, request);
        return ResponseEntity.ok().build();
    }
}
