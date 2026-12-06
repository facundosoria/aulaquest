package ar.edu.utn.frc.tup.p4.workspace.validation.domain;

import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Everything a rule may look at: the facts the challenge declares, the inventory of both branches, the content of
 * the few files the validation read and the bounds. It is immutable and shared by all rules, so a rule keeps no
 * state of its own.
 *
 * @param facts what the challenge declares about its template
 * @param main the public branch
 * @param tests the private branch, absent when it does not exist
 * @param limits the bounds of the validation
 * @param blobs the bytes of the files that were read, by branch and path
 * @param missingContent the pieces the layout requires that the commits lack
 */
@SuppressWarnings("PMD.CommentSize")
public record ValidationContext(TemplateContentFacts facts, TemplateTree main, TemplateTree tests,
        ValidationLimits limits, Map<String, byte[]> blobs, List<String> missingContent) {

    /**
     * Copies the collections so the context stays immutable.
     * @param facts what the challenge declares about its template
     * @param main the public branch
     * @param tests the private branch, absent when it does not exist
     * @param limits the bounds of the validation
     * @param blobs the bytes of the files that were read, by branch and path
     * @param missingContent the pieces the layout requires that the commits lack
     */
    public ValidationContext {
        blobs = Map.copyOf(blobs);
        missingContent = List.copyOf(missingContent);
    }

    /**
     * Lists the branches that exist.
     * @return main, and tests when it exists
     */
    public List<TemplateTree> trees() {
        List<TemplateTree> trees = new ArrayList<>();
        trees.add(main);
        if (tests.exists()) {
            trees.add(tests);
        }
        return trees;
    }

    /**
     * Key under which the bytes of a file are kept.
     * @param branch the branch
     * @param path the path
     * @return the key
     */
    public static String key(String branch, String path) {
        return branch + ":" + path;
    }

    /**
     * Returns the bytes of a file, when the validation read it.
     * @param tree the branch
     * @param path the path
     * @return the bytes, empty when the file was not read
     */
    public Optional<byte[]> blob(TemplateTree tree, String path) {
        return Optional.ofNullable(blobs.get(key(tree.branch(), path)));
    }

    /**
     * Returns a file as text, when the validation read it and it is valid UTF-8.
     * @param tree the branch
     * @param path the path
     * @return the text, empty when the file was not read or is not UTF-8
     */
    public Optional<String> text(TemplateTree tree, String path) {
        return blob(tree, path).flatMap(ValidationContext::decode);
    }

    /**
     * Decodes bytes as strict UTF-8.
     * @param bytes the bytes
     * @return the text, empty when the bytes are not valid UTF-8
     */
    public static Optional<String> decode(byte[] bytes) {
        try {
            return Optional.of(StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString());
        } catch (CharacterCodingException notText) {
            return Optional.empty();
        }
    }
}
