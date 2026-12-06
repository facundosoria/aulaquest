package com.utn.tpi.roadmap.common.web;

import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.layout.LayoutDocument;
import com.utn.tpi.roadmap.models.NodeType;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Traduce errores de esquema cerrado, del mínimo de XP y de deserialización del layout.
 * Cualquier otro cuerpo ilegible sigue como 400 genérico.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ClosedSchemaErrors {

    /** Largo máximo del valor del cliente que vuelve en la respuesta. */
    static final int MAX_ECHO_LENGTH = 64;

    /** Tipos que el profesor puede crear; inicio y fin los crea el sistema. */
    private static final String CREATABLE_NODE_TYPES = Arrays.stream(NodeType.values())
            .filter(type -> !type.isBoundary())
            .map(Enum::name)
            .collect(Collectors.joining(", "));

    private ClosedSchemaErrors() {
    }

    /**
     * Busca en la cadena de causas un error del esquema cerrado o del layout.
     *
     * @param ex cuerpo que Spring no pudo leer
     * @return el error de negocio, o vacío si el problema es otro
     */
    public static Optional<ApiException> translate(HttpMessageNotReadableException ex) {
        Optional<String> unrecognized = findUnrecognizedProperty(ex);
        if (unrecognized.isPresent()) {
            return Optional.of(new ApiException(HttpStatus.BAD_REQUEST, ex, "schema.property-unknown",
                    shorten(unrecognized.get())));
        }
        if (isLayoutDocumentError(ex)) {
            return Optional.of(new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ex, "layout.invalid",
                    "document", "tipo de dato inválido"));
        }
        Throwable cause = closedSchemaCause(ex);
        if (cause instanceof InvalidFormatException invalid) {
            // La lista sale del enum: los tipos que sume T-18.11 aparecen solos.
            return Optional.of(new ApiException(HttpStatus.BAD_REQUEST, ex, "node.type-unknown",
                    shorten(String.valueOf(invalid.getValue())), CREATABLE_NODE_TYPES));
        }
        if (invalidMinXp(ex)) {
            return Optional.of(new ApiException(HttpStatus.BAD_REQUEST, ex, "rule.min-xp-invalid"));
        }
        return Optional.empty();
    }

    private static Optional<String> findUnrecognizedProperty(Throwable ex) {
        Throwable cause = ex.getCause();
        while (cause != null) {
            if (cause instanceof UnrecognizedPropertyException unknown) {
                return Optional.of(unknown.getPropertyName());
            }
            if (cause instanceof com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException unknown) {
                return Optional.of(unknown.getPropertyName());
            }
            cause = cause.getCause();
        }
        return Optional.empty();
    }

    private static boolean isLayoutDocumentError(Throwable ex) {
        Throwable cause = ex.getCause();
        while (cause != null) {
            if (isSyntaxError(cause)) {
                return false;
            }
            if (isLayoutMismatched(cause)) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private static boolean isSyntaxError(Throwable cause) {
        return cause instanceof tools.jackson.core.exc.StreamReadException
                || cause instanceof com.fasterxml.jackson.core.JsonParseException;
    }

    private static boolean isLayoutMismatched(Throwable cause) {
        if (cause instanceof UnrecognizedPropertyException
                || cause instanceof com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException) {
            return false;
        }
        return isToolsMismatched(cause) || isJacksonMismatched(cause);
    }

    private static boolean isToolsMismatched(Throwable cause) {
        if (cause instanceof MismatchedInputException mismatched) {
            return isLayoutClass(mismatched.getTargetType())
                    || (mismatched.getPath() != null
                    && mismatched.getPath().stream().anyMatch(ref -> isLayoutRef(ref.from())));
        }
        return false;
    }

    private static boolean isJacksonMismatched(Throwable cause) {
        if (cause instanceof com.fasterxml.jackson.databind.exc.MismatchedInputException mismatched) {
            return isLayoutClass(mismatched.getTargetType())
                    || (mismatched.getPath() != null
                    && mismatched.getPath().stream().anyMatch(ref -> isLayoutRef(ref.getFrom())));
        }
        return false;
    }

    private static boolean isLayoutRef(Object from) {
        return (from instanceof Class<?> c && isLayoutClass(c))
                || (from != null && isLayoutClass(from.getClass()));
    }

    private static boolean isLayoutClass(Class<?> clazz) {
        if (clazz == null) {
            return false;
        }
        return clazz == LayoutDocument.class
                || clazz.getDeclaringClass() == LayoutDocument.class
                || LayoutDocument.class.isAssignableFrom(clazz);
    }

    private static boolean invalidMinXp(Throwable ex) {
        Throwable cause = ex.getCause();
        while (cause != null) {
            if (cause instanceof MismatchedInputException json && json.getPath().stream()
                    .anyMatch(ref -> (ref.from() == RuleDto.class || ref.from() instanceof RuleDto)
                            && "min_xp".equals(ref.getPropertyName()))) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private static Throwable closedSchemaCause(Throwable ex) {
        Throwable cause = ex.getCause();
        while (cause != null && !isClosedSchemaError(cause)) {
            cause = cause.getCause();
        }
        return cause;
    }

    private static boolean isClosedSchemaError(Throwable cause) {
        return cause instanceof InvalidFormatException invalid && invalid.getTargetType() == NodeType.class;
    }

    private static String shorten(String value) {
        return value.length() > MAX_ECHO_LENGTH ? value.substring(0, MAX_ECHO_LENGTH) : value;
    }
}
