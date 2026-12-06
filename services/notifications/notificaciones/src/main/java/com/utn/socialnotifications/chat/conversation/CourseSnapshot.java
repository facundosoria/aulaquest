package com.utn.socialnotifications.chat.conversation;

import java.util.Set;
import java.util.UUID;

/**
 * Course facts supplied by the courses service. Chat does not own the roster.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CourseSnapshot {

    /** Course identifier. */
    private final UUID boundCourseId;

    /** Current phase. */
    private final CoursePhase currentPhase;

    /** Students enrolled in the course. */
    private final Set<UUID> enrolledStudents;

    /** Teachers of the course. */
    private final Set<UUID> courseTeachers;

    /**
     * Copies the roster so a later edit of the caller's set does not change the snapshot.
     *
     * @param courseId course identifier.
     * @param coursePhase current phase.
     * @param students enrolled students.
     * @param teachers teachers of the course.
     */
    public CourseSnapshot(final UUID courseId, final CoursePhase coursePhase,
                          final Set<UUID> students, final Set<UUID> teachers) {
        this.boundCourseId = courseId;
        this.currentPhase = coursePhase;
        this.enrolledStudents = Set.copyOf(students);
        this.courseTeachers = Set.copyOf(teachers);
    }

    /**
     * Gets the course identifier.
     *
     * @return course identifier.
     */
    public UUID id() {
        return boundCourseId;
    }

    /**
     * Gets the phase.
     *
     * @return current phase.
     */
    public CoursePhase phase() {
        return currentPhase;
    }

    /**
     * Gets the enrolled students.
     *
     * @return student identifiers.
     */
    public Set<UUID> studentIds() {
        return enrolledStudents;
    }

    /**
     * Gets the teachers.
     *
     * @return teacher identifiers.
     */
    public Set<UUID> teacherIds() {
        return courseTeachers;
    }

    /**
     * Returns whether the user is enrolled as a student.
     *
     * @param userId user identifier.
     * @return true when the user is in the student roster.
     */
    public boolean hasStudent(final UUID userId) {
        return enrolledStudents.contains(userId);
    }

    /**
     * Returns whether the user teaches the course.
     *
     * @param userId user identifier.
     * @return true when the user is in the teacher roster.
     */
    public boolean hasTeacher(final UUID userId) {
        return courseTeachers.contains(userId);
    }
}
