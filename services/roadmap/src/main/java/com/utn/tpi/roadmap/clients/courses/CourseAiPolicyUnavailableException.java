package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Courses no respondió la política de IA de la cohorte (#332).
 * Quien la consume decide: el gate falla cerrado con {@code ai_allowed=false}
 * y la consulta de autoría responde 503.
 */
public class CourseAiPolicyUnavailableException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error de indisponibilidad.
     * @param cause fallo de transporte o respuesta de error
     */
    public CourseAiPolicyUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, cause, "courses.ai-policy-unavailable");
    }
}
