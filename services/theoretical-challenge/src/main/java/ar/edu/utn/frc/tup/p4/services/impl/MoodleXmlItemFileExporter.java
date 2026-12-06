package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileExporter;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** HU114 CA3 - Moodle XML con texto plano escapado por StAX, sin HTML ni CDATA concatenados. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class MoodleXmlItemFileExporter implements ItemFileExporter {
    /** Nombre canonico del formato en la descarga y en los errores. */
    private static final String FORMAT_NAME = "xml";
    /** El elemento con el texto de un nombre, un enunciado, una respuesta o una categoria. */
    private static final String TEXT = "text";
    /** El formato de texto plano de Moodle: el texto se lee tal cual, sin HTML. */
    private static final String PLAIN_TEXT = "plain_text";
    /** El atributo con el formato de un texto. */
    private static final String FORMAT_ATTRIBUTE = "format";
    /** El elemento de una respuesta. */
    private static final String ANSWER_ELEMENT = "answer";
    /** Nota de la respuesta correcta, como porcentaje de Moodle. */
    private static final String FULL_CREDIT = "100";
    /** XML 1.0 Char: primer caracter imprimible. */
    private static final int FIRST_PRINTABLE = 0x20;
    /** Ultimo punto de codigo anterior a los sustitutos UTF-16. */
    private static final int BEFORE_SURROGATES = 0xD7FF;
    /** Primer punto de codigo posterior a los sustitutos UTF-16. */
    private static final int AFTER_SURROGATES = 0xE000;
    /** Ultimo punto permitido del plano basico. */
    private static final int LAST_BASIC = 0xFFFD;
    /** Primer punto de los planos suplementarios. */
    private static final int FIRST_SUPPLEMENTARY = 0x10000;
    /** Ultimo punto Unicode permitido. */
    private static final int LAST_UNICODE = 0x10FFFF;

    /** @return extension XML */
    @Override
    public String format() {
        return FORMAT_NAME;
    }

    /** @return MIME XML en UTF-8 */
    @Override
    public String contentType() {
        return "application/xml;charset=UTF-8";
    }

    /**
     * @param questions preguntas autorizadas
     * @return documento quiz importable por Moodle
     */
    @Override
    public byte[] export(final List<ItemExportQuestion> questions) {
        final StringWriter output = new StringWriter();
        try {
            final XMLStreamWriter xml = XMLOutputFactory.newFactory().createXMLStreamWriter(output);
            try {
                xml.writeStartDocument(StandardCharsets.UTF_8.name(), "1.0");
                xml.writeStartElement("quiz");
                MoodleCategory current = MoodleCategory.NONE;
                for (final ItemExportQuestion question : questions) {
                    ItemExportCompatibility.requireSimple(question, format());
                    MoodleCategory.requireSeparable(question, format());
                    current = writeCategory(xml, current, question);
                    writeQuestion(xml, question);
                }
                xml.writeEndElement();
                xml.writeEndDocument();
            } finally {
                xml.close();
            }
        } catch (XMLStreamException failed) {
            throw new IllegalStateException("No se pudo generar Moodle XML", failed);
        }
        return output.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Una pregunta de tipo {@code category} cuando la pregunta va a otra categoria que la anterior: en Moodle la
     * categoria vale para las preguntas que siguen, que es como la lee HU109.
     *
     * @param xml      el documento
     * @param current  la categoria de la pregunta anterior
     * @param question la pregunta que sigue
     * @return la categoria de la pregunta
     * @throws XMLStreamException si no se puede escribir
     */
    private static MoodleCategory writeCategory(final XMLStreamWriter xml, final MoodleCategory current,
                                                final ItemExportQuestion question) throws XMLStreamException {
        final MoodleCategory next = new MoodleCategory(question.category(), question.subcategory());
        if (next.equals(current)) {
            return current;
        }
        final String path = MoodleCategory.pathOf(question.category(), question.subcategory());
        requireXmlText(question, path);
        xml.writeStartElement("question");
        xml.writeAttribute("type", "category");
        xml.writeStartElement("category");
        element(xml, TEXT, path);
        xml.writeEndElement();
        xml.writeEndElement();
        return next;
    }

    private static void writeQuestion(final XMLStreamWriter xml, final ItemExportQuestion question) throws XMLStreamException {
        xml.writeStartElement("question");
        xml.writeAttribute("type", switch (question.type()) {
            case MULTIPLE_CHOICE -> "multichoice";
            case TRUE_FALSE -> "truefalse";
            case SHORT_ANSWER -> "shortanswer";
            case NUMERIC -> "numerical";
            case OPEN_ANSWER -> "essay";
            case MATCHING -> "matching";
            case ORDERING -> "ordering";
            default -> throw ItemExportCompatibility.rejected(question, FORMAT_NAME, "tipo no admitido por Moodle XML");
        });
        xml.writeStartElement("name");
        element(xml, TEXT, "item_" + question.itemId() + "_v" + question.versionNumber());
        xml.writeEndElement();
        xml.writeStartElement("questiontext");
        xml.writeAttribute(FORMAT_ATTRIBUTE, PLAIN_TEXT);
        final String statement = ItemExportCompatibility.moodleStatement(question);
        requireXmlText(question, statement);
        element(xml, TEXT, statement);
        xml.writeEndElement();
        element(xml, "defaultgrade", "1");
        element(xml, "penalty", "0");
        writeAnswers(xml, question);
        xml.writeEndElement();
    }

    private static void writeAnswers(final XMLStreamWriter xml, final ItemExportQuestion question) throws XMLStreamException {
        switch (question.type()) {
            case MULTIPLE_CHOICE -> {
                element(xml, "single", "true");
                element(xml, "shuffleanswers", "0");
                final JsonNode options = question.payload().path("options");
                for (int index = 0; index < options.size(); index++) {
                    answer(xml, question, options.get(index).asText(), index == question.criterion().path("correct_index").asInt());
                }
            }
            case TRUE_FALSE -> {
                final boolean correct = question.criterion().path("correct_value").asBoolean();
                answer(xml, question, "true", correct);
                answer(xml, question, "false", !correct);
            }
            case SHORT_ANSWER -> {
                element(xml, "usecase", "0");
                for (final String accepted : ItemExportCompatibility.moodleAnswers(question)) {
                    if (accepted.contains("*")) {
                        throw ItemExportCompatibility.rejected(question, FORMAT_NAME,
                                "Moodle interpreta * como comodin en respuesta corta");
                    }
                    answer(xml, question, accepted, true);
                }
            }
            case NUMERIC -> {
                final JsonNode criterion = question.criterion();
                xml.writeStartElement(ANSWER_ELEMENT);
                xml.writeAttribute("fraction", FULL_CREDIT);
                element(xml, TEXT, criterion.path("expected_value").decimalValue().toPlainString());
                if (criterion.hasNonNull("tolerance")) {
                    element(xml, "tolerance", criterion.path("tolerance").decimalValue().toPlainString());
                }
                xml.writeEndElement();
            }
            case OPEN_ANSWER -> {
                final String rubric = question.criterion().path(ItemExportCompatibility.RUBRIC).asText("");
                if (!rubric.isEmpty()) {
                    requireXmlText(question, rubric);
                    xml.writeStartElement("graderinfo");
                    xml.writeAttribute(FORMAT_ATTRIBUTE, PLAIN_TEXT);
                    element(xml, TEXT, rubric);
                    xml.writeEndElement();
                }
            }
            case MATCHING, ORDERING -> writeList(xml, question);
            default -> throw ItemExportCompatibility.rejected(question, FORMAT_NAME, "tipo no admitido por Moodle XML");
        }
    }

    /**
     * Emparejar como {@code subquestion} (un distractor es una sin texto, como en Moodle) y ordenar como
     * qtype_ordering de todo o nada con todas las respuestas, que es como corrige el banco; la posicion correcta de
     * cada respuesta va en su {@code fraction}, como la guarda qtype_ordering.
     *
     * @param xml      el documento
     * @param question la pregunta, de emparejar u ordenar
     * @throws XMLStreamException si no se puede escribir
     */
    private static void writeList(final XMLStreamWriter xml, final ItemExportQuestion question) throws XMLStreamException {
        if (question.type() == ItemType.ORDERING) {
            element(xml, "layouttype", "VERTICAL");
            element(xml, "selecttype", "ALL");
            element(xml, "selectcount", "0");
            element(xml, "gradingtype", "ALL_OR_NOTHING");
            final List<String> order = MatchingAndOrdering.orderOf(question.criterion());
            for (int index = 0; index < order.size(); index++) {
                requireXmlText(question, order.get(index));
                xml.writeStartElement(ANSWER_ELEMENT);
                xml.writeAttribute("fraction", Integer.toString(index + 1));
                xml.writeAttribute(FORMAT_ATTRIBUTE, PLAIN_TEXT);
                element(xml, TEXT, order.get(index));
                xml.writeEndElement();
            }
            return;
        }
        element(xml, "shuffleanswers", "true");
        for (final MatchingAndOrdering.Pair pair : MatchingAndOrdering.pairsOf(question.criterion())) {
            subquestion(xml, question, pair.left(), pair.right());
        }
        for (final String distractor : MatchingAndOrdering.distractorsOf(question.payload(), question.criterion())) {
            subquestion(xml, question, "", distractor);
        }
    }

    private static void subquestion(final XMLStreamWriter xml, final ItemExportQuestion question, final String left,
                                    final String right) throws XMLStreamException {
        requireXmlText(question, left);
        requireXmlText(question, right);
        xml.writeStartElement("subquestion");
        xml.writeAttribute(FORMAT_ATTRIBUTE, PLAIN_TEXT);
        element(xml, TEXT, left);
        xml.writeStartElement(ANSWER_ELEMENT);
        element(xml, TEXT, right);
        xml.writeEndElement();
        xml.writeEndElement();
    }

    private static void answer(final XMLStreamWriter xml, final ItemExportQuestion question,
                               final String value, final boolean correct) throws XMLStreamException {
        requireXmlText(question, value);
        xml.writeStartElement(ANSWER_ELEMENT);
        xml.writeAttribute("fraction", correct ? FULL_CREDIT : "0");
        xml.writeAttribute(FORMAT_ATTRIBUTE, PLAIN_TEXT);
        element(xml, TEXT, value);
        xml.writeEndElement();
    }

    private static void element(final XMLStreamWriter xml, final String name, final String value) throws XMLStreamException {
        xml.writeStartElement(name);
        xml.writeCharacters(value);
        xml.writeEndElement();
    }

    private static void requireXmlText(final ItemExportQuestion question, final String value) {
        // XML 1.0 solo admite tab, CR/LF y estos rangos Unicode; StAX no siempre los valida.
        if (value.codePoints().anyMatch(code -> !xmlCharacter(code))) {
            throw ItemExportCompatibility.rejected(question, FORMAT_NAME, "contiene caracteres no admitidos por XML 1.0");
        }
    }

    /**
     * Caracteres permitidos por XML 1.0 (quinta edicion), produccion Char.
     * @param code punto de codigo Unicode
     * @return si puede escribirse sin generar XML invalido
     */
    private static boolean xmlCharacter(final int code) {
        return code == '\t' || code == '\n' || code == '\r' || code >= FIRST_PRINTABLE && code <= BEFORE_SURROGATES
                || code >= AFTER_SURROGATES && code <= LAST_BASIC || code >= FIRST_SUPPLEMENTARY && code <= LAST_UNICODE;
    }
}
