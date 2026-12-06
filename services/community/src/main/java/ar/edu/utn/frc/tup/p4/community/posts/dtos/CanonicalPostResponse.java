package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Original question a duplicated question points to.
 *
 * @param id identifier of the original question
 * @param title title of the original question
 */
public record CanonicalPostResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("title") String title
) {
}
