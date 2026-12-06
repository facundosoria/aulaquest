package com.utn.socialnotifications.chat.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * Directory query. The caller passes the roster it already has.
 *
 * @param actor person looking at the list.
 * @param people users to consider.
 * @param courses courses to consider.
 */
public record DirectoryRequest(
        @JsonProperty("actor") @NotNull @Valid PersonBody actor,
        @JsonProperty("people") List<@Valid PersonBody> people,
        @JsonProperty("courses") List<@Valid CourseBody> courses) {
}
