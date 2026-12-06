package ar.edu.utn.frc.tup.p4.inline.domain;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlKeyParser;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Reads the YAML answer key of an inline challenge into an
 * {@link AnswerKey}. It only checks the shape of the file; whether the key
 * matches its source is {@link AnswerKeyValidator}'s job. The YAML is loaded
 * with a safe constructor, so the file can never build arbitrary objects.
 */

public final class AnswerKeyParser {

    /**
     * The only schema version this parser reads.
     */
    private static final int SCHEMA_VERSION = 1;

    /**
     * Key of the identifier of a bug or a blank.
     */
    private static final String ID = "id";

    /**
     * Key of the type of the key.
     */
    private static final String TYPE = "type";

    private AnswerKeyParser() {
    }

    /**
     * Parses an answer key of a Java challenge.
     * @param yaml the content of the answer key file
     * @return the answer key
     * @throws InvalidAnswerKeyException when the file is not a valid key
     */
    public static AnswerKey parse(String yaml) {
        return parse(yaml, AnswerKey.DEFAULT_SOURCE);
    }

    /**
     * Parses an answer key.
     * @param yaml the content of the answer key file
     * @param defaultSource the main source of the challenge language, shown
     *        to the student when a bug hunting or code completion key names none
     * @return the answer key
     * @throws InvalidAnswerKeyException when the file is not a valid key
     */
    public static AnswerKey parse(String yaml, String defaultSource) {
        List<String> problems = new ArrayList<>();
        Map<?, ?> root = load(yaml, problems).orElseThrow(() -> new InvalidAnswerKeyException(problems));
        Object version = root.get("schema_version");
        if (!(version instanceof Integer number) || number != SCHEMA_VERSION) {
            problems.add("schema_version must be " + SCHEMA_VERSION);
        }
        ChallengeType type = enumValue(ChallengeType.class, root.get(TYPE), TYPE, problems);
        ScoringMode scoringMode = root.get("scoring_mode") == null ? null
                : enumValue(ScoringMode.class, root.get("scoring_mode"), "scoring_mode", problems);
        String source = text(root.get("source"));
        SqlAnswerKey sql = null;
        if (type == ChallengeType.SQL_QUERY) {
            sql = SqlKeyParser.parse(root, problems);
            source = source == null ? SqlKeyParser.STARTER_PATH : source;
        } else if (source == null) {
            source = defaultSource;
        }
        List<BugEntry> bugs = bugs(root.get("bugs"), problems);
        List<BlankEntry> blanks = blanks(root.get("blanks"), problems);
        if (!problems.isEmpty()) {
            throw new InvalidAnswerKeyException(problems);
        }
        return new AnswerKey(type, scoringMode, source, bugs, blanks, sql);
    }

    private static Optional<Map<?, ?>> load(String yaml, List<String> problems) {
        if (yaml == null || yaml.isBlank()) {
            problems.add("the answer key is empty");
            return Optional.empty();
        }
        try {
            Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
            if (loaded instanceof Map<?, ?> map) {
                return Optional.of(map);
            }
            problems.add("the answer key must be a YAML mapping");
        } catch (YAMLException malformed) {
            problems.add("the answer key is not valid YAML");
        }
        return Optional.empty();
    }

    private static List<BugEntry> bugs(Object value, List<String> problems) {
        List<BugEntry> bugs = new ArrayList<>();
        for (Map<?, ?> item : items(value, "bugs", problems)) {
            String id = text(item.get(ID));
            Object lines = item.get("lines");
            if (lines instanceof Map<?, ?> range && range.get("from") instanceof Integer from
                    && range.get("to") instanceof Integer to) {
                bugs.add(new BugEntry(id, new LineRange(from, to), text(item.get("description"))));
            } else {
                problems.add("bug " + id + " needs lines with integer from and to");
            }
        }
        return bugs;
    }

    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private static List<BlankEntry> blanks(Object value, List<String> problems) {
        List<BlankEntry> blanks = new ArrayList<>();
        for (Map<?, ?> item : items(value, "blanks", problems)) {
            String id = text(item.get(ID));
            BlankKind kind = enumValue(BlankKind.class, item.get("kind"), "blank " + id + " kind", problems);
            blanks.add(new BlankEntry(id, kind, texts(item.get("options")), text(item.get("correct")),
                    texts(item.get("accepted"))));
        }
        return blanks;
    }

    private static List<String> texts(Object value) {
        List<String> texts = new ArrayList<>();
        if (value instanceof List<?> listed) {
            listed.forEach(item -> texts.add(text(item)));
        }
        return texts;
    }

    private static List<Map<?, ?>> items(Object value, String field, List<String> problems) {
        List<Map<?, ?>> items = new ArrayList<>();
        if (value == null) {
            return items;
        }
        if (!(value instanceof List<?> listed)) {
            problems.add(field + " must be a list");
            return items;
        }
        for (Object item : listed) {
            if (item instanceof Map<?, ?> map) {
                items.add(map);
            } else {
                problems.add("every entry of " + field + " must be a mapping");
            }
        }
        return items;
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, Object value, String field, List<String> problems) {
        String name = text(value);
        if (name == null) {
            problems.add(field + " is required");
            return null;
        }
        try {
            return Enum.valueOf(type, name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            problems.add(field + " has an unknown value: " + name);
            return null;
        }
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
