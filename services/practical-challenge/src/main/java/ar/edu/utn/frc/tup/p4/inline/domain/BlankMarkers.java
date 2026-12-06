package ar.edu.utn.frc.tup.p4.inline.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Blank markers of a code completion source. A blank is written in the code
 * as {@code /*@blank id=cond@*}{@code /}; the student sees it numbered, as
 * {@code [[1]]}, in the order the blanks first appear.
 */

public final class BlankMarkers {

    /**
     * A blank marker; the group is the blank id.
     */
    private static final Pattern MARKER = Pattern.compile("/\\*@blank id=([A-Za-z0-9_-]+)@\\*/");

    private BlankMarkers() {
    }

    /**
     * Lists the blank ids of a source, in order, repeated ids included.
     * @param source the source code
     * @return the ids of its markers
     */
    public static List<String> ids(String source) {
        List<String> ids = new ArrayList<>();
        if (source == null) {
            return ids;
        }
        Matcher matcher = MARKER.matcher(source);
        while (matcher.find()) {
            ids.add(matcher.group(1));
        }
        return ids;
    }

    /**
     * Numbers the blanks of a source in the order they first appear.
     * @param source the source code
     * @return the number of each blank id, starting at 1
     */
    public static Map<String, Integer> numbers(String source) {
        Map<String, Integer> numbers = new LinkedHashMap<>();
        for (String id : ids(source)) {
            numbers.putIfAbsent(id, numbers.size() + 1);
        }
        return numbers;
    }

    /**
     * Replaces every marker with its numbered placeholder.
     * @param source the source code
     * @return the code the student reads
     */
    public static String render(String source) {
        if (source == null) {
            return "";
        }
        Map<String, Integer> numbers = numbers(source);
        Matcher matcher = MARKER.matcher(source);
        StringBuilder rendered = new StringBuilder(source.length());
        while (matcher.find()) {
            matcher.appendReplacement(rendered, Matcher.quoteReplacement(
                    "[[" + numbers.get(matcher.group(1)) + "]]"));
        }
        matcher.appendTail(rendered);
        return rendered.toString();
    }
}
