package ar.edu.utn.frc.tup.p4.demo;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * What the demo front shows before the student starts: statement, starter
 * files and the public test cases.
 * @param challengeId the challenge id
 * @param title the challenge title
 * @param statement the statement, in Markdown
 * @param starterFiles the starter files, with their path in the repository
 * @param publicTests the public test cases
 */
@SuppressWarnings("PMD.CommentSize")
public record DemoChallengeResponse(@JsonProperty("challenge_id") String challengeId, String title,
        String statement, @JsonProperty("starter_files") List<StarterFile> starterFiles,
        @JsonProperty("public_tests") List<PublicTest> publicTests) {

    /**
     * A starter file.
     * @param path the path in the repository
     * @param content the content of the file
     */
    public record StarterFile(String path, String content) {
    }

    /**
     * A public test case.
     * @param id the case id
     * @param input the standard input of the case
     * @param expectedOutput the expected standard output
     */
    public record PublicTest(String id, String input,
            @JsonProperty("expected_output") String expectedOutput) {
    }
}
