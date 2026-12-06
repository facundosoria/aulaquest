package ar.edu.utn.frc.tup.p4.community.agentnotes.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Course material the agent used for its reply.
 *
 * @param documentId document identifier in llm-service
 * @param documentName name of the document
 * @param pageNumber page of the excerpt, or null
 * @param chunkIndex position of the excerpt in the document
 * @param excerpt cited text
 */
// The record docs (one @param per component) exceed the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record AgentNoteCitationResponse(
        @JsonProperty("document_id")
        UUID documentId,
        @JsonProperty("document_name")
        String documentName,
        @JsonProperty("page_number")
        Integer pageNumber,
        @JsonProperty("chunk_index")
        Integer chunkIndex,
        @JsonProperty("excerpt")
        String excerpt) {
}
