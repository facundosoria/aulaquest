package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.impl.MoodleQuestion.MoodleAnswer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HU109 - Lee una pregunta escrita en GIFT, el formato de texto de Moodle (#8220).
 *
 * <p>Una pregunta es {@code ::titulo:: [formato] enunciado {respuestas}}. Las respuestas dicen el tipo:</p>
 * <ul>
 *   <li>{@code {}}: ensayo;</li>
 *   <li>{@code {T}}, {@code {TRUE}}, {@code {F}} o {@code {FALSE}}: verdadero o falso;</li>
 *   <li>{@code {#3.14:0.01}} o {@code {#1..5}}: numerica (un rango es el valor del medio con su tolerancia);</li>
 *   <li>con alguna {@code ~}: opcion multiple ({@code =} la correcta, {@code ~} las demas);</li>
 *   <li>solo con {@code =}: respuesta corta;</li>
 *   <li>con {@code ->} y sin {@code ~}: emparejar ({@code =izquierda -> derecha}; sin izquierda, un distractor).</li>
 * </ul>
 *
 * <p>{@code %50%} da el peso de una respuesta, {@code #...} es su devolucion y {@code ####...} la general: las
 * devoluciones no se importan. El texto despues de las respuestas es el formato "palabra faltante" de Moodle, y queda
 * en el enunciado como un hueco. Los caracteres {@code ~ = # { } :} se escapan con {@code \}, y {@code \n} es un salto
 * de linea. Con {@code [html]} el enunciado se lleva a texto como en Moodle XML.</p>
 */
final class GiftQuestionParser {

    /** La regla de una pregunta GIFT que no se puede leer. */
    static final String MALFORMED_QUESTION = "item_import.gift.malformed";

    /** El hueco donde iban las respuestas en una pregunta de palabra faltante. */
    static final String BLANK = "_____";

    /** Cuantos caracteres del enunciado nombran a una pregunta sin titulo. */
    static final int NAME_LENGTH = 50;

    /** Un caracter escapado con una barra, o el salto de linea {@code \n}. */
    private static final Pattern ESCAPE = Pattern.compile("\\\\([n~=#{}:\\\\])");

    /** El titulo de la pregunta, entre {@code ::}. */
    private static final String TITLE = "::";

    /** Separa los dos lados de un par de emparejar. */
    static final String MATCH = "->";

    /** El formato del enunciado, entre corchetes. */
    private static final Pattern FORMAT = Pattern.compile("^\\[(html|moodle|plain|markdown)]", Pattern.CASE_INSENSITIVE);

    /** El peso de una respuesta: {@code %50%}. */
    private static final Pattern WEIGHT = Pattern.compile("^%(-?\\d+(?:\\.\\d+)?)%");

    /** Las respuestas de un verdadero o falso. */
    private static final Set<String> TRUE_FALSE = Set.of("T", "TRUE", "F", "FALSE");

    /** El divisor del valor del medio de un rango. */
    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    /** La marca de una respuesta numerica. */
    private static final char NUMERIC_MARK = '#';

    /** La marca de la respuesta correcta. */
    private static final char RIGHT = '=';

    /** La marca de una respuesta incorrecta. */
    private static final char WRONG = '~';

    private GiftQuestionParser() {
    }

    /**
     * Lee una pregunta.
     *
     * @param position la posicion de la pregunta en el archivo, desde 1
     * @param block    el texto de la pregunta, sin comentarios
     * @return la pregunta, o una que no se pudo leer con su motivo
     */
    static MoodleQuestion parse(final long position, final String block) {
        String rest = block.strip();
        String title = null;
        if (rest.startsWith(TITLE)) {
            final int end = indexOfUnescaped(rest, TITLE, TITLE.length());
            if (end < 0) {
                return MoodleQuestion.unreadable(position, null, MALFORMED_QUESTION);
            }
            title = unescape(rest.substring(TITLE.length(), end)).strip();
            rest = rest.substring(end + TITLE.length()).strip();
        }
        final Matcher format = FORMAT.matcher(rest);
        boolean html = false;
        if (format.find()) {
            html = "html".equalsIgnoreCase(format.group(1));
            rest = rest.substring(format.end());
        }
        final int open = indexOfUnescaped(rest, "{", 0);
        final int close = open < 0 ? -1 : indexOfUnescaped(rest, "}", open + 1);
        if (open >= 0 && close < 0) {
            return MoodleQuestion.unreadable(position, title, MALFORMED_QUESTION);
        }
        final String statement = statementOf(rest, open, close, html);
        final Question question = new Question(position, title == null || title.isEmpty() ? abbreviated(statement)
                : title, statement, html,
                // Una imagen solo se busca en HTML: en texto plano, "<img" puede ser parte del codigo de la pregunta.
                rest.contains(MoodleText.PLUGIN_FILE) || html && MoodleText.embedsFile(rest));
        if (open < 0) {
            // Sin respuestas es una "descripcion" de Moodle: un texto sin pregunta, que el banco no tiene.
            return question.of("description", List.of());
        }
        return answered(question, rest.substring(open + 1, close));
    }

    private static MoodleQuestion answered(final Question question, final String inside) {
        final String answers = cutAtUnescaped(inside, "####").strip();
        if (answers.isEmpty()) {
            return question.of(MoodleQuestion.ESSAY, List.of());
        }
        final String bare = cutAtUnescaped(answers, "#").strip().toUpperCase(Locale.ROOT);
        if (TRUE_FALSE.contains(bare)) {
            final boolean value = bare.startsWith("T");
            return question.of(MoodleQuestion.TRUEFALSE, List.of(
                    new MoodleAnswer("true", value ? MoodleQuestion.FULL_CREDIT : BigDecimal.ZERO, ""),
                    new MoodleAnswer("false", value ? BigDecimal.ZERO : MoodleQuestion.FULL_CREDIT, "")));
        }
        if (answers.charAt(0) == NUMERIC_MARK) {
            return question.of(MoodleQuestion.NUMERICAL, numericAnswers(answers.substring(1)));
        }
        // Igual que Moodle: con alguna ~ es opcion multiple, aunque una opcion diga "p->siguiente". Solo sin ~ las ->
        // son las de un emparejamiento.
        final boolean multipleChoice = indexOfUnescaped(answers, String.valueOf(WRONG), 0) >= 0;
        if (!multipleChoice && indexOfUnescaped(answers, MATCH, 0) >= 0) {
            return pairs(answers, question.html()).map(question::matching)
                    .orElseGet(() -> MoodleQuestion.unreadable(question.position(), question.name(), MALFORMED_QUESTION));
        }
        final Optional<List<MoodleAnswer>> choices = choices(answers, question.html());
        if (choices.isEmpty()) {
            return MoodleQuestion.unreadable(question.position(), question.name(), MALFORMED_QUESTION);
        }
        return question.of(multipleChoice ? MoodleQuestion.MULTICHOICE : MoodleQuestion.SHORTANSWER, choices.get());
    }

    /**
     * El enunciado: el texto antes de las respuestas y, si sigue texto despues, el hueco de la palabra faltante.
     *
     * @param rest  la pregunta, sin titulo ni formato
     * @param open  donde abren las respuestas, o -1 si no hay
     * @param close donde cierran las respuestas
     * @param html  si el enunciado esta en HTML
     * @return el enunciado, ya en texto
     */
    private static String statementOf(final String rest, final int open, final int close, final boolean html) {
        final String before = open < 0 ? rest : rest.substring(0, open);
        final String after = open < 0 ? "" : rest.substring(close + 1);
        final String text = after.isBlank() ? before : before.stripTrailing() + " " + BLANK + " " + after.strip();
        final String unescaped = unescape(text).strip();
        return html ? MoodleText.fromHtml(unescaped) : unescaped;
    }

    /**
     * Las respuestas de una opcion multiple o una respuesta corta: cada una empieza con {@code =} o {@code ~}.
     *
     * @param answers el texto entre llaves
     * @param html    si las respuestas estan en HTML, como el enunciado
     * @return las respuestas, o vacio si no empiezan con una marca
     */
    private static Optional<List<MoodleAnswer>> choices(final String answers, final boolean html) {
        if (answers.charAt(0) != RIGHT && answers.charAt(0) != WRONG) {
            return Optional.empty();
        }
        return Optional.of(tokens(answers).stream()
                .map(GiftQuestionParser::weighted)
                .map(answer -> {
                    // Moodle admite el formato tambien en cada respuesta ({=[plain]Pila}), y asi las exporta HU114.
                    final Matcher own = FORMAT.matcher(answer.text());
                    final boolean marked = own.find();
                    final String raw = marked ? answer.text().substring(own.end()) : answer.text();
                    final boolean answerHtml = marked ? "html".equalsIgnoreCase(own.group(1)) : html;
                    final String text = unescape(cutAtUnescaped(raw, "#")).strip();
                    return new MoodleAnswer(answerHtml ? MoodleText.fromHtml(text) : text, answer.fraction(), "");
                })
                .toList());
    }

    /**
     * Los pares de un emparejar: {@code =izquierda -> derecha}. Uno sin izquierda ({@code = -> derecha}) es un
     * distractor, como en Moodle. Solo la izquierda admite el formato ({@code [plain]}): Moodle no lo lee en la
     * derecha.
     *
     * @param answers el texto entre llaves
     * @param html    si los textos estan en HTML, como el enunciado
     * @return los pares, en orden, o vacio si una respuesta no tiene la flecha
     */
    private static Optional<List<MatchingAndOrdering.Pair>> pairs(final String answers, final boolean html) {
        final List<MatchingAndOrdering.Pair> pairs = new ArrayList<>();
        for (final String token : tokens(answers)) {
            final String text = cutAtUnescaped(token.substring(1), "#");
            final int arrow = indexOfUnescaped(text, MATCH, 0);
            if (arrow < 0) {
                // Sin la flecha no hay derecha: tomarla como "" cambiaria la clave del par.
                return Optional.empty();
            }
            String left = text.substring(0, arrow);
            final String right = text.substring(arrow + MATCH.length());
            boolean leftHtml = html;
            final Matcher format = FORMAT.matcher(left.strip());
            if (format.find()) {
                leftHtml = "html".equalsIgnoreCase(format.group(1));
                left = left.strip().substring(format.end());
            }
            final String leftText = unescape(left).strip();
            pairs.add(new MatchingAndOrdering.Pair(leftHtml ? MoodleText.fromHtml(leftText) : leftText,
                    unescape(right).strip()));
        }
        return Optional.of(pairs);
    }

    /**
     * Las respuestas de una numerica: una sola ({@code 3.14:0.01}, {@code 1..5}) o varias con {@code =} y peso.
     *
     * @param numbers lo que sigue al {@code #}
     * @return las respuestas
     */
    private static List<MoodleAnswer> numericAnswers(final String numbers) {
        final String trimmed = numbers.strip();
        if (trimmed.isEmpty() || trimmed.charAt(0) != RIGHT) {
            return List.of(numeric(cutAtUnescaped(trimmed, "#"), MoodleQuestion.FULL_CREDIT));
        }
        return tokens(trimmed).stream()
                .map(GiftQuestionParser::weighted)
                .map(answer -> numeric(cutAtUnescaped(answer.text(), "#"), answer.fraction()))
                .toList();
    }

    /**
     * Separa la marca y el peso de una respuesta: {@code =} vale 100, {@code ~} vale 0 y {@code %50%} lo que dice.
     *
     * @param token la respuesta, con su marca adelante
     * @return el texto sin la marca ni el peso, y lo que vale
     */
    private static Weighted weighted(final String token) {
        final String text = token.substring(1).strip();
        final Matcher weight = WEIGHT.matcher(text);
        if (weight.find()) {
            return new Weighted(text.substring(weight.end()), new BigDecimal(weight.group(1)));
        }
        return new Weighted(text, token.charAt(0) == RIGHT ? MoodleQuestion.FULL_CREDIT : BigDecimal.ZERO);
    }

    /**
     * Una respuesta numerica. Un rango {@code min..max} acepta lo mismo que su valor del medio con la mitad del
     * ancho como tolerancia, asi que se guarda asi.
     *
     * @param written  el valor como esta escrito, sin devolucion
     * @param fraction lo que vale
     * @return la respuesta con su valor y su tolerancia
     */
    private static MoodleAnswer numeric(final String written, final BigDecimal fraction) {
        final String value = written.strip();
        final int range = value.indexOf("..");
        if (range > 0) {
            try {
                final BigDecimal min = new BigDecimal(value.substring(0, range).strip());
                final BigDecimal max = new BigDecimal(value.substring(range + 2).strip());
                return new MoodleAnswer(min.add(max).divide(TWO).toPlainString(), fraction,
                        max.subtract(min).divide(TWO).abs().toPlainString());
            } catch (NumberFormatException | ArithmeticException notARange) {
                return new MoodleAnswer(value, fraction, "");
            }
        }
        final int colon = value.indexOf(':');
        return colon < 0 ? new MoodleAnswer(value, fraction, "")
                : new MoodleAnswer(value.substring(0, colon), fraction, value.substring(colon + 1));
    }

    /**
     * Parte las respuestas en cada {@code =} o {@code ~} sin escapar.
     *
     * @param answers el texto entre llaves
     * @return cada respuesta, con su marca adelante
     */
    private static List<String> tokens(final String answers) {
        final List<String> tokens = new ArrayList<>();
        int start = 0;
        for (int index = 1; index < answers.length(); index++) {
            final char character = answers.charAt(index);
            if ((character == RIGHT || character == WRONG) && !isEscaped(answers, index)) {
                tokens.add(answers.substring(start, index));
                start = index;
            }
        }
        tokens.add(answers.substring(start));
        return tokens;
    }

    private static String cutAtUnescaped(final String text, final String marker) {
        final int index = indexOfUnescaped(text, marker, 0);
        return index < 0 ? text : text.substring(0, index);
    }

    /**
     * La posicion de un texto que no esta escapado con {@code \}.
     *
     * @param text   donde se busca
     * @param marker lo que se busca
     * @param from   desde donde
     * @return la posicion, o -1 si no esta
     */
    static int indexOfUnescaped(final String text, final String marker, final int from) {
        int index = text.indexOf(marker, from);
        while (index > 0 && isEscaped(text, index)) {
            index = text.indexOf(marker, index + 1);
        }
        return index;
    }

    /**
     * Si el caracter de una posicion esta escapado: lo precede una cantidad impar de barras. Con dos barras antes de
     * una llave, la barra se escapa a si misma y la llave es real.
     *
     * @param text  el texto
     * @param index la posicion del caracter
     * @return {@code true} si esta escapado
     */
    private static boolean isEscaped(final String text, final int index) {
        int backslashes = 0;
        for (int before = index - 1; before >= 0 && text.charAt(before) == '\\'; before--) {
            backslashes++;
        }
        return backslashes % 2 == 1;
    }

    /**
     * El texto sin los escapes de GIFT: {@code \~} es {@code ~} y {@code \n} un salto de linea.
     *
     * @param text el texto escapado
     * @return el texto tal como se lee
     */
    static String unescape(final String text) {
        return ESCAPE.matcher(text).replaceAll(escaped -> "n".equals(escaped.group(1)) ? "\n"
                : Matcher.quoteReplacement(escaped.group(1)));
    }

    private static String abbreviated(final String statement) {
        final String oneLine = statement.replace('\n', ' ').strip();
        return oneLine.length() <= NAME_LENGTH ? oneLine : oneLine.substring(0, NAME_LENGTH).stripTrailing() + "…";
    }

    /**
     * Una respuesta con su marca y su peso ya separados.
     *
     * @param text     el texto de la respuesta, todavia escapado y con su devolucion
     * @param fraction lo que vale, en porcentaje
     */
    private record Weighted(String text, BigDecimal fraction) {
    }

    /**
     * Lo que ya se leyo de una pregunta antes de sus respuestas.
     *
     * @param position  la posicion en el archivo
     * @param name      el titulo, o el principio del enunciado
     * @param statement el enunciado, ya en texto
     * @param html      si el enunciado y las respuestas estan en HTML
     * @param withFile  si trae una imagen o un archivo
     */
    private record Question(long position, String name, String statement, boolean html, boolean withFile) {

        MoodleQuestion of(final String kind, final List<MoodleAnswer> answers) {
            return new MoodleQuestion(position, name, kind, statement, true, answers, null, false, withFile, null, List.of());
        }

        MoodleQuestion matching(final List<MatchingAndOrdering.Pair> pairs) {
            return new MoodleQuestion(position, name, MoodleQuestion.MATCHING, statement, true, List.of(), null, false,
                    withFile, null, pairs);
        }
    }
}
