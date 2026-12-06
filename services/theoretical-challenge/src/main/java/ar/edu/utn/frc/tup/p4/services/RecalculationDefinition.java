package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

/** HU53, CI-71: congela las claves y ponderaciones para no mezclar dos ediciones en la cola. */
@Component
@RequiredArgsConstructor
public class RecalculationDefinition {

    /** Serializacion local, independiente de los DTO HTTP. */
    private final JsonMapper mapper;

    /**
     * Definicion efectiva, con versiones inmutables y sin enunciados.
     * @param content contenido editado
     * @return preguntas en orden estable
     */
    public List<Question> capture(final ContentEntity content) {
        return content.getItems().stream().filter(question -> !question.isDeleted())
                .sorted(Comparator.comparing(ContentItemEntity::getId))
                .map(question -> new Question(question.getId(), question.getItemVersion().getId(),
                        question.getItemVersion().gradingVersion().getId(), question.getPoints()))
                .toList();
    }

    /**
     * Escribe un snapshot tecnico.
     * @param value datos
     * @return texto JSON
     */
    public String write(final Object value) {
        return mapper.writeValueAsString(value);
    }

    /**
     * Recupera las preguntas congeladas.
     * @param snapshot texto guardado
     * @return preguntas y claves
     */
    public List<Question> read(final String snapshot) {
        return mapper.readValue(snapshot, new TypeReference<>() { });
    }

    /**
     * Huella estable: los ids identifican versiones inmutables; los decimales se normalizan.
     * @param snapshot definicion serializada
     * @return SHA-256
     */
    public String fingerprint(final String snapshot) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(snapshot.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("La JVM necesita SHA-256", failure);
        }
    }

    /**
     * Pregunta del contenido y version de la clave en este pedido.
     * @param contentItemId fila del contenido
     * @param seenVersionId version que vio el alumno
     * @param gradingVersionId version inmutable que corrige
     * @param points puntaje, siempre con dos decimales
     */
    public record Question(Long contentItemId, Long seenVersionId, Long gradingVersionId, BigDecimal points) {
        /** Normaliza la representacion decimal sin redondear. */
        public Question {
            points = points.setScale(GradeConsolidator.GRADE_SCALE);
        }
    }
}

