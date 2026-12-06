package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("US-5214: UserRole parsea X-User-Roles y las autoridades de forma exacta")
class UserRoleTest {

    @Test
    @DisplayName("Las formas con y sin ROLE_ son equivalentes")
    void fromHeader_acceptsBareAndPrefixedForms() {
        assertThat(UserRole.fromHeader("ROLE_PROFESSOR, ADMIN"))
                .containsExactlyInAnyOrder(UserRole.PROFESSOR, UserRole.ADMIN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NOT_ADMIN", "ADMINS", "SYSTEMS", "MSX", "ROLE_NOT_ADMIN", "GESTORA", "NOT_PROFESSOR"})
    @DisplayName("Un valor que solo contiene el nombre de un rol no otorga nada")
    void fromHeader_ignoresSubstringValues(String header) {
        assertThat(UserRole.fromHeader(header)).isEmpty();
    }

    @Test
    @DisplayName("La comparación distingue mayúsculas")
    void fromHeader_isCaseSensitive() {
        assertThat(UserRole.fromHeader("admin, Professor")).isEmpty();
    }

    @Test
    @DisplayName("Solo se quita un prefijo ROLE_")
    void fromHeader_stripsOnlyOnePrefix() {
        assertThat(UserRole.fromHeader("ROLE_ROLE_ADMIN")).isEmpty();
    }

    @Test
    @DisplayName("Se conservan los roles conocidos y se descartan los desconocidos")
    void fromHeader_keepsKnownAndDropsUnknown() {
        assertThat(UserRole.fromHeader("NOT_ADMIN, STUDENT, , FOO")).containsExactly(UserRole.STUDENT);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", " , ,"})
    @DisplayName("Una cabecera nula o en blanco da un conjunto vacío")
    void fromHeader_returnsEmptyForNullAndBlank(String header) {
        assertThat(UserRole.fromHeader(header)).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("Los duplicados se colapsan")
    void fromHeader_collapsesDuplicates() {
        assertThat(UserRole.fromHeader("ADMIN, ROLE_ADMIN")).containsExactly(UserRole.ADMIN);
    }

    @Test
    @DisplayName("El enum tiene exactamente los cinco roles de DEC-006")
    void values_areTheFiveDec006Roles() {
        assertThat(UserRole.values()).containsExactly(
                UserRole.STUDENT, UserRole.PROFESSOR, UserRole.ADMIN, UserRole.GESTOR, UserRole.MS);
    }

    @Test
    @DisplayName("La autoridad es ROLE_ seguido del nombre")
    void authority_prefixesName() {
        assertThat(UserRole.PROFESSOR.authority()).isEqualTo("ROLE_PROFESSOR");
    }

    @Test
    @DisplayName("hasAny es verdadero solo si comparten al menos un rol")
    void hasAny_requiresACommonRole() {
        Set<UserRole> administrative = EnumSet.of(UserRole.ADMIN, UserRole.GESTOR, UserRole.MS);

        assertThat(UserRole.hasAny(EnumSet.of(UserRole.PROFESSOR, UserRole.MS), administrative)).isTrue();
        assertThat(UserRole.hasAny(EnumSet.of(UserRole.PROFESSOR), administrative)).isFalse();
        assertThat(UserRole.hasAny(Set.of(), administrative)).isFalse();
    }

    @Test
    @DisplayName("US-5214 T02: un servicio con el ámbito MS es MS; los demás ámbitos se ignoran")
    void fromAuthorities_mapsServiceMs() {
        assertThat(UserRole.fromAuthorities(authorities("ROLE_MS", "market.catalog.read")))
                .containsExactly(UserRole.MS);
    }

    @Test
    @DisplayName("US-5214 T02: las autoridades de usuario se convierten una a una")
    void fromAuthorities_mapsUserRoles() {
        assertThat(UserRole.fromAuthorities(authorities("ROLE_PROFESSOR", "ROLE_ADMIN", "ROLE_ADMIN")))
                .containsExactlyInAnyOrder(UserRole.PROFESSOR, UserRole.ADMIN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "ROLE_ROLE_ADMIN", "ROLE_admin", "ROLE_NOT_ADMIN", "ROLE_"})
    @DisplayName("US-5214 T02: una autoridad que no es exactamente ROLE_<rol> no otorga nada")
    void fromAuthorities_ignoresNonExactAuthorities(String authority) {
        assertThat(UserRole.fromAuthorities(authorities(authority))).isEmpty();
    }

    @Test
    @DisplayName("US-5214 T02: sin autoridades no hay roles")
    void fromAuthorities_returnsEmptyForNullAndEmpty() {
        assertThat(UserRole.fromAuthorities(null)).isEmpty();
        assertThat(UserRole.fromAuthorities(List.of())).isEmpty();
        assertThat(UserRole.fromAuthorities(Arrays.asList(null, new SimpleGrantedAuthority("ROLE_GESTOR"))))
                .containsExactly(UserRole.GESTOR);
    }

    private static List<GrantedAuthority> authorities(String... names) {
        return Arrays.stream(names).<GrantedAuthority>map(SimpleGrantedAuthority::new).toList();
    }
}
