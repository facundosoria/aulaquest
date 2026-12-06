package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** SEG-06: contrato comun de indisponibilidad al consultar pertenencia en Cursos. */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@ApiResponse(responseCode = "503", description = "No se pudo confirmar la pertenencia en Cursos; reintentar tras la espera indicada",
        headers = @Header(name = "Retry-After", description = "Segundos de espera antes de reintentar",
                schema = @Schema(type = "string", pattern = "^[0-9]+$")),
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ErrorApi.class)))
public @interface CoursesUnavailableResponse {
}
