package com.utn.socialnotifications.chat.group;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * Body to add people to a social group.
 *
 * @param memberIds people to add.
 */
public record AddFriendGroupMembersRequest(
        @JsonProperty("member_ids") @NotEmpty @Size(max = MAX_MEMBERS) List<@NotNull UUID> memberIds) {

    /** Maximum allowed members to invite in one request. */
    public static final int MAX_MEMBERS = 50;
}
