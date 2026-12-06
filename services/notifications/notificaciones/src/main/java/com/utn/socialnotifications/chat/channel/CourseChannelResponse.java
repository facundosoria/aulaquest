package com.utn.socialnotifications.chat.channel;

import com.utn.socialnotifications.chat.model.ChannelStatus;
import com.utn.socialnotifications.chat.model.ChannelType;
import java.util.List;
import java.util.UUID;

/**
 * Metadata of a course group channel (HU3/1, T06).
 *
 * @param id channel identifier.
 * @param courseId course (cohort) the channel belongs to.
 * @param type channel type, always COURSE_GROUP here.
 * @param status current channel status.
 * @param members people in the channel, with their role.
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseChannelResponse(
        UUID id,
        UUID courseId,
        ChannelType type,
        ChannelStatus status,
        List<CourseChannelMemberResponse> members) {
}
