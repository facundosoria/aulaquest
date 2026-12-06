package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class AuthorizationWiringTest {

    @Autowired
    private List<AuthorizationRule> rules;

    @Test
    void theRoomRuleRunsBeforeThePairRule() {
        int room = indexOf(RoomWriteRule.class);
        int pair = indexOf(StudentPairRule.class);

        assertTrue(room >= 0 && pair >= 0, "both rules must be registered");
        assertTrue(room < pair, "the room rule must run first");
    }

    @Test
    void theCourseGroupRuleRunsBeforeTheRoomRule() {
        int courseGroup = indexOf(CourseGroupChannelAuthorizationRule.class);
        int room = indexOf(RoomWriteRule.class);

        assertTrue(courseGroup >= 0 && room >= 0, "both rules must be registered");
        assertTrue(courseGroup < room, "the course group rule must run first, so it owns the 422");
    }

    @Test
    void theTeacherDirectRuleRunsBetweenTheCourseGroupAndTheRoomRules() {
        int courseGroup = indexOf(CourseGroupChannelAuthorizationRule.class);
        int teacher = indexOf(TeacherDirectAuthorizationRule.class);
        int room = indexOf(RoomWriteRule.class);

        assertTrue(courseGroup >= 0 && teacher >= 0 && room >= 0, "the three rules must be registered");
        assertTrue(courseGroup < teacher, "the course group rule runs first");
        assertTrue(teacher < room, "the teacher rule must run before the room rule, so it owns the 403");
    }

    @Test
    void theAdminSupportRuleIsRegistered() {
        assertTrue(indexOf(AdminSupportAuthorizationRule.class) >= 0, "the admin support rule must be registered");
    }

    private int indexOf(final Class<? extends AuthorizationRule> type) {
        for (int i = 0; i < rules.size(); i++) {
            if (type.isInstance(rules.get(i))) {
                return i;
            }
        }
        return -1;
    }
}
