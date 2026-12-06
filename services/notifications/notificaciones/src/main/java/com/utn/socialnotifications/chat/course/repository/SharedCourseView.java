package com.utn.socialnotifications.chat.course.repository;

import java.util.UUID;

/**
 * One active course two people share.
 */
public interface SharedCourseView {

    /**
     * @return the other person of the pair.
     */
    UUID getPeerId();

    /**
     * @return shared course (cohort) identifier.
     */
    UUID getCourseId();

    /**
     * @return visible course name, or {@code null} when Courses never sent one.
     */
    String getDisplayName();

    /**
     * @return commission or group name, or {@code null}.
     */
    String getCohortName();
}
