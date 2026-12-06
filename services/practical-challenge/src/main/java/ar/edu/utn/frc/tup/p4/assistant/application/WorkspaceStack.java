package ar.edu.utn.frc.tup.p4.assistant.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The part of the stack of an attempt (the wire shape the desktop reads) the workspace context needs, with the rules
 * that decide which desktop tools exist. Only ids, roles, runners and ports are kept: images, commands and workdirs
 * never leave this class.
 * @param components the toolchains in the order of the stack
 * @param versionTwo true for a stack made from a frozen composition
 */
@SuppressWarnings("PMD.CommentSize")
record WorkspaceStack(List<Component> components, boolean versionTwo) {

    /** Longest component id or runner that is kept. */
    static final int MAX_NAME = 40;

    /** Mode of a component that serves HTTP. */
    static final String HTTP_SERVICE = "HTTP_SERVICE";

    /** Mode of a frontend dev server. */
    static final String BROWSER_DEV_SERVER = "BROWSER_DEV_SERVER";

    /** Mode of a console program. */
    static final String CONSOLE = "CONSOLE";

    /** Function of a frontend. */
    static final String FRONTEND = "FRONTEND";

    /** Schema version of the stack built from a frozen composition. */
    private static final int COMPONENT_SCHEMA = 2;

    /** Runners whose backend has an API in a version 1 stack (desktop {@code languageOf}: Java and C#). */
    private static final List<String> V1_API_RUNNERS = List.of("maven", "dotnet");

    /** Characters an id may keep: ids are author-written text, not prompt material. */
    private static final Pattern UNSAFE = Pattern.compile("[^A-Za-z0-9._-]");

    /** Characters an enum name may keep. */
    private static final Pattern NOT_ENUM = Pattern.compile("[^A-Z_]");

    /**
     * One toolchain of the stack.
     * @param id alias; the component id in a version 2 stack
     * @param function logical function, empty in a version 1 stack
     * @param mode how it runs, empty in a version 1 stack
     * @param runner runner profile, or the alias when none is declared
     * @param port container port, or null
     * @param preview true when its port is marked as previewable
     * @param needs ids it starts after
     */
    record Component(String id, String function, String mode, String runner, Integer port, boolean preview,
            List<String> needs) {
    }

    /**
     * Reads a stack.
     * @param stack the stack of the attempt, may be null
     * @return the stack, empty when it names no toolchain
     */
    static Optional<WorkspaceStack> of(Map<String, Object> stack) {
        if (stack == null) {
            return Optional.empty();
        }
        List<Map<?, ?>> ports = maps(stack.get("ports"));
        List<Component> components = new ArrayList<>();
        for (Map<?, ?> toolchain : maps(stack.get("toolchains"))) {
            components.add(component(toolchain, ports));
        }
        if (components.isEmpty()) {
            return Optional.empty();
        }
        boolean versionTwo = stack.get("schema_version") instanceof Number version
                && version.intValue() == COMPONENT_SCHEMA;
        return Optional.of(new WorkspaceStack(List.copyOf(components), versionTwo));
    }

    /**
     * Tells whether the desktop shows its API tab: a version 2 stack declares an HTTP service that is not a frontend;
     * a version 1 stack has a Java or C# toolchain (a JavaScript or TypeScript challenge alone has none).
     * @return true when the tab exists
     */
    boolean hasApiTab() {
        return components.stream().anyMatch(item -> versionTwo
                ? HTTP_SERVICE.equals(item.mode()) && !FRONTEND.equals(item.function())
                : V1_API_RUNNERS.contains(item.runner().toLowerCase(Locale.ROOT)));
    }

    /**
     * Tells whether the desktop shows a preview window: a version 2 stack has a browser dev server or a previewable
     * service (Swagger UI); a version 1 stack has a dev server port on its Node toolchain.
     * @return true when the window exists
     */
    boolean hasPreview() {
        return components.stream().anyMatch(item -> versionTwo
                ? BROWSER_DEV_SERVER.equals(item.mode()) || item.preview()
                : "node".equalsIgnoreCase(item.runner()) && item.port() != null);
    }

    /**
     * Tells whether two components run with the same runner, so the shim aliases are ambiguous.
     * @return true when a runner repeats
     */
    boolean sharesRunner() {
        List<String> seen = new ArrayList<>();
        for (Component item : components) {
            if (!item.runner().isEmpty() && seen.contains(item.runner())) {
                return true;
            }
            seen.add(item.runner());
        }
        return false;
    }

    private static Component component(Map<?, ?> toolchain, List<Map<?, ?>> ports) {
        String alias = name(toolchain.get("alias"));
        Map<?, ?> role = toolchain.get("component") instanceof Map<?, ?> found ? found : Map.of();
        String profile = name(toolchain.get("runner_profile"));
        Integer port = null;
        boolean preview = false;
        for (Map<?, ?> entry : ports) {
            if (alias.equalsIgnoreCase(name(entry.get("toolchain")))) {
                port = port == null && entry.get("container_port") instanceof Number number ? number.intValue()
                        : port;
                preview = preview || Boolean.TRUE.equals(entry.get("preview"));
            }
        }
        List<String> needs = new ArrayList<>();
        for (Map<?, ?> dependency : maps(toolchain.get("depends_on"))) {
            String id = name(dependency.get("component_id"));
            if (!id.isEmpty() && !needs.contains(id)) {
                needs.add(id);
            }
        }
        return new Component(alias, word(role.get("function")), word(role.get("mode")),
                profile.isEmpty() ? alias : profile, port, preview, List.copyOf(needs));
    }

    private static String name(Object value) {
        if (value == null) {
            return "";
        }
        String clean = UNSAFE.matcher(String.valueOf(value)).replaceAll("");
        return clean.length() > MAX_NAME ? clean.substring(0, MAX_NAME) : clean;
    }

    private static String word(Object value) {
        return value == null ? "" : NOT_ENUM.matcher(String.valueOf(value).toUpperCase(Locale.ROOT)).replaceAll("");
    }

    private static List<Map<?, ?>> maps(Object value) {
        List<Map<?, ?>> found = new ArrayList<>();
        if (value instanceof List<?> items) {
            for (Object item : items) {
                if (item instanceof Map<?, ?> entry) {
                    found.add(entry);
                }
            }
        }
        return found;
    }
}
