package ar.edu.utn.frc.tup.p4.community.controllers;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ruta publica que la plataforma usa para verificar el onboarding del micro
 * (scripts/verify-onboarding.sh en tpi-system-compose golpea
 * /api/community/public/ping a traves del gateway y espera un 200).
 */
@RestController
@RequestMapping("${app.api.public-path}")
public class PingController {

    /**
     * Responde que el servicio esta arriba.
     * @return el identificador del servicio y su estado
     */
    @GetMapping("/ping")
    public final Map<String, String> ping() {
        return Map.of("service", "community-service", "status", "UP");
    }
}
