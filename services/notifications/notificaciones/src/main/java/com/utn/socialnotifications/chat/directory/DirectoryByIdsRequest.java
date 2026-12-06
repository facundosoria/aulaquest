package com.utn.socialnotifications.chat.directory;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Body of the Users directory batch lookup by id (HU3/4, T06).
 *
 * @param userIds identifiers to look up, at most 200.
 */
public record DirectoryByIdsRequest(@JsonProperty("user_ids") List<UUID> userIds) {
}
