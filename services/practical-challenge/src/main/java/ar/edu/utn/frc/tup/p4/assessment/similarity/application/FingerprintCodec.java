package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.Fingerprint;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.FingerprintSet;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/** Compact JSON form of a {@link FingerprintSet}: the files, and one array of five numbers per fingerprint. */
@Component
@SuppressWarnings("PMD.CommentSize")
public class FingerprintCodec {

    /** Position of the last line in a fingerprint array. */
    private static final int END_LINE = 3;

    /** Position of the first token in a fingerprint array. */
    private static final int TOKEN = 4;

    /** Shared JSON mapper. */
    private final JsonMapper json;

    /**
     * Creates the codec.
     * @param jsonMapper the shared JSON mapper
     */
    public FingerprintCodec(JsonMapper jsonMapper) {
        this.json = jsonMapper;
    }

    /**
     * Writes a set as JSON.
     * @param set the fingerprints
     * @return the JSON text
     */
    public String write(FingerprintSet set) {
        ObjectNode root = json.createObjectNode();
        ArrayNode files = root.putArray("files");
        set.files().forEach(files::add);
        ArrayNode prints = root.putArray("prints");
        for (Fingerprint print : set.prints()) {
            prints.addArray().add(print.hash()).add(print.file()).add(print.startLine()).add(print.endLine())
                    .add(print.token());
        }
        return json.writeValueAsString(root);
    }

    /**
     * Reads a set back.
     * @param text the JSON written by {@link #write}
     * @param effectiveTokens tokens left after the starter, stored next to the JSON
     * @return the fingerprints
     */
    public FingerprintSet read(String text, int effectiveTokens) {
        JsonNode root = json.readTree(text);
        List<String> files = new ArrayList<>();
        root.path("files").forEach(file -> files.add(file.asString()));
        List<Fingerprint> prints = new ArrayList<>();
        for (JsonNode print : root.path("prints")) {
            prints.add(new Fingerprint(print.get(0).asLong(), print.get(1).asInt(), print.get(2).asInt(),
                    print.get(END_LINE).asInt(), print.path(TOKEN).asInt(0)));
        }
        return new FingerprintSet(files, prints, effectiveTokens);
    }
}
