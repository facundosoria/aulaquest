package com.utn.tpi.roadmap.controllers;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Endpoint publico de diagnostico y verificacion
 * de conectividad para el API Gateway y la plataforma.
 */
@RestController
@RequestMapping("${app.api.public-path}")
@Tag(name = "Ping", description = "Verificacion de conectividad del servicio")
public class PingController {

    /**
     * Responde HTTP 200 con el estado basico del servicio.
     * Requerido por el script de verificacion de la plataforma.
     * @return mapa con el estado UP
     */
    @GetMapping("/ping")
    @Operation(summary = "Ping de conectividad para el Gateway y plataforma")
    public ResponseEntity<Map<String, String>> ping() {
        return ResponseEntity.ok(Map.of("status", "UP"));
    }
}
