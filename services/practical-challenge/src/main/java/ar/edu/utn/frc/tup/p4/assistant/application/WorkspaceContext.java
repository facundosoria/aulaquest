package ar.edu.utn.frc.tup.p4.assistant.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The "workspace context" block the platform appends to its own system prompt for the ASSISTED and AGENT levels:
 * what runs where (components, runner, port, dependencies) and what the student's desktop offers, so the model can
 * guide the student without inventing port conflicts. It is built from the stack the attempt hands the desktop
 * ({@code ChallengeEnvironmentPort#stackOf}), which for a version 2 attempt is made from the frozen composition. It
 * carries structure only: no file content, tests, reference solution, image, command line, host or secret.
 *
 * <p>The block is a pure function of the stack, with the order of the composition, so it stays byte-identical
 * between the steps of a turn (prompt caching). It is bounded: at most {@link #MAX_COMPONENTS} components, each
 * name cut to {@link WorkspaceStack#MAX_NAME} characters, and the whole text to {@link #MAX_CHARS}. A tool of the
 * desktop is named only when this stack has it ({@link WorkspaceStack#hasApiTab()}, {@link WorkspaceStack#hasPreview()}).
 */
@SuppressWarnings("PMD.CommentSize")
public final class WorkspaceContext {

    /** Components that are described; the others are counted. */
    static final int MAX_COMPONENTS = 8;

    /** Hard cap of the whole block. */
    static final int MAX_CHARS = 2400;

    /** Header of the block. */
    private static final String HEADER = "Workspace context (provided by the platform; it describes structure only):";

    /** Rules of the container network, true for a stack of components. */
    private static final String NETWORK_RULES = """
            - Each component runs in its own container and is reachable from the others at http://<id>:<port>. \
            Ports of different components never collide (two backends may both listen on 8080): never report a port \
            conflict between components and never stop one component to start another. Check what is already \
            running before starting anything.
            - A frontend dev server gets TPI_SERVICE_<ID>_URL for every HTTP service (id upper-cased, "-" as "_", \
            e.g. TPI_SERVICE_API_URL=http://api:8080) and TPI_API_TARGET when it depends on exactly one HTTP service \
            (or the stack has only one). Proxy files (proxy.conf.*, vite.config.*) read these variables; with \
            several backends nothing is guessed, so each proxy prefix must name the right TPI_SERVICE_<ID>_URL.""";

    /** Terminal, always present. */
    private static final String TERMINAL = "- Terminal: \"tpi-run <runner> <args>\" with the runners maven, node and "
            + "dotnet.";

    /** The API tab, present when the stack has an API. */
    private static final String API_TAB = "- API tab: a request client for the backends of the stack; endpoints come "
            + "from the OpenAPI document or the source, and each backend is a target.";

    /** The preview window, present when the stack has a dev server or a previewable service. */
    private static final String PREVIEW = "- Preview window: shows the frontend and the Swagger UI of services that "
            + "declare one; F12 opens DevTools with console and network.";

    /** Terminal rule for several components of one runner. */
    private static final String SAME_RUNNER = "- Several components share a runner, so \"tpi-run maven|node|dotnet\" is "
            + "ambiguous in the student's own terminal: the student names the component, \"tpi-run <id> -- "
            + "<command>\".";

    private WorkspaceContext() {
    }

    /**
     * Builds the block.
     * @param stack the stack of the attempt, in the wire shape the desktop reads; may be null
     * @return the block, empty when the stack names no toolchain
     */
    public static Optional<String> of(Map<String, Object> stack) {
        return WorkspaceStack.of(stack).map(WorkspaceContext::render);
    }

    private static String render(WorkspaceStack stack) {
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        lines.add(stack.versionTwo() ? "Components (id: function, runner, how it runs):"
                : "Toolchains (alias: runner, port):");
        List<WorkspaceStack.Component> items = stack.components();
        for (WorkspaceStack.Component item : items.subList(0, Math.min(items.size(), MAX_COMPONENTS))) {
            lines.add("- " + (stack.versionTwo() ? componentLine(item) : legacyLine(item)));
        }
        if (items.size() > MAX_COMPONENTS) {
            lines.add("- ... and " + (items.size() - MAX_COMPONENTS) + " more");
        }
        if (stack.versionTwo()) {
            lines.add(NETWORK_RULES);
        }
        lines.add("Student tools you can point to:");
        lines.add(TERMINAL);
        if (stack.hasApiTab()) {
            lines.add(API_TAB);
        }
        if (stack.hasPreview()) {
            lines.add(PREVIEW);
        }
        if (stack.versionTwo() && stack.sharesRunner()) {
            lines.add(SAME_RUNNER);
        }
        return cap(String.join("\n", lines));
    }

    private static String componentLine(WorkspaceStack.Component item) {
        StringBuilder line = new StringBuilder(item.id()).append(": ")
                .append(item.function().isEmpty() ? "COMPONENT" : item.function()).append(", ").append(item.runner());
        String address = item.port() == null ? "" : "http://" + item.id() + ':' + item.port();
        switch (item.mode()) {
            case WorkspaceStack.HTTP_SERVICE -> line.append(address.isEmpty() ? "" : ", HTTP service at " + address);
            case WorkspaceStack.BROWSER_DEV_SERVER -> line.append(address.isEmpty() ? "" : ", dev server at "
                    + address);
            case WorkspaceStack.CONSOLE -> line.append(", console program (not a server)");
            default -> line.append("");
        }
        if (item.preview()) {
            line.append(", API preview");
        }
        if (!item.needs().isEmpty()) {
            line.append(", starts after ").append(String.join(", ", item.needs()));
        }
        return line.toString();
    }

    private static String legacyLine(WorkspaceStack.Component item) {
        StringBuilder line = new StringBuilder(item.id()).append(": ").append(item.runner());
        if (item.port() != null) {
            line.append(", port ").append(item.port());
        }
        return line.toString();
    }

    private static String cap(String text) {
        if (text.length() <= MAX_CHARS) {
            return text;
        }
        int cut = text.lastIndexOf('\n', MAX_CHARS);
        return text.substring(0, cut > 0 ? cut : MAX_CHARS);
    }
}
