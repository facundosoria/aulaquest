package ar.edu.utn.frc.tup.p4.models.enums;

import org.springframework.security.core.GrantedAuthority;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * User roles the API Gateway propagates in {@code X-User-Roles} (DEC-006).
 *
 * <p>This is the only parser of that header, and only the gateway identity
 * filter calls it, to build the authorities of a user principal (US-5214
 * T01). Every role check in the services reads those authorities back
 * through {@link #fromAuthorities(Collection)}, so both authorization layers
 * see the same roles and a service principal is recognised by its {@code MS}
 * scope (US-5214 T02, T05).</p>
 */
public enum UserRole {

    /**
     * Student enrolled in a course; buys from the storefront.
     */
    STUDENT,

    /**
     * Professor who manages the catalog of the courses they teach.
     */
    PROFESSOR,

    /**
     * Platform administrator.
     */
    ADMIN,

    /**
     * Platform manager, with the same catalog privileges as an administrator.
     */
    GESTOR,

    /**
     * Another microservice acting with platform privileges.
     */
    MS;

    /**
     * Spring Security prefix for role authorities.
     */
    public static final String ROLE_PREFIX = "ROLE_";

    /**
     * Separator between the roles of the header.
     */
    private static final String SEPARATOR = ",";

    /**
     * Exact, case-sensitive lookup from role name to role.
     */
    private static final Map<String, UserRole> BY_NAME = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(Enum::name, Function.identity()));

    /**
     * Returns the Spring Security authority for this role.
     *
     * @return {@code ROLE_} followed by the role name
     */
    public String authority() {
        return ROLE_PREFIX + name();
    }

    /**
     * Parses a comma-separated roles header with exact matching.
     *
     * <p>Each part is trimmed and loses at most one leading {@code ROLE_};
     * it is kept only if the rest equals a role name exactly, with the same
     * case. Unknown and empty parts are ignored, so a value that merely
     * contains a role name (for example {@code NOT_ADMIN}) grants nothing.</p>
     *
     * @param header raw {@code X-User-Roles} value, may be {@code null}
     * @return the roles found, never {@code null}
     */
    public static Set<UserRole> fromHeader(String header) {
        if (header == null || header.isBlank()) {
            return Collections.emptySet();
        }
        Set<UserRole> roles = EnumSet.noneOf(UserRole.class);
        for (String part : header.split(SEPARATOR)) {
            UserRole role = BY_NAME.get(withoutPrefix(part.trim()));
            if (role != null) {
                roles.add(role);
            }
        }
        return Collections.unmodifiableSet(roles);
    }

    /**
     * Reads the roles of an authenticated principal from its granted
     * authorities (US-5214 T02).
     *
     * <p>Only an authority equal to {@code ROLE_} followed by a role name,
     * with the same case, counts; the gateway identity filter already built
     * those from {@code X-User-Roles} or, for a service, from the {@code MS}
     * scope. Any other authority, such as a service scope, is ignored, and no
     * second prefix is removed.</p>
     *
     * @param authorities authorities of the principal, may be {@code null}
     * @return the roles found, never {@code null}
     */
    public static Set<UserRole> fromAuthorities(Collection<? extends GrantedAuthority> authorities) {
        if (authorities == null || authorities.isEmpty()) {
            return Collections.emptySet();
        }
        Set<UserRole> roles = EnumSet.noneOf(UserRole.class);
        for (GrantedAuthority authority : authorities) {
            String name = authority == null ? null : authority.getAuthority();
            if (name != null && name.startsWith(ROLE_PREFIX)) {
                UserRole role = BY_NAME.get(name.substring(ROLE_PREFIX.length()));
                if (role != null) {
                    roles.add(role);
                }
            }
        }
        return Collections.unmodifiableSet(roles);
    }

    /**
     * Tells whether two role sets share at least one role.
     *
     * @param roles roles the user holds
     * @param wanted roles any of which is enough
     * @return {@code true} when at least one role is in both sets
     */
    public static boolean hasAny(Set<UserRole> roles, Set<UserRole> wanted) {
        return !Collections.disjoint(roles, wanted);
    }

    /**
     * Removes one leading {@link #ROLE_PREFIX}, if present.
     *
     * @param part trimmed header part
     * @return the part without its first prefix
     */
    private static String withoutPrefix(String part) {
        return part.startsWith(ROLE_PREFIX) ? part.substring(ROLE_PREFIX.length()) : part;
    }
}
