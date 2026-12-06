package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The export file writers, one per format. Every export asks it which writer
 * builds a file, so no export decides the format on its own.
 */
@Component
public class ExportFileWriters {

    /** Writer of each supported format. */
    private final Map<ExportFormat, ExportFileWriter> byFormat;

    /**
     * Indexes the writers by format.
     *
     * @param writers every writer bean
     * @throws IllegalStateException when two writers claim the same format
     */
    public ExportFileWriters(final List<ExportFileWriter> writers) {
        final Map<ExportFormat, ExportFileWriter> indexed = new EnumMap<>(ExportFormat.class);
        for (ExportFileWriter writer : writers) {
            final ExportFileWriter previous = indexed.putIfAbsent(writer.format(), writer);
            if (previous != null) {
                throw new IllegalStateException("Two export file writers for format " + writer.format());
            }
        }
        this.byFormat = Collections.unmodifiableMap(indexed);
    }

    /**
     * Stops the application at startup when a format of the enum has no
     * writer, instead of failing later when a job of that format runs.
     *
     * @throws IllegalStateException naming the formats without a writer
     */
    @PostConstruct
    public void requireEveryFormat() {
        final List<ExportFormat> missing = Arrays.stream(ExportFormat.values())
                .filter(format -> !byFormat.containsKey(format))
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("No export file writer for formats " + missing);
        }
    }

    /**
     * The writer of a format.
     *
     * @param format export format
     * @return its writer
     * @throws IllegalArgumentException when no writer produces that format
     */
    public ExportFileWriter writerFor(final ExportFormat format) {
        final ExportFileWriter writer = format == null ? null : byFormat.get(format);
        if (writer == null) {
            throw new IllegalArgumentException("No export file writer for format " + format);
        }
        return writer;
    }

    /**
     * Reads a format name, ignoring case and surrounding blanks.
     *
     * @param text format name, e.g. "pdf"
     * @return the format, or empty when it is unknown or has no writer
     */
    public Optional<ExportFormat> parse(final String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        final String name = text.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(ExportFormat.values())
                .filter(format -> format.name().equals(name))
                .filter(byFormat::containsKey)
                .findFirst();
    }

    /**
     * Formats that have a writer, in the order of the enum.
     *
     * @return the supported formats
     */
    public List<ExportFormat> supported() {
        return List.copyOf(byFormat.keySet());
    }
}
