package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A stretch of code two submissions share.
 *
 * @param fileA file of the first submission
 * @param startLineA first line in the first submission
 * @param endLineA last line in the first submission
 * @param fileB file of the second submission
 * @param startLineB first line in the second submission
 * @param endLineB last line in the second submission
 * @param snippetA bounded text of the first side, null when it could not be read
 * @param snippetB bounded text of the second side, null when it could not be read
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record MatchedFragment(
        @JsonProperty("file_a") String fileA,
        @JsonProperty("start_line_a") int startLineA,
        @JsonProperty("end_line_a") int endLineA,
        @JsonProperty("file_b") String fileB,
        @JsonProperty("start_line_b") int startLineB,
        @JsonProperty("end_line_b") int endLineB,
        @JsonProperty("snippet_a") String snippetA,
        @JsonProperty("snippet_b") String snippetB) {

    /**
     * The same fragment with the text of both sides.
     * @param textA bounded text of the first side
     * @param textB bounded text of the second side
     * @return the fragment with its snippets
     */
    public MatchedFragment withSnippets(String textA, String textB) {
        return new MatchedFragment(fileA, startLineA, endLineA, fileB, startLineB, endLineB, textA, textB);
    }

    /**
     * The same fragment seen from the other submission.
     * @return the fragment with both sides exchanged
     */
    public MatchedFragment swapped() {
        return new MatchedFragment(fileB, startLineB, endLineB, fileA, startLineA, endLineA, snippetB, snippetA);
    }

    /**
     * Lines the fragment covers on the first side.
     * @return the line count
     */
    public int linesA() {
        return endLineA - startLineA + 1;
    }
}
