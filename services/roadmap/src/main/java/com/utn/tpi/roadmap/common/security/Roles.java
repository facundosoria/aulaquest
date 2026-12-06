package com.utn.tpi.roadmap.common.security;

/**
 * Valores de {@code X-User-Roles} del contrato con el Gateway.
 * Micro usa ADMIN, PROFESSOR y STUDENT; MANAGER y MS sin uso.
 * Pendiente #8: equivalencias finas, no asumir permisos.
 */
public final class Roles {

    /** Dueño de la plataforma, acceso total. */
    public static final String ADMIN = "ADMIN";

    /** Crea, modifica y da de baja todo lo de sus cursos. */
    public static final String COURSE_PROFESSOR = "PROFESSOR";

    /** Gestor de la plataforma: edita el roadmap de cualquier curso, como ADMIN. */
    public static final String GESTOR = "GESTOR";

    /** Alumno inscripto en el curso. */
    public static final String STUDENT = "STUDENT";

    /**
     * Allows UUID human principals and excludes service identities.
     */
    public static final String PERSONS_ONLY = "authentication.principal instanceof T(java.util.UUID)";

    /** Clase de constantes. */
    private Roles() {
    }

    /**
     * Evalúa si el actor autenticado tiene rol ADMIN o GESTOR.
     * @param authentication identidad de seguridad provista
     * @return true si tiene rol ADMIN o GESTOR
     */
    public static boolean isPlatformStaff(org.springframework.security.core.Authentication authentication) {
        return authentication != null
                && authentication.getAuthorities().stream()
                        .anyMatch(authority -> ("ROLE_" + ADMIN).equals(authority.getAuthority())
                                || ("ROLE_" + GESTOR).equals(authority.getAuthority()));
    }
}
