package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageFeedbackQueryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageFeedbackResponse;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.CallerRoles;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Formative feedback on AI usage in a closed attempt. */
@RestController
@RequestMapping("${app.api.private-path}/attempts")
@RequiredArgsConstructor
public class AiUsageFeedbackController {

    /** Consulta autorizada. */
    private final AiUsageFeedbackQueryService service;

    /**
     * Lee el feedback de uso de IA de un intento cerrado.
     * @param attemptId el intento
     * @param authentication el alumno o el docente autenticado
     * @param response política de caché privada, también en los errores
     * @return el feedback, o 404 sin revelar datos de otro alumno
     */
    @GetMapping("/{attemptId}/ai-usage-feedback")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.correction.read", legacyRoles = {"STUDENT", "PROFESSOR"})
    @Operation(summary = "Read the formative AI-use feedback of a closed attempt",
            description = "Student owner or teacher of the course. Counts and feedback codes only: no patterns, "
                    + "turns, thresholds, similarity or integrity signals. It never changes the grade. 404 when "
                    + "the attempt is open, belongs to another student or does not exist.")
    public ResponseEntity<AiUsageFeedbackResponse> find(@PathVariable String attemptId,
            Authentication authentication, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return service.find(attemptId, authentication.getName(), CallerRoles.isStudentOnly(authentication))
                .map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }
}
