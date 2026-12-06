package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

/**
 * HU89: la revision de un contenido, la que el motor congela al publicar un desafio y exige al
 * copiarlo.
 *
 * <p>Es un hash de la definicion efectiva: la configuracion del contenido, y por cada pregunta
 * viva su orden, su puntaje y su version vigente (la de la clave con la que se corrige, CI-68).
 * Las versiones no se editan nunca: toda edicion de una pregunta crea una version con otro id,
 * asi que cualquier cambio de enunciado, opciones o clave cambia la revision, y un cambio de
 * puntaje tambien. No hace falta un contador que cada edicion tenga que acordarse de subir.</p>
 *
 * <p>No depende de fechas ni del id del contenido: dos lecturas de la misma definicion dan la
 * misma revision, y la copia la calcula sobre las mismas filas que copia.</p>
 */
public final class ContentRevision {

    /** El algoritmo, que viaja como prefijo para poder cambiarlo sin confundir revisiones viejas. */
    public static final String PREFIX = "sha256:";

    /**
     * HU100: la marca del orden aleatorio. Entra solo cuando esta activo: asi un contenido sin la
     * opcion conserva la misma revision que tenia antes de HU100, y el motor no da por
     * desactualizado ningun desafio ya publicado.
     */
    private static final String SHUFFLED = "|shuffle";

    /** Los puntajes se guardan con 2 decimales (CI-69): 50 y 50.00 son el mismo puntaje. */
    private static final int POINTS_SCALE = 2;

    /** Separador de las reglas de sorteo de la bolsa de preguntas. */
    private static final char DRAW_RULE = '#';

    /** La marca de una regla que reparte de forma equitativa. Los desplazamientos no entran: son estado, no definicion. */
    private static final String BALANCED = "~balanced";

    private ContentRevision() {
    }

    /**
     * La revision de un contenido.
     *
     * @param content el contenido
     * @return {@code sha256:} seguido del hash en hexadecimal
     */
    public static String of(final ContentEntity content) {
        final StringBuilder definition = new StringBuilder()
                .append(content.getCorrection()).append('|')
                .append(points(content.getTotalPoints())).append('|')
                .append(content.getGradeScale()).append('|')
                .append(content.getQuizMode()).append('|')
                .append(content.getPresentationMode()).append('|')
                .append(content.getNavigation()).append('|')
                .append(content.getLevelKind());
        if (content.isShuffleQuestions()) {
            definition.append(SHUFFLED);
        }
        for (final ContentItemEntity question : activeQuestions(content)) {
            definition.append(';')
                    .append(question.getOrder()).append(',')
                    .append(points(question.getPoints())).append(',')
                    .append(question.getItemVersion().gradingVersion().getId());
            // Bolsa de preguntas: solo si hay reglas, asi la revision de un contenido sin bolsa no cambia.
            if (question.getDrawRule() != null) {
                definition.append(DRAW_RULE).append(question.getDrawRule().getRuleNumber());
            }
        }
        content.getDrawRules().stream().filter(rule -> !rule.isDeleted()).forEach(rule -> {
            definition.append(DRAW_RULE).append(rule.getRuleNumber()).append('x').append(rule.getDrawCount());
            // Reparto equitativo: solo si no es al azar, asi ninguna bolsa ya publicada cambia de revision.
            if (rule.isBalanced()) {
                definition.append(BALANCED);
            }
        });
        return PREFIX + sha256(definition.toString());
    }

    /**
     * Las preguntas vivas del contenido en su orden, las que se copian y se muestran.
     *
     * @param content el contenido
     * @return las preguntas sin dar de baja, por orden
     */
    public static List<ContentItemEntity> activeQuestions(final ContentEntity content) {
        return content.getItems().stream()
                .filter(question -> !question.isDeleted())
                .sorted(Comparator.comparing(ContentItemEntity::getOrder))
                .toList();
    }

    private static String points(final BigDecimal value) {
        return value == null ? "" : value.setScale(POINTS_SCALE, RoundingMode.HALF_UP).toPlainString();
    }

    private static String sha256(final String text) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            // Toda JVM tiene SHA-256 (lo exige la especificacion de Java), asi que esto no pasa.
            throw new IllegalStateException("la JVM no tiene SHA-256", ex);
        }
    }
}
