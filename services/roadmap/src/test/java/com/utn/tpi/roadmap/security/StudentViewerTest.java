package com.utn.tpi.roadmap.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** HU-44 (T-44.2): quién consulta como alumno y recibe la vista por comisión. */
class StudentViewerTest {

    private final UUID userId = UUID.randomUUID();

    private static Authentication authenticated(Object principal, String... roles) {
        return new UsernamePasswordAuthenticationToken(principal, null,
                Arrays.stream(roles).map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList());
    }

    private static PlatformAccess access(boolean student, boolean platformStaff, boolean graphEditor) {
        return new PlatformAccess(null) {
            @Override
            public boolean isStudentSelf() {
                return student;
            }

            @Override
            public boolean isPlatformStaff() {
                return platformStaff;
            }

            @Override
            public boolean isGraphEditor() {
                return graphEditor;
            }
        };
    }

    @Test
    @DisplayName("un alumno es reconocido por su id")
    void recognizesAStudent() {
        assertThat(StudentViewer.idOf(authenticated(userId), access(true, false, false))).contains(userId);
    }

    @Test
    @DisplayName("profesor, gestor y admin no reciben la vista por comisión")
    void staffIsNotAStudentViewer() {
        assertThat(StudentViewer.idOf(authenticated(userId), access(false, false, true))).isEmpty();
        assertThat(StudentViewer.idOf(authenticated(userId), access(false, true, false))).isEmpty();
    }

    @Test
    @DisplayName("quien además de alumno tiene permisos de staff conserva la vista completa")
    void aStudentWhoIsAlsoStaffKeepsTheFullView() {
        assertThat(StudentViewer.idOf(authenticated(userId), access(true, false, true))).isEmpty();
        assertThat(StudentViewer.idOf(authenticated(userId), access(true, true, false))).isEmpty();
    }

    @Test
    @DisplayName("sin identidad, o con un principal que no es un usuario, no hay alumno")
    void withoutAUserIdentityThereIsNoStudent() {
        assertThat(StudentViewer.idOf(null, access(true, false, false))).isEmpty();
        assertThat(StudentViewer.idOf(authenticated("roadmap-service"), access(true, false, false))).isEmpty();
    }
}
