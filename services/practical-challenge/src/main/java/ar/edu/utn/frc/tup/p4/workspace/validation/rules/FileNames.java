package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import java.util.Locale;
import java.util.Set;

/**
 * Classifies repository files by name. The validation recognizes descriptors, files that usually hold secrets and
 * binary formats from the name alone, so it can pick what to read without reading anything.
 */
@SuppressWarnings("PMD.CommentSize")
public final class FileNames {

    /** Extensions of known binary formats. */
    private static final Set<String> BINARY_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif", "bmp", "ico", "webp",
            "pdf", "zip", "gz", "tgz", "tar", "7z", "rar", "jar", "war", "class", "dll", "exe", "so", "dylib", "pdb",
            "nupkg", "woff", "woff2", "ttf", "otf", "eot", "mp3", "mp4", "mov", "avi", "wav", "bin", "dat", "db",
            "sqlite", "mdb", "p12", "pfx", "keystore", "jks");

    /** Extensions of text formats worth scanning. */
    private static final Set<String> TEXT_EXTENSIONS = Set.of("java", "cs", "js", "mjs", "cjs", "ts", "tsx", "jsx",
            "py", "sql", "yml", "yaml", "json", "xml", "properties", "md", "txt", "sh", "cfg", "conf", "gradle",
            "html", "css", "scss", "csproj", "props", "targets", "config", "env", "toml", "ini");

    /** File names that usually hold credentials. */
    private static final Set<String> SECRET_NAMES = Set.of(".npmrc", ".netrc", ".pgpass", "id_rsa", "id_dsa",
            "id_ecdsa", "id_ed25519", "credentials", "secrets.json", "appsettings.secrets.json");

    /** Extensions of key and credential files. */
    private static final Set<String> SECRET_EXTENSIONS = Set.of("pem", "key", "p12", "pfx", "keystore", "jks");

    /** Environment files that are templates, not secrets. */
    private static final Set<String> ENV_TEMPLATES = Set.of(".env.example", ".env.sample", ".env.template",
            ".env.dist", ".env.defaults");

    private FileNames() {
    }

    /**
     * Returns the last segment of a path.
     * @param path the path
     * @return the file name
     */
    public static String nameOf(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /**
     * Returns the folder of a path.
     * @param path the path
     * @return the parent folder, empty for the root
     */
    public static String folderOf(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    /**
     * Returns the lowercase extension of a path, without the dot.
     * @param path the path
     * @return the extension, empty when there is none
     */
    public static String extensionOf(String path) {
        String name = nameOf(path);
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * Tells whether the name is an XML descriptor the validation parses.
     * @param path the path
     * @return true for {@code pom.xml}, {@code *.csproj}, {@code NuGet.Config} and MSBuild props and targets
     */
    public static boolean isXmlDescriptor(String path) {
        String name = nameOf(path).toLowerCase(Locale.ROOT);
        return "pom.xml".equals(name) || name.endsWith(".csproj") || "nuget.config".equals(name)
                || name.startsWith("directory.build.") && (name.endsWith(".props") || name.endsWith(".targets"));
    }

    /**
     * Tells whether the name is a JSON descriptor the validation parses.
     * @param path the path
     * @return true for {@code package.json}, {@code global.json}, {@code angular.json} and {@code tsconfig*.json}
     */
    public static boolean isJsonDescriptor(String path) {
        String name = nameOf(path).toLowerCase(Locale.ROOT);
        return "package.json".equals(name) || "global.json".equals(name) || isLenientJson(name);
    }

    /**
     * Tells whether the JSON descriptor accepts comments and trailing commas.
     * @param path the path or the name
     * @return true for {@code angular.json} and {@code tsconfig*.json}
     */
    public static boolean isLenientJson(String path) {
        String name = nameOf(path).toLowerCase(Locale.ROOT);
        return "angular.json".equals(name) || name.startsWith("tsconfig") && name.endsWith(".json");
    }

    /**
     * Tells whether the name is the grading descriptor.
     * @param path the path
     * @return true for {@code grading.yml}
     */
    public static boolean isYamlDescriptor(String path) {
        return "grading.yml".equals(nameOf(path).toLowerCase(Locale.ROOT));
    }

    /**
     * Tells whether the name is any descriptor the validation looks at.
     * @param path the path
     * @return true for an XML, JSON or YAML descriptor, or a solution file
     */
    public static boolean isDescriptor(String path) {
        return isXmlDescriptor(path) || isJsonDescriptor(path) || isYamlDescriptor(path)
                || nameOf(path).toLowerCase(Locale.ROOT).endsWith(".sln");
    }

    /**
     * Tells whether the name is a {@code .env} file that is not a template of one.
     * @param path the path
     * @return true for {@code .env} and {@code .env.*} except the example, sample and template variants
     */
    public static boolean isEnvFile(String path) {
        String name = nameOf(path).toLowerCase(Locale.ROOT);
        return (".env".equals(name) || name.startsWith(".env.")) && !ENV_TEMPLATES.contains(name);
    }

    /**
     * Tells whether the name is usually a secret store.
     * @param path the path
     * @return true for key files, credential files and the like
     */
    public static boolean isSecretFile(String path) {
        String name = nameOf(path).toLowerCase(Locale.ROOT);
        return SECRET_NAMES.contains(name) || SECRET_EXTENSIONS.contains(extensionOf(path));
    }

    /**
     * Tells whether the extension is a known binary format.
     * @param path the path
     * @return true for images, archives, compiled artifacts and the like
     */
    public static boolean hasBinaryExtension(String path) {
        return BINARY_EXTENSIONS.contains(extensionOf(path));
    }

    /**
     * Tells whether the extension is a known text format worth scanning.
     * @param path the path
     * @return true for source, configuration and documentation files
     */
    public static boolean hasTextExtension(String path) {
        return TEXT_EXTENSIONS.contains(extensionOf(path));
    }
}
