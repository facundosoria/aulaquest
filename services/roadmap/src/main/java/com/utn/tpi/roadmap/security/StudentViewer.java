package com.utn.tpi.roadmap.security;

import org.springframework.security.core.Authentication;

import java.util.Optional;
import java.util.UUID;

/**
 * Reconoce al alumno que consulta lo suyo (HU-44, T-44.2). La vista por
 * comisión solo aplica a ese caso: quien además tiene permisos de staff sigue
 * viendo la respuesta completa.
 */
public final class StudentViewer {

    private StudentViewer() {
    }

    /**
     * Alumno autenticado, si consulta solo como alumno.
     * @param authentication identidad que dejó el filtro del Gateway; puede ser null
     * @param access resolución de permisos de la request
     * @return el id del alumno; vacío para staff, servicios o pedidos sin identidad
     */
    public static Optional<UUID> idOf(Authentication authentication, PlatformAccess access) {
        if (access == null || authentication == null
                || !(authentication.getPrincipal() instanceof UUID studentId)) {
            return Optional.empty();
        }
        boolean student = access.isStudentSelf();
        boolean staff = access.isPlatformStaff() || access.isGraphEditor();
        return student && !staff ? Optional.of(studentId) : Optional.empty();
    }
}
