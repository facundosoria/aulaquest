package ar.edu.utn.frc.tup.p4.services.impl;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * HU109 - El texto de un enunciado de Moodle, que viene en HTML: ningun HTML del archivo llega al banco tal cual.
 *
 * <p>Se quitan las etiquetas y se decodifican las entidades ({@code &lt;} vuelve a ser {@code <}). Los saltos de linea
 * salen de los bloques (p, br, li...), y el contenido de los bloques de codigo (pre) se conserva tal cual, con sus
 * espacios y saltos: es el codigo de la pregunta (escenario 3). Fuera de esos bloques, los espacios se juntan como los
 * junta el navegador.</p>
 */
final class MoodleText {

    /** La marca con la que Moodle exporta un archivo adjunto al enunciado. */
    static final String PLUGIN_FILE = "@@PLUGINFILE@@";

    /** Las etiquetas que traen un archivo o un recurso de afuera: el banco no las puede guardar. */
    private static final String EMBEDDED = "img, object, embed, video, audio, iframe, source, picture";

    /** Las etiquetas que el navegador muestra en su propio renglon. */
    private static final Set<String> BLOCKS = Set.of("p", "div", "li", "ul", "ol", "pre", "blockquote", "table", "tr",
            "h1", "h2", "h3", "h4", "h5", "h6", "section", "article", "header", "footer", "hr", "dl", "dt", "dd");

    /** El salto de linea. */
    private static final char NEW_LINE = '\n';

    /** El salto de linea de HTML. */
    private static final String BREAK = "br";

    /** El bloque de codigo, cuyo texto se conserva tal cual. */
    private static final String PRE = "pre";

    /** Espacios que el navegador junta en uno, incluido el espacio duro. */
    private static final Pattern SPACES = Pattern.compile("[\\s\\u00A0]+");

    /** Mas de una linea en blanco seguida. */
    private static final Pattern BLANK_LINES = Pattern.compile("\\n{3,}");

    /** Espacios al final de un renglon. */
    private static final Pattern TRAILING_SPACES = Pattern.compile("[ \\t]+\\n");

    private MoodleText() {
    }

    /**
     * El texto de un fragmento HTML.
     *
     * <p>Los espacios de los bordes, al final de cada renglon y las lineas en blanco de mas se limpian solo fuera de
     * los bloques de codigo: dentro de {@code pre} no se toca ni un espacio, tampoco la sangria de la primera linea.</p>
     *
     * @param html el fragmento, como lo exporta Moodle
     * @return el texto, sin etiquetas
     */
    static String fromHtml(final String html) {
        final StringBuilder out = new StringBuilder();
        final List<int[]> code = new ArrayList<>();
        NodeTraversor.traverse(new TextCollector(out, code), Jsoup.parseBodyFragment(html).body());
        final StringBuilder text = new StringBuilder();
        int cursor = 0;
        for (final int[] range : code) {
            text.append(prose(out.substring(cursor, range[0]), cursor == 0, false)).append(out, range[0], range[1]);
            cursor = range[1];
        }
        return text.append(prose(out.substring(cursor), cursor == 0, true)).toString();
    }

    /**
     * Limpia un tramo de texto que no es codigo.
     *
     * @param prose   el tramo
     * @param leading si es el principio del enunciado: se le quitan los espacios de adelante
     * @param end     si es el final del enunciado: se le quitan los espacios de atras
     * @return el tramo limpio
     */
    private static String prose(final String prose, final boolean leading, final boolean end) {
        final String lines = BLANK_LINES.matcher(TRAILING_SPACES.matcher(prose).replaceAll("\n")).replaceAll("\n\n");
        final String start = leading ? lines.stripLeading() : lines;
        return end ? start.stripTrailing() : start;
    }

    /**
     * Si el fragmento trae un archivo adjunto o una imagen: el banco guarda texto, asi que la pregunta no se puede
     * importar igual.
     *
     * @param html el fragmento
     * @return {@code true} si trae una imagen, un archivo de Moodle o un recurso embebido
     */
    static boolean embedsFile(final String html) {
        return html.contains(PLUGIN_FILE) || !Jsoup.parseBodyFragment(html).select(EMBEDDED).isEmpty();
    }

    private static boolean insidePre(final Node node) {
        for (Node parent = node.parent(); parent != null; parent = parent.parent()) {
            if (parent instanceof Element element && PRE.equals(element.normalName())) {
                return true;
            }
        }
        return false;
    }

    private static void breakLine(final StringBuilder out) {
        if (!out.isEmpty() && out.charAt(out.length() - 1) != NEW_LINE) {
            out.append(NEW_LINE);
        }
    }

    /**
     * Junta el texto de cada nodo, con los saltos de los bloques.
     *
     * @param out  donde se junta el texto
     * @param code donde empieza y termina, en {@code out}, cada tramo de codigo, que despues no se toca
     */
    private record TextCollector(StringBuilder out, List<int[]> code) implements NodeVisitor {

        @Override
        public void head(final Node node, final int depth) {
            if (node instanceof TextNode text) {
                append(text);
            } else if (node instanceof Element element) {
                if (BREAK.equals(element.normalName())) {
                    out.append(NEW_LINE);
                } else if (BLOCKS.contains(element.normalName())) {
                    breakLine(out);
                }
            }
        }

        @Override
        public void tail(final Node node, final int depth) {
            if (node instanceof Element element && BLOCKS.contains(element.normalName())) {
                breakLine(out);
            }
        }

        private void append(final TextNode text) {
            if (insidePre(text)) {
                final int start = out.length();
                out.append(text.getWholeText());
                code.add(new int[] {start, out.length()});
                return;
            }
            final String collapsed = SPACES.matcher(text.getWholeText()).replaceAll(" ");
            // Al empezar un renglon, el espacio que dejo la sangria del HTML no es parte del texto.
            final boolean lineStart = out.isEmpty() || out.charAt(out.length() - 1) == NEW_LINE;
            out.append(lineStart ? collapsed.stripLeading() : collapsed);
        }
    }
}
