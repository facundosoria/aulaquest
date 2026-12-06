package com.utn.tpi.roadmap.support;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

/**
 * Lee por reflexión cómo se autoriza cada endpoint de los controllers, para compararlo con la matriz
 * rol → permiso ({@code permission-matrix.csv}).
 */
public final class ControllerPermissions {

    /** Paquete que se escanea. */
    private static final String CONTROLLERS = "com.utn.tpi.roadmap.controllers";

    /** Prefijo de las rutas privadas, definido en {@code app.api.private-path}. */
    private static final String PRIVATE_PATH = "${app.api.private-path}";

    /** Prefijo de las rutas públicas, definido en {@code app.api.public-path}. */
    private static final String PUBLIC_PATH = "${app.api.public-path}";

    /** Marca de un endpoint cuyo acceso lo decide {@code SecurityConfig} y no una anotación. */
    public static final String SECURITY_CONFIG = "SecurityConfig";

    /** Marca de un endpoint protegido con {@code @PreAuthorize} en vez de un permiso. */
    public static final String PRE_AUTHORIZE = "PreAuthorize";

    /** Valor de {@code http} para los chequeos que no son un endpoint. */
    public static final String IN_CODE = "CHECK";

    private ControllerPermissions() {
    }

    /**
     * Un endpoint con la forma en que se autoriza.
     *
     * @param http método HTTP
     * @param path ruta relativa a {@code /api/roadmap}
     * @param handler {@code Controller#metodo}
     * @param access código de permiso, {@link #PRE_AUTHORIZE} o {@link #SECURITY_CONFIG}
     * @param roles roles que pasan mientras {@code authz.mode=off} ({@code legacyRoles}), ordenados
     */
    public record Endpoint(String http, String path, String handler, String access, List<String> roles) {

        /** Clave estable para cruzar con la matriz. */
        public String key() {
            return http + " " + path;
        }

        /** Línea del CSV de la matriz. */
        public String toCsv() {
            return String.join(";", http, path, handler, access, String.join("|", roles));
        }
    }

    /**
     * Escanea todos los controllers REST.
     *
     * @return endpoints ordenados por controller, ruta y método HTTP
     */
    public static List<Endpoint> scan() {
        List<Endpoint> endpoints = new ArrayList<>();
        for (Class<?> controller : controllers()) {
            endpoints.addAll(endpointsOf(controller));
        }
        endpoints.addAll(inCodeChecks());
        endpoints.sort(Comparator.comparing(Endpoint::handler));
        return endpoints;
    }

    /**
     * Clases y métodos de autorización que el proxy de {@code authz-starter} no puede interceptar por ser
     * {@code final}: sin proxy el permiso no se evalúa y el handler corre con los campos sin inicializar.
     *
     * @return {@code Clase} o {@code Clase#metodo}, vacío si no hay ninguno
     */
    public static List<String> finalAuthorizationTargets() {
        List<Class<?>> targets = new ArrayList<>(controllers());
        targets.add(RoadmapAuthorizationService.class);
        List<String> found = new ArrayList<>();
        for (Class<?> target : targets) {
            if (Modifier.isFinal(target.getModifiers())) {
                found.add(target.getSimpleName());
            }
            for (Method method : target.getDeclaredMethods()) {
                boolean guarded = method.isAnnotationPresent(RequirePermission.class)
                        || AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class) != null;
                if (guarded && Modifier.isFinal(method.getModifiers())) {
                    found.add(target.getSimpleName() + "#" + method.getName());
                }
            }
        }
        return found;
    }

    /**
     * {@code @PreAuthorize} de los controllers que todavía deciden por rol ({@code hasRole}/{@code hasAnyRole}):
     * el acceso por persona se declara con {@code @RequirePermission}.
     *
     * @return {@code Clase} o {@code Clase#metodo} con su expresión, vacío si no hay ninguno
     */
    public static List<String> roleBasedPreAuthorize() {
        List<String> found = new ArrayList<>();
        for (Class<?> controller : controllers()) {
            addIfRoleBased(found, controller.getSimpleName(), controller.getAnnotation(PreAuthorize.class));
            for (Method method : controller.getDeclaredMethods()) {
                addIfRoleBased(found, controller.getSimpleName() + "#" + method.getName(),
                        method.getAnnotation(PreAuthorize.class));
            }
        }
        return found;
    }

    private static void addIfRoleBased(List<String> found, String where, PreAuthorize rule) {
        if (rule != null && (rule.value().contains("hasRole") || rule.value().contains("hasAnyRole"))) {
            found.add(where + ": " + rule.value());
        }
    }

    private static List<Class<?>> controllers() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        return scanner.findCandidateComponents(CONTROLLERS).stream()
                .map(BeanDefinition::getBeanClassName).sorted().<Class<?>>map(ControllerPermissions::load).toList();
    }

    /** Chequeos de permiso que los controllers invocan desde el código ({@code RoadmapAuthorizationService}). */
    private static List<Endpoint> inCodeChecks() {
        List<Endpoint> checks = new ArrayList<>();
        for (Method method : RoadmapAuthorizationService.class.getDeclaredMethods()) {
            RequirePermission permission = method.getAnnotation(RequirePermission.class);
            if (permission != null) {
                checks.add(new Endpoint(IN_CODE, "-", "RoadmapAuthorizationService#" + method.getName(),
                        permission.value(), sorted(permission.legacyRoles())));
            }
        }
        return checks;
    }

    private static List<Endpoint> endpointsOf(Class<?> controller) {
        RequestMapping base = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
        String[] prefixes = base == null ? new String[] {""} : pathsOf(base);
        List<Endpoint> found = new ArrayList<>();
        for (Method method : controller.getDeclaredMethods()) {
            RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
            if (mapping == null) {
                continue;
            }
            String handler = controller.getSimpleName() + "#" + method.getName();
            for (String prefix : prefixes) {
                for (String suffix : pathsOf(mapping)) {
                    for (String http : verbsOf(mapping)) {
                        found.add(describe(handler, http, normalize(prefix + suffix), method, controller));
                    }
                }
            }
        }
        return found;
    }

    /** Todas las rutas del mapping; una sola vacía si no declara ninguna. */
    private static String[] pathsOf(RequestMapping mapping) {
        return mapping.path().length == 0 ? new String[] {""} : mapping.path();
    }

    /** Todos los verbos del mapping; {@code ANY} si no restringe el método HTTP. */
    private static String[] verbsOf(RequestMapping mapping) {
        return mapping.method().length == 0 ? new String[] {"ANY"}
                : Arrays.stream(mapping.method()).map(Enum::name).toArray(String[]::new);
    }

    private static Endpoint describe(String handler, String http, String path, Method method, Class<?> controller) {
        RequirePermission permission = method.isAnnotationPresent(RequirePermission.class)
                ? method.getAnnotation(RequirePermission.class)
                : controller.getAnnotation(RequirePermission.class);
        if (permission != null) {
            return new Endpoint(http, path, handler, permission.value(), sorted(permission.legacyRoles()));
        }
        if (method.isAnnotationPresent(PreAuthorize.class)) {
            return new Endpoint(http, path, handler, PRE_AUTHORIZE, List.of());
        }
        return new Endpoint(http, path, handler, SECURITY_CONFIG, List.of());
    }

    private static List<String> sorted(String[] roles) {
        return new ArrayList<>(new TreeSet<>(Arrays.asList(roles)));
    }

    private static String normalize(String path) {
        return path.replace(PRIVATE_PATH, "").replace(PUBLIC_PATH, "/public");
    }

    private static Class<?> load(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(name, e);
        }
    }
}
