package com.utn.socialnotifications.chat.teacher;

import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.CourseSnapshot;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import com.utn.socialnotifications.chat.directory.DirectoryBatchEntry;
import com.utn.socialnotifications.chat.directory.UserDirectoryException;
import com.utn.socialnotifications.chat.directory.UserDirectoryService;
import com.utn.socialnotifications.chat.directory.UserNotFoundException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Proves the academic link between a teacher and a student (HU3/4, T01; L2/L3).
 *
 * <p>The answer comes from the local course projection (HU3/12), never from the caller and never from
 * the courses microservice: a teacher may reach a student only if they met in a course, and the link
 * survives the course being archived or disabled, which is exactly what the projection keeps.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class TeacherStudentRelationshipService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(TeacherStudentRelationshipService.class);

    /** Local course and membership projection. */
    private final CourseProjectionService projections;

    /** Users directory, to resolve the names of the students. */
    private final UserDirectoryService userDirectory;

    /**
     * Creates the service.
     *
     * @param projectionService local projection queries.
     * @param directoryService Users directory, to resolve student names.
     */
    public TeacherStudentRelationshipService(final CourseProjectionService projectionService,
                                             final UserDirectoryService directoryService) {
        this.projections = projectionService;
        this.userDirectory = directoryService;
    }

    /**
     * Returns the course that links a teacher and a student, active or already ended.
     *
     * @param teacherId teacher identifier.
     * @param studentId student identifier.
     * @return the linking course identifier, empty when they never shared a course.
     */
    @Transactional(readOnly = true)
    public Optional<UUID> historicalCourse(final UUID teacherId, final UUID studentId) {
        return projections.teacherStudentCourses(teacherId, studentId).stream().findFirst();
    }

    /**
     * Returns whether a teacher ever taught a student.
     *
     * @param teacherId teacher identifier.
     * @param studentId student identifier.
     * @return true when they share a course, active or historical.
     */
    @Transactional(readOnly = true)
    public boolean linked(final UUID teacherId, final UUID studentId) {
        return !projections.teacherStudentCourses(teacherId, studentId).isEmpty();
    }

    /**
     * Builds the course facts of the link between a teacher and a student, taken from the projection.
     *
     * @param teacherId teacher identifier.
     * @param studentId student identifier.
     * @return the snapshot of the linking course, empty when they never shared one.
     */
    @Transactional(readOnly = true)
    public Optional<CourseSnapshot> snapshotFor(final UUID teacherId, final UUID studentId) {
        final Optional<UUID> courseId = historicalCourse(teacherId, studentId);
        if (courseId.isEmpty()) {
            return Optional.empty();
        }
        final CoursePhase phase = phaseOf(projections.courseStatus(courseId.get()));
        return Optional.of(new CourseSnapshot(courseId.get(), phase,
                Set.of(studentId), Set.of(teacherId)));
    }

    /**
     * Lists the students of a teacher, resolving their names inside the teacher's organization.
     *
     * @param teacherId teacher identifier.
     * @param parentCourseId parent course/subject filter, null for all.
     * @param cohortId specific cohort/commission filter, null for all.
     * @param q free-text search by first name, last name or initial, null/blank for all.
     * @param organizationId gateway-validated organization of the teacher, required.
     * @return matching students.
     */
    @Transactional(readOnly = true)
    public List<TeacherStudentView> studentsOf(final UUID teacherId,
                                               final UUID parentCourseId,
                                               final UUID cohortId,
                                               final String q,
                                               final UUID organizationId) {
        final List<CourseMembershipProjection> memberships =
                projections.studentsOfTeacher(teacherId, parentCourseId, cohortId);
        final List<TeacherStudentView> namedViews = withNames(toUnnamedViews(memberships), organizationId);
        if (q == null || q.isBlank()) {
            return namedViews;
        }

        return namedViews.stream()
                .filter(view -> matchesQuery(view, q))
                .toList();
    }

    /**
     * Lists one page of students of a teacher, resolving their names inside the teacher's organization.
     *
     * <p>When {@code q} is blank, pagination runs at the repository level and only the names of the
     * requested page are fetched from the Users directory.</p>
     *
     * @param teacherId teacher identifier.
     * @param parentCourseId parent course/subject filter, null for all.
     * @param cohortId specific cohort/commission filter, null for all.
     * @param q free-text search by first name, last name or initial, null/blank for all.
     * @param organizationId gateway-validated organization of the teacher, required.
     * @param pageable page number, size and sort.
     * @return page of matching students.
     */
    @Transactional(readOnly = true)
    public Page<TeacherStudentView> studentsOf(final UUID teacherId,
                                               final UUID parentCourseId,
                                               final UUID cohortId,
                                               final String q,
                                               final UUID organizationId,
                                               final Pageable pageable) {
        if (q == null || q.isBlank()) {
            final Page<CourseMembershipProjection> membershipPage =
                    projections.studentsOfTeacher(teacherId, parentCourseId, cohortId, pageable);
            final List<TeacherStudentView> unnamedViews = toUnnamedViews(membershipPage.getContent());
            final List<TeacherStudentView> namedViews = withNames(unnamedViews, organizationId);
            return new PageImpl<>(namedViews, pageable, membershipPage.getTotalElements());
        }
        final List<TeacherStudentView> filtered =
                studentsOf(teacherId, parentCourseId, cohortId, q, organizationId);
        final int total = filtered.size();
        final long offset = pageable.getOffset();
        if (offset >= total) {
            return new PageImpl<>(List.of(), pageable, total);
        }
        final int from = (int) offset;
        final int to = (int) Math.min(offset + pageable.getPageSize(), total);
        return new PageImpl<>(filtered.subList(from, to), pageable, total);
    }

    /**
     * Lists courses and cohorts taught by a teacher.
     *
     * @param teacherId teacher identifier.
     * @return list of teacher courses.
     */
    @Transactional(readOnly = true)
    public List<TeacherCourseView> coursesOf(final UUID teacherId) {
        return projections.coursesOfTeacher(teacherId).stream()
                .map(c -> new TeacherCourseView(
                        c.getCourseId(),
                        c.getDisplayName(),
                        c.getParentCourseId(),
                        c.getCohortName(),
                        c.getStatus()))
                .toList();
    }

    /**
     * Maps student course memberships to unnamed student views with their course metadata.
     *
     * @param memberships student memberships.
     * @return unnamed student views.
     */
    private List<TeacherStudentView> toUnnamedViews(final List<CourseMembershipProjection> memberships) {
        final List<TeacherStudentView> views = new ArrayList<>(memberships.size());
        final Map<UUID, CourseProjection> courseCache = new HashMap<>();

        for (final CourseMembershipProjection membership : memberships) {
            final CourseProjection course = courseCache.computeIfAbsent(membership.getCourseId(),
                    id -> projections.course(id).orElse(null));
            final CourseStatus status = course != null ? course.getStatus() : CourseStatus.DISABLED;
            final UUID parent = course != null ? course.getParentCourseId() : null;
            final String cohortName = course != null ? course.getCohortName() : null;
            final String courseName = course != null ? course.getDisplayName() : null;

            views.add(new TeacherStudentView(
                    membership.getUserId(),
                    membership.getCourseId(),
                    status,
                    null,
                    null,
                    null,
                    parent,
                    cohortName,
                    courseName));
        }
        return views;
    }

    /**
     * Tests if a student view matches a search query by first name, last name or initial.
     *
     * @param view student view.
     * @param q search query.
     * @return true if matches.
     */
    private boolean matchesQuery(final TeacherStudentView view, final String q) {
        if (q == null || q.isBlank()) {
            return true;
        }
        final String query = q.trim().toLowerCase(Locale.ROOT);
        final String first = view.firstNames() != null ? view.firstNames().toLowerCase(Locale.ROOT) : "";
        final String last = view.lastNames() != null ? view.lastNames().toLowerCase(Locale.ROOT) : "";
        final String full = view.fullName() != null ? view.fullName().toLowerCase(Locale.ROOT) : "";

        return first.startsWith(query) || last.startsWith(query) || full.contains(query);
    }

    /**
     * Fills the display name of each student from the Users directory. It is best effort: a directory
     * that is unavailable or a missing account leaves the name null instead of failing the listing.
     *
     * @param views students without names.
     * @param organizationId organization the names are resolved in, required.
     * @return the students with their names when they could be resolved.
     */
    private List<TeacherStudentView> withNames(final List<TeacherStudentView> views, final UUID organizationId) {
        if (views.isEmpty()) {
            return views;
        }
        final List<UUID> ids = views.stream().map(TeacherStudentView::userId).distinct().toList();
        final Map<UUID, DirectoryBatchEntry> entries = new HashMap<>();
        try {
            final List<DirectoryBatchEntry> found = userDirectory.byIds(ids, organizationId);
            for (final DirectoryBatchEntry entry : found) {
                if (entry.found()) {
                    entries.put(entry.userId(), entry);
                }
            }
        } catch (UserDirectoryException | UserNotFoundException ex) {
            LOGGER.warn("Could not resolve the names of the teacher's students", ex);
            return views;
        }
        return views.stream()
                .map(view -> {
                    final DirectoryBatchEntry entry = entries.get(view.userId());
                    final String fullName = entry != null ? nameOf(entry) : view.fullName();
                    final String first = entry != null ? entry.firstNames() : null;
                    final String last = entry != null ? entry.lastNames() : null;
                    return new TeacherStudentView(
                            view.userId(),
                            view.courseId(),
                            view.status(),
                            fullName,
                            first,
                            last,
                            view.parentCourseId(),
                            view.cohortName(),
                            view.courseDisplayName());
                })
                .toList();
    }

    /**
     * Composes the display name of a directory entry.
     *
     * @param entry directory entry.
     * @return the composed name, empty when the entry carries none.
     */
    private static String nameOf(final DirectoryBatchEntry entry) {
        final String first = entry.firstNames() == null ? "" : entry.firstNames();
        final String last = entry.lastNames() == null ? "" : entry.lastNames();
        return (first + " " + last).trim();
    }

    /**
     * Maps the projected course state to the phase the conversation policy reasons with. A draft
     * course is treated as active here: the link exists, and the channel is opened by the teacher.
     *
     * @param status projected state.
     * @return the matching phase.
     */
    private CoursePhase phaseOf(final CourseStatus status) {
        return switch (status) {
            case ARCHIVED -> CoursePhase.ARCHIVED;
            case DISABLED -> CoursePhase.INACTIVE;
            case ACTIVE, DRAFT -> CoursePhase.ACTIVE;
        };
    }
}
