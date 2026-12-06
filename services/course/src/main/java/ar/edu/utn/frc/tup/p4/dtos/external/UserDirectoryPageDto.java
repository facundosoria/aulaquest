package ar.edu.utn.frc.tup.p4.dtos.external;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * One page of the users directory search (GET /api/users/search), keeping only
 * what Courses reads from it.
 *
 * @param content accounts matching the term in this page
 * @param totalPages number of pages the search has
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UserDirectoryPageDto(
        @JsonProperty("content") List<Entry> content,
        @JsonProperty("total_pages") Integer totalPages) {

    /**
     * One account of the directory.
     *
     * @param userId id of the account
     * @param email login email of the account
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entry(@JsonProperty("user_id") String userId, @JsonProperty("email") String email) {
    }
}
