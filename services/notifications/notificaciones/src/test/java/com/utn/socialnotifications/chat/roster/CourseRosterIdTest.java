package com.utn.socialnotifications.chat.roster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class CourseRosterIdTest {

    @Test
    void constructors_and_equality_work() {
        UUID courseId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        CourseRosterId id = new CourseRosterId(courseId, studentId);
        CourseRosterId same = new CourseRosterId(courseId, studentId);

        assertEquals(id, id);
        assertEquals(id, same);
        assertEquals(id.hashCode(), same.hashCode());
        assertNotEquals(id, new CourseRosterId(courseId, UUID.randomUUID()));
        assertNotEquals(id, new CourseRosterId());
        assertNotEquals(id, "id");
    }
}
