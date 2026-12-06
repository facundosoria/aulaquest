package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.ItemFileReader;
import ar.edu.utn.frc.tup.p4.services.impl.MoodleQuestion.MoodleAnswer;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * HU109 - Lee las preguntas de una exportacion de Moodle en formato Moodle XML (#8218).
 *
 * <p>Es un lector mas del diseno por formato: la importacion, el endpoint y la respuesta no cambian. Cada
 * {@code <question>} se lleva al banco con {@link MoodleQuestionMapper}; las de tipo {@code category} no son
 * preguntas: fijan la categoria y subcategoria del banco de las que siguen ({@link MoodleCategory}). El texto de cada
 * enunciado y respuesta en HTML se guarda como texto ({@link MoodleText}).</p>
 *
 * <p>El XML se lee de forma segura: el parser no acepta un {@code DOCTYPE}, asi que no hay entidades externas que
 * lean archivos del servidor ni entidades que se expandan sin fin (escenario 5). La codificacion es la que declara el
 * encabezado del archivo, como la escribe Moodle.</p>
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class MoodleXmlItemFileReader implements ItemFileReader {

    /** La extension del formato. */
    static final String EXTENSION = "xml";

    /** El elemento raiz de una exportacion de Moodle. */
    private static final String QUIZ = "quiz";

    /** El elemento de cada pregunta. */
    private static final String QUESTION = "question";

    /** El tipo de las preguntas que en realidad son categorias. */
    private static final String CATEGORY = "category";

    /** El elemento que trae el texto de un nombre, un enunciado o una respuesta. */
    private static final String TEXT = "text";

    /** El atributo de formato del texto. */
    private static final String FORMAT = "format";

    /** El formato de texto en HTML, el de casi toda exportacion. */
    private static final String HTML = "html";

    /** La correccion todo o nada de qtype_ordering, por nombre o por su valor. */
    static final Set<String> ALL_OR_NOTHING = Set.of("ALL_OR_NOTHING", "-1");

    /** Que el alumno ordene todas las respuestas, por nombre o por su valor. */
    private static final Set<String> ALL_ITEMS = Set.of("ALL", "0");

    /** Lo que Moodle escribe para un valor verdadero. */
    private static final Set<String> TRUE_VALUES = Set.of("true", "1");

    /** La regla de una pregunta cuyo XML no se puede leer (una fraccion que no es un numero, por ejemplo). */
    static final String MALFORMED_QUESTION = "item_import.moodle.malformed";

    /** La caracteristica de Xerces que rechaza cualquier {@code DOCTYPE}. */
    private static final String DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl";

    /**
     * Lee archivos {@code .xml}.
     *
     * @return {@code xml}
     */
    @Override
    public Set<String> extensions() {
        return Set.of(EXTENSION);
    }

    /**
     * Lee cada pregunta del archivo, en orden.
     *
     * @param content el contenido del archivo
     * @return una entrada por pregunta, sin las categorias
     * @throws org.springframework.web.server.ResponseStatusException 400 {@code item_import.file.malformed} si no es
     *                                                                 un Moodle XML o declara un {@code DOCTYPE}
     */
    @Override
    public List<FileEntry> read(final byte[] content) {
        final Element quiz = parse(content).getDocumentElement();
        if (!QUIZ.equals(quiz.getTagName())) {
            throw FileRejections.of(FileRejections.MALFORMED, "");
        }
        final List<FileEntry> entries = new ArrayList<>();
        long position = 0;
        MoodleCategory category = MoodleCategory.NONE;
        for (final Element question : children(quiz, QUESTION)) {
            if (CATEGORY.equals(question.getAttribute("type"))) {
                category = MoodleCategory.of(rawOf(child(question, CATEGORY)));
            } else {
                position++;
                entries.add(MoodleQuestionMapper.map(questionOf(position, question))
                        .inCategory(category.category(), category.subcategory()));
            }
        }
        return entries;
    }

    private static Document parse(final byte[] content) {
        try {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(DISALLOW_DOCTYPE, true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            final DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new Rethrow());
            return builder.parse(new InputSource(new ByteArrayInputStream(content)));
        } catch (SAXException | IOException | ParserConfigurationException malformed) {
            // Un XML roto, un DOCTYPE o un archivo que no es XML: no se lee nada.
            throw FileRejections.of(FileRejections.MALFORMED, malformed);
        }
    }

    private static MoodleQuestion questionOf(final long position, final Element question) {
        final String name = textOf(child(question, "name"));
        try {
            final Element text = child(question, "questiontext");
            final List<MoodleAnswer> answers = new ArrayList<>();
            boolean withFile = embeds(text);
            for (final Element answer : children(question, "answer")) {
                answers.add(new MoodleAnswer(textOf(answer), fractionOf(answer), textOf(child(answer, "tolerance"))));
                withFile = withFile || embeds(answer);
            }
            final List<MatchingAndOrdering.Pair> pairs = new ArrayList<>();
            for (final Element subquestion : children(question, "subquestion")) {
                pairs.add(new MatchingAndOrdering.Pair(textOf(subquestion), textOf(child(subquestion, "answer"))));
                withFile = withFile || embeds(subquestion);
            }
            final String kind = question.getAttribute("type");
            if (MoodleQuestion.ORDERING.equals(kind)) {
                final String rule = orderingRule(question, answers.size());
                if (rule != null) {
                    return MoodleQuestion.unreadable(position, name, rule);
                }
                // qtype_ordering guarda la posicion correcta de cada respuesta en su fraction.
                answers.sort(Comparator.comparing(MoodleAnswer::fraction));
            }
            final Element single = child(question, "single");
            return new MoodleQuestion(position, name, kind, textOf(text),
                    single == null || TRUE_VALUES.contains(single.getTextContent().strip()), answers,
                    textOf(child(question, "graderinfo")), "1".equals(rawOf(child(question, "usecase")).strip()),
                    withFile, null, pairs);
        } catch (NumberFormatException malformed) {
            return MoodleQuestion.unreadable(position, name, MALFORMED_QUESTION);
        }
    }

    /**
     * Si un ordenar de Moodle se corrige igual que en el banco: la secuencia entera, todo o nada, con todas las
     * respuestas. Las otras correcciones de qtype_ordering dan puntaje parcial por posicion, y un subconjunto de
     * respuestas es otra pregunta.
     *
     * @param question la pregunta
     * @param answers  cuantas respuestas tiene
     * @return la regla por la que no se puede importar, o {@code null} si se puede
     */
    private static String orderingRule(final Element question, final int answers) {
        if (!ALL_OR_NOTHING.contains(rawOf(child(question, "gradingtype")).strip().toUpperCase(Locale.ROOT))) {
            return MoodleQuestionMapper.PARTIAL_CREDIT;
        }
        final String selectType = rawOf(child(question, "selecttype")).strip().toUpperCase(Locale.ROOT);
        final String selectCount = rawOf(child(question, "selectcount")).strip();
        final boolean all = ALL_ITEMS.contains(selectType) || selectType.isEmpty();
        final boolean everyAnswer = selectCount.isEmpty() || "0".equals(selectCount)
                || selectCount.matches("\\d+") && Integer.parseInt(selectCount) >= answers;
        return all && everyAnswer ? null : MoodleQuestionMapper.ORDERING_SUBSET;
    }

    /**
     * El texto de un elemento con formato ({@code <questiontext format="html"><text>...}), ya sin HTML.
     *
     * @param element el elemento, o {@code null}
     * @return el texto, o vacio si no hay elemento
     */
    private static String textOf(final Element element) {
        if (element == null) {
            return "";
        }
        final String raw = rawOf(element);
        return HTML.equals(element.getAttribute(FORMAT)) ? MoodleText.fromHtml(raw) : raw.strip();
    }

    private static String rawOf(final Element element) {
        if (element == null) {
            return "";
        }
        final Element text = child(element, TEXT);
        return text == null ? element.getTextContent() : text.getTextContent();
    }

    /**
     * Si el elemento trae un archivo: un {@code file} adjunto, o una imagen o la marca de archivo de Moodle en su HTML.
     *
     * @param element el enunciado o la respuesta, o {@code null}
     * @return {@code true} si trae un archivo
     */
    private static boolean embeds(final Element element) {
        return element != null && (child(element, "file") != null || MoodleText.embedsFile(rawOf(element)));
    }

    private static BigDecimal fractionOf(final Element answer) {
        final String fraction = answer.getAttribute("fraction").strip();
        return fraction.isEmpty() ? BigDecimal.ZERO : new BigDecimal(fraction);
    }

    private static Element child(final Element parent, final String tag) {
        final List<Element> found = children(parent, tag);
        return found.isEmpty() ? null : found.getFirst();
    }

    private static List<Element> children(final Element parent, final String tag) {
        final List<Element> found = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && tag.equals(element.getTagName())) {
                found.add(element);
            }
        }
        return found;
    }

    /** Hace fallar la lectura ante cualquier error, en lugar de escribirlo en la consola y seguir. */
    private static final class Rethrow implements ErrorHandler {

        @Override
        public void warning(final SAXParseException warning) {
            // Una advertencia no impide leer el archivo.
        }

        @Override
        public void error(final SAXParseException error) throws SAXException {
            throw error;
        }

        @Override
        public void fatalError(final SAXParseException error) throws SAXException {
            throw error;
        }
    }
}
