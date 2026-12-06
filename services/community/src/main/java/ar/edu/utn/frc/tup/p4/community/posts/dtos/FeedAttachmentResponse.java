package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * One attachment of a feed item.
 * @param id attachment identifier
 * @param filename original filename
 * @param fileSize size in bytes
 * @param previewUrl presigned GET for images, null otherwise
 */
public record FeedAttachmentResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("filename") String filename,
        @JsonProperty("file_size") long fileSize,
        @JsonProperty("preview_url") String previewUrl
) {
}
