package com.utn.socialnotifications.chat.conversation;

import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Maps the HTTP roster into the facts the rules consume.
 */
public final class ConversationBodies {

    /**
     * Utility class.
     */
    private ConversationBodies() {
        // Mapping only.
    }

    /**
     * Maps a person body.
     *
     * @param body person body.
     * @return person.
     */
    public static Person person(final PersonBody body) {
        return person(body, "person");
    }

    /**
     * Maps a person body read from a named field.
     *
     * @param body person body.
     * @param field body field the person came from, named in the refusal.
     * @return person.
     */
    public static Person person(final PersonBody body, final String field) {
        if (body == null || body.id() == null || body.role() == null) {
            throw InvalidChatRequestException.required(field);
        }
        return new Person(body.id(), body.role());
    }

    /**
     * Maps a course body. A null body means the room is not bound to a course.
     *
     * @param body course body, possibly null.
     * @return snapshot, or null.
     */
    public static CourseSnapshot course(final CourseBody body) {
        if (body == null) {
            return null;
        }
        if (body.id() == null || body.phase() == null) {
            throw InvalidChatRequestException.required("course");
        }
        return new CourseSnapshot(body.id(), body.phase(), ids(body.studentIds()), ids(body.teacherIds()));
    }

    /**
     * Maps people.
     *
     * @param bodies person bodies, possibly null.
     * @return people.
     */
    public static List<Person> people(final List<PersonBody> bodies) {
        List<Person> people = new ArrayList<>();
        if (bodies == null) {
            return people;
        }
        for (PersonBody body : bodies) {
            people.add(person(body, "people"));
        }
        return people;
    }

    /**
     * Maps courses.
     *
     * @param bodies course bodies, possibly null.
     * @return snapshots.
     */
    public static List<CourseSnapshot> courses(final List<CourseBody> bodies) {
        List<CourseSnapshot> courses = new ArrayList<>();
        if (bodies == null) {
            return courses;
        }
        for (CourseBody body : bodies) {
            courses.add(course(body));
        }
        return courses;
    }

    /**
     * Copies identifiers, treating a null list as empty.
     *
     * @param ids identifiers, possibly null.
     * @return a set.
     */
    private static Set<UUID> ids(final List<UUID> ids) {
        if (ids == null) {
            return Set.of();
        }
        return Set.copyOf(ids);
    }
}
