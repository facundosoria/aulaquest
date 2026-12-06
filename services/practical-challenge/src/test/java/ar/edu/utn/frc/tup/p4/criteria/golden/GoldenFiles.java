package ar.edu.utn.frc.tup.p4.criteria.golden;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lee y compara los archivos golden de cobertura de rúbricas ({@code golden/coverage}). Con
 * {@code -Dgolden.update=true} reescribe el archivo en lugar de compararlo: sólo se usa para crear un golden
 * nuevo, nunca para acomodar un cambio de comportamiento.
 */
public final class GoldenFiles {

    /** Carpeta de recursos donde viven los golden. */
    private static final String FOLDER = "golden/coverage/";

    private GoldenFiles() {
    }

    /**
     * Compara un texto con el golden de ese nombre.
     * @param name nombre del archivo dentro de {@code golden/coverage}
     * @param actual el texto que produce el código
     */
    public static void assertMatches(String name, String actual) {
        if (Boolean.getBoolean("golden.update")) {
            write(name, actual);
            return;
        }
        // El separador de línea del JSON con sangría depende de la plataforma; el golden se compara normalizado.
        assertThat(actual.replace("\r\n", "\n")).as("golden " + name).isEqualTo(read(name));
    }

    /**
     * Lee un golden como UTF-8, con saltos de línea normalizados a {@code \n} porque el repositorio hace
     * checkout con el fin de línea de la plataforma.
     * @param name nombre del archivo
     * @return el texto exacto esperado
     */
    public static String read(String name) {
        try (InputStream stream = GoldenFiles.class.getResourceAsStream("/" + FOLDER + name)) {
            if (stream == null) {
                throw new IllegalStateException("Missing golden file: " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static void write(String name, String actual) {
        Path target = Path.of("src", "test", "resources", "golden", "coverage", name);
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(target, actual, StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
