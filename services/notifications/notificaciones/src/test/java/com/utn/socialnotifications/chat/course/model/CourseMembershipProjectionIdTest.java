package com.utn.socialnotifications.chat.course.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class CourseMembershipProjectionIdTest {

    @Test
    void constructors_getters_and_equality_work() {
        UUID courseId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        CourseMembershipProjectionId id = new CourseMembershipProjectionId(courseId, userId);
        CourseMembershipProjectionId same = new CourseMembershipProjectionId(courseId, userId);
        CourseMembershipProjectionId empty = new CourseMembershipProjectionId();

        assertEquals(courseId, id.getCourseId());
        assertEquals(userId, id.getUserId());
        assertNull(empty.getCourseId());
        assertNull(empty.getUserId());
        assertEquals(id, id);
        assertEquals(id, same);
        assertEquals(id.hashCode(), same.hashCode());
        assertNotEquals(id, new CourseMembershipProjectionId(courseId, UUID.randomUUID()));
        assertNotEquals(id, "id");
    }
}
