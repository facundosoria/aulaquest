package ar.edu.utn.frc.tup.p4.workspace.support;

import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Builds a template save body with the refs the editor actually observed. The
 * tests read them from the authoring endpoint first, exactly like the UI does,
 * so a save never relies on an omitted base.
 */
public final class TemplateSyncRequests {

    private static final String MAIN_REF = "refs/heads/main";

    private static final String TESTS_REF = "refs/heads/tests";

    private TemplateSyncRequests() {
    }

    /**
     * Builds the JSON body of a template save after reading the observed refs.
     * @param mockMvc the test MVC client
     * @param challengesPath the private challenges path
     * @param challengeId the challenge id
     * @param headers the authenticated caller headers
     * @param filesJson the JSON array of files
     * @return the request body including expected_refs
     * @throws Exception when the authoring read fails
     */
    public static String body(MockMvc mockMvc, String challengesPath, String challengeId, HttpHeaders headers,
            String filesJson) throws Exception {
        return body(mockMvc, challengesPath, challengeId, headers, filesJson, "[]");
    }

    /**
     * Builds the JSON body of a template save after reading the observed refs.
     * @param mockMvc the test MVC client
     * @param challengesPath the private challenges path
     * @param challengeId the challenge id
     * @param headers the authenticated caller headers
     * @param filesJson the JSON array of files
     * @param deletedPathsJson the JSON array of deleted paths
     * @return the request body including expected_refs
     * @throws Exception when the authoring read fails
     */
    public static String body(MockMvc mockMvc, String challengesPath, String challengeId, HttpHeaders headers,
            String filesJson, String deletedPathsJson) throws Exception {
        MvcResult read = mockMvc.perform(get(challengesPath + "/" + challengeId + "/template/files")
                        .headers(headers))
                .andExpect(status().isOk()).andReturn();
        List<String> refs = new ArrayList<>();
        refs.add(ref(MAIN_REF, read.getResponse().getHeader("X-Template-Main-Sha")));
        refs.add(ref(TESTS_REF, read.getResponse().getHeader("X-Template-Tests-Sha")));
        return "{\"files\":" + filesJson + ",\"deleted_paths\":" + deletedPathsJson
                + ",\"commit_message\":\"Save content\",\"expected_refs\":["
                + String.join(",", refs) + "]}";
    }

    private static String ref(String ref, String sha) {
        String observed = sha == null ? "0".repeat(40) : sha;
        return "{\"ref\":\"" + ref + "\",\"sha\":\"" + observed + "\"}";
    }
}
