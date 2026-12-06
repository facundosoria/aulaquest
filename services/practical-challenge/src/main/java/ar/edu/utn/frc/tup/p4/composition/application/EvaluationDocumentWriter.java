package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Serializes the private evaluation with the one layout the platform writes: the members of the document in its
 * declared order, no null values, indented, and a trailing newline. The seed of a stack challenge and the migration
 * of an unpublished one produce the same bytes, so repeating either writes nothing.
 */
@SuppressWarnings("PMD.CommentSize")
public final class EvaluationDocumentWriter {

    /** Serializer of the private evaluation, with the options of the written document. */
    private static final ObjectMapper SERIALIZER = writer();

    private EvaluationDocumentWriter() {
    }

    /**
     * Builds the serializer once, with a fixed two-space indentation and {@code \n} line endings on every platform so
     * the same document always produces the same bytes.
     * @return the serializer
     */
    private static ObjectMapper writer() {
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
        printer.indentObjectsWith(new DefaultIndenter("  ", "\n"));
        return new ObjectMapper()
                .setSerializationInclusion(JsonInclude.Include.NON_NULL)
                .enable(SerializationFeature.INDENT_OUTPUT)
                .setDefaultPrettyPrinter(printer);
    }

    /**
     * Writes the evaluation exactly as it is stored on the tests branch.
     * @param evaluation the document
     * @return its text, indented and terminated by a newline
     */
    public static String write(EvaluationDocument evaluation) {
        try {
            return SERIALIZER.writeValueAsString(evaluation) + "\n";
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot serialize the composition evaluation", failure);
        }
    }
}
