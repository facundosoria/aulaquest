package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Dependency;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.DependencyKind;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Wires a frontend to the backend of its composition. With exactly one HTTP
 * service backend, the frontend depends on it and a proxy file that carries
 * a literal backend host ({@code proxy.conf.*}, {@code vite.config.*}) is
 * rewritten to reach it by component id and port. A proxy file that reads
 * its target from the environment is kept, and only its prefix is read.
 * With none, several or an unknown port, nothing changes.
 */
final class FrontendProxy {

    /** The backend host of a proxy target: scheme, host and optional port. */
    private static final Pattern TARGET = Pattern.compile("https?://[^\\s\"'`/\\\\,}]+");

    /** Escape character inside a quoted string. */
    private static final char ESCAPE = '\\';

    /** Opening brace of a proxy table. */
    private static final char OPEN = '{';

    /** Closing brace of a proxy table. */
    private static final char CLOSE = '}';

    /** The files whose proxy is rewritten, by name at the component root. */
    private static final Pattern PROXY_FILE = Pattern.compile("proxy\\.conf\\.(json|c?js|mjs)");

    /** The files whose {@code proxy} option is rewritten, by name. */
    private static final Pattern VITE_FILE = Pattern.compile("vite\\.config\\.[cm]?[jt]s");

    /** The proxy option of a Vite configuration. */
    private static final Pattern VITE_PROXY = Pattern.compile("\\bproxy\\s*:\\s*\\{");

    /** The environment variables Desktop injects into a dev server. */
    private static final Pattern ENVIRONMENT_TARGET = Pattern.compile("\\bTPI_(API_TARGET|SERVICE_)");

    /** A path prefix the dev server proxies, as the key of the proxy table. */
    private static final Pattern PREFIX = Pattern.compile("[\"'](/[A-Za-z0-9-]*)[\"']\\s*:");

    /**
     * The frontend and its files once wired.
     * @param frontend the frontend, wired to its backend when it could be
     * @param files the files of the component, with the rewritten proxy
     */
    record Wired(Component frontend, List<WorkspaceFile> files) {
    }

    private FrontendProxy() {
    }

    /**
     * The files after the rewrite and the first proxied prefix found.
     * @param files the files of the component
     * @param prefix the first proxied path prefix, when one was found
     */
    private record Rewritten(List<WorkspaceFile> files, Optional<String> prefix) {
    }

    /**
     * @param frontend the frontend to wire
     * @param composition the components that run beside it
     * @param rootPrefix folder of the frontend, empty or ending in a slash
     * @param files the files of the frontend, with their repository path
     * @param ports the port an HTTP backend listens on, null when unknown
     * @return the frontend wired to its one backend, unchanged when none is called for
     */
    static Wired wire(Component frontend, List<Component> composition, String rootPrefix, List<WorkspaceFile> files,
            Function<Component, OptionalInt> ports) {
        Wired unchanged = new Wired(frontend, files);
        List<Component> backends = composition.stream().filter(FrontendProxy::isHttpBackend).toList();
        if (ports == null || frontend.function() != ExecutionFunction.FRONTEND || backends.size() != 1) {
            return unchanged;
        }
        Component backend = backends.get(0);
        OptionalInt port = ports.apply(backend);
        if (port.isEmpty() || frontend.dependsOn() != null && frontend.dependsOn().stream()
                .anyMatch(item -> backend.id().equals(item.componentId()))) {
            return unchanged;
        }
        String base = "http://" + backend.id() + ":" + port.getAsInt();
        Rewritten done = rewriteFiles(rootPrefix, files, base);
        Optional<String> prefix = done.prefix();
        List<WorkspaceFile> rewritten = done.files();
        List<Dependency> dependsOn = new ArrayList<>(frontend.dependsOn() == null ? List.of() : frontend.dependsOn());
        dependsOn.add(prefix.isPresent() ? new Dependency(backend.id(), DependencyKind.HTTP_API, prefix.get())
                : new Dependency(backend.id(), DependencyKind.START_AFTER, null));
        return new Wired(new Component(frontend.id(), frontend.technologyId(), frontend.runtimeRef(),
                frontend.function(), frontend.mode(), frontend.root(), frontend.tasks(), dependsOn, frontend.tests(),
                frontend.stackId(), frontend.displayName()), rewritten);
    }

    private static Rewritten rewriteFiles(String rootPrefix, List<WorkspaceFile> files, String base) {
        List<WorkspaceFile> rewritten = new ArrayList<>();
        Optional<String> prefix = Optional.empty();
        for (WorkspaceFile file : files) {
            if (readsEnvironment(rootPrefix, file)) {
                rewritten.add(file);
                prefix = prefix.or(() -> prefixIn(file.content()));
                continue;
            }
            Optional<String> content = rewrite(rootPrefix, file, base);
            rewritten.add(content.map(text -> new WorkspaceFile(file.path(), text)).orElse(file));
            if (content.isPresent() && prefix.isEmpty()) {
                prefix = prefixOf(file.path(), content.get());
            }
        }
        return new Rewritten(rewritten, prefix);
    }

    private static boolean isHttpBackend(Component component) {
        return component != null && component.function() == ExecutionFunction.BACKEND
                && component.mode() == ExecutionMode.HTTP_SERVICE && component.id() != null;
    }

    // Whether the file is a proxy file that reads its backend from the environment.
    private static boolean readsEnvironment(String rootPrefix, WorkspaceFile file) {
        if (file.path() == null || file.content() == null || !file.path().startsWith(rootPrefix)) {
            return false;
        }
        String name = file.path().substring(rootPrefix.length());
        return (PROXY_FILE.matcher(name).matches() || VITE_FILE.matcher(name).matches())
                && ENVIRONMENT_TARGET.matcher(file.content()).find();
    }

    // The new content of a proxy file whose host changes; empty when it has none.
    private static Optional<String> rewrite(String rootPrefix, WorkspaceFile file, String base) {
        if (file.path() == null || file.content() == null || !file.path().startsWith(rootPrefix)) {
            return Optional.empty();
        }
        String name = file.path().substring(rootPrefix.length());
        String content = file.content();
        String result = null;
        if (PROXY_FILE.matcher(name).matches()) {
            result = replace(content, base);
        } else if (VITE_FILE.matcher(name).matches()) {
            result = replaceInProxyOption(content, base);
        }
        return Optional.ofNullable(result).filter(text -> !text.equals(content));
    }

    private static String replace(String text, String base) {
        return TARGET.matcher(text).replaceAll(Matcher.quoteReplacement(base));
    }

    private static String replaceInProxyOption(String content, String base) {
        Matcher option = VITE_PROXY.matcher(content);
        if (!option.find()) {
            return content;
        }
        int start = option.end() - 1;
        int end = closing(content, start);
        return content.substring(0, start) + replace(content.substring(start, end), base) + content.substring(end);
    }

    // The index after the brace that closes the one at start, or the text end.
    private static int closing(String text, int start) {
        int depth = 0;
        int i = start;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '"' || c == '\'' || c == '`') {
                i = endOfString(text, i);
                continue;
            }
            if (c == OPEN) {
                depth++;
            } else if (c == CLOSE) {
                depth--;
                if (depth == 0) {
                    return i + 1;
                }
            }
            i++;
        }
        return text.length();
    }

    // The index after the string that opens at start, or the end of the text.
    private static int endOfString(String text, int start) {
        char quote = text.charAt(start);
        int i = start + 1;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == ESCAPE) {
                i += 2;
            } else if (c == quote) {
                return i + 1;
            } else {
                i++;
            }
        }
        return text.length();
    }

    private static Optional<String> prefixOf(String path, String content) {
        String scope = content;
        if (VITE_FILE.matcher(path.substring(path.lastIndexOf('/') + 1)).matches()) {
            Matcher option = VITE_PROXY.matcher(content);
            if (!option.find()) {
                return Optional.empty();
            }
            scope = content.substring(option.end() - 1, closing(content, option.end() - 1));
        }
        return prefixIn(scope);
    }

    // The first proxied path prefix named by a key of the text.
    private static Optional<String> prefixIn(String scope) {
        Matcher key = PREFIX.matcher(scope);
        while (key.find()) {
            String prefix = key.group(1);
            if (CompositionValidator.isProxyPrefix(prefix)) {
                return Optional.of(prefix);
            }
        }
        return Optional.empty();
    }
}
