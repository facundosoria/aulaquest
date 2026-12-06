package ar.edu.utn.frc.tup.p4.tutor.domain;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic, local classification of what a student asked, written to the evidence as
 * {@code intentLabel}. It looks at keywords only, never calls a provider and never keeps the text. The labels
 * are the minimum vocabulary of contract 07: {@code asks_solution}, {@code asks_how_to},
 * {@code asks_explanation}, {@code asks_debug}, {@code off_topic} and {@code other}. The provider may refine
 * the label on its own side; this one exists so the request evidence has an intent before the call.
 */
@SuppressWarnings("PMD.CommentSize")
public final class AiIntentClassifier {

    /** The student asks for the answer to be written for them. */
    public static final String ASKS_SOLUTION = "asks_solution";

    /** The student asks how to do something. */
    public static final String ASKS_HOW_TO = "asks_how_to";

    /** The student asks for an explanation of a concept. */
    public static final String ASKS_EXPLANATION = "asks_explanation";

    /** The student asks about an error or a failing behaviour. */
    public static final String ASKS_DEBUG = "asks_debug";

    /** Nothing in the message relates to the exercise. */
    public static final String OFF_TOPIC = "off_topic";

    /** Anything else. */
    public static final String OTHER = "other";

    /** Rules in priority order: the first group with a match wins. */
    private static final List<Rule> RULES = List.of(
            new Rule(OFF_TOPIC, Pattern.compile("weather|clima|recipe|receta|football|futbol|joke|chiste|"
                    + "movie|pelicula|politic")),
            new Rule(ASKS_SOLUTION, Pattern.compile("solution|solucion|resuelve|resolve it|do it for me|hazlo por mi"
                    + "|(give|write|show|dame|escribe|muestrame|dime) (me )?(the |el |la |todo |all |whole |full |"
                    + "complete |completo )*(code|codigo|answer|respuesta|exercise|ejercicio|program)")),
            new Rule(ASKS_DEBUG, Pattern.compile("error|exception|excepcion|stack ?trace|bug|crash|no funciona|"
                    + "does.?n.?t work|not working|fails|falla|no compila|does.?n.?t compile")),
            new Rule(ASKS_HOW_TO, Pattern.compile("how (do|can|should|would) i|how to|como (hago|puedo|se|debo)|"
                    + "como (iterar|recorrer|ordenar|leer|escribir)")),
            new Rule(ASKS_EXPLANATION, Pattern.compile("explain|explica|what is|what are|que es|que son|why|por que|"
                    + "difference|diferencia|meaning|significa")));

    private AiIntentClassifier() {
    }

    /**
     * Classifies a message.
     * @param message the student message, possibly null
     * @return one of the contract labels; {@code other} for a blank or unrecognised message
     */
    public static String classify(String message) {
        if (message == null || message.isBlank()) {
            return OTHER;
        }
        String text = Normalizer.normalize(message.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        for (Rule rule : RULES) {
            if (rule.pattern().matcher(text).find()) {
                return rule.label();
            }
        }
        return OTHER;
    }

    /**
     * One keyword rule.
     * @param label the label it yields
     * @param pattern the normalised keywords
     */
    private record Rule(String label, Pattern pattern) {
    }
}
