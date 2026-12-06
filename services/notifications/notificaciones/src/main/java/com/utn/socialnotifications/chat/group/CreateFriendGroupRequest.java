package com.utn.socialnotifications.chat.group;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * Body to create a social group of friends.
 *
 * @param title optional display name.
 * @param memberIds people to add besides the caller.
 */
public record CreateFriendGroupRequest(
        @JsonProperty("title") @Size(max = MAX_TITLE_LENGTH) String title,
        @JsonProperty("member_ids") @NotEmpty @Size(max = MAX_MEMBERS) List<@NotNull UUID> memberIds) {

    /** Maximum allowed characters for group title. */
    public static final int MAX_TITLE_LENGTH = 120;

    /** Maximum allowed members to invite in one request. */
    public static final int MAX_MEMBERS = 50;
}
