package com.utn.socialnotifications.chat.teacher;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;

/**
 * HTTP tests of {@link TeacherController} (HU3/4, T06).
 */
@DisplayName("HU3/4 / T06 — Teacher students endpoint")
class TeacherControllerTest {

    private TeacherStudentRelationshipService relationship;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        relationship = mock(TeacherStudentRelationshipService.class);
        mockMvc = WireMockMvc.standalone(new TeacherController(relationship))
                .setControllerAdvice(new ConversationExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("It lists the teacher's students with default pagination and X-Total-Count header")
    void listsTheStudentsOfTheTeacher() throws Exception {
        UUID teacher = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID course = UUID.randomUUID();
        UUID organization = UUID.randomUUID();
        TeacherStudentView view = new TeacherStudentView(student, course, CourseStatus.ARCHIVED, "Ada Lovelace");
        when(relationship.studentsOf(eq(teacher), isNull(), isNull(), isNull(), eq(organization), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(view), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/notifications/chat/teacher/students")
                        .param("scope", "all")
                        .header("X-User-Id", teacher)
                        .header("X-Organization-Id", organization))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$[0].user_id").value(student.toString()))
                .andExpect(jsonPath("$[0].course_id").value(course.toString()))
                .andExpect(jsonPath("$[0].status").value("ARCHIVED"))
                .andExpect(jsonPath("$[0].full_name").value("Ada Lovelace"));

        verify(relationship).studentsOf(eq(teacher), isNull(), isNull(), isNull(), eq(organization),
                argThat(p -> p.getPageNumber() == 0 && p.getPageSize() == TeacherController.DEFAULT_PAGE_SIZE));
    }

    @Test
    @DisplayName("An unknown scope is a bad request")
    void rejectsAnUnknownScope() throws Exception {
        mockMvc.perform(get("/api/notifications/chat/teacher/students")
                        .param("scope", "mine")
                        .header("X-User-Id", UUID.randomUUID()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Lists filtered students by parent course, cohort and search query")
    void listsFilteredStudents() throws Exception {
        final UUID teacher = UUID.randomUUID();
        final UUID student = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID parentCourse = UUID.randomUUID();
        final UUID organization = UUID.randomUUID();

        TeacherStudentView view = new TeacherStudentView(student, course, CourseStatus.ACTIVE, "Ada Lovelace",
                "Ada", "Lovelace", parentCourse, "Grupo 1", "Programacion");
        when(relationship.studentsOf(eq(teacher), eq(parentCourse), eq(course), eq("Ada"),
                eq(organization), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(view), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/notifications/chat/teacher/students")
                        .param("scope", "all")
                        .param("parent_course_id", parentCourse.toString())
                        .param("course_id", course.toString())
                        .param("q", "Ada")
                        .header("X-User-Id", teacher)
                        .header("X-Organization-Id", organization))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$[0].user_id").value(student.toString()))
                .andExpect(jsonPath("$[0].course_id").value(course.toString()))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].full_name").value("Ada Lovelace"))
                .andExpect(jsonPath("$[0].first_names").value("Ada"))
                .andExpect(jsonPath("$[0].last_names").value("Lovelace"))
                .andExpect(jsonPath("$[0].parent_course_id").value(parentCourse.toString()))
                .andExpect(jsonPath("$[0].cohort_name").value("Grupo 1"))
                .andExpect(jsonPath("$[0].course_display_name").value("Programacion"));
    }

    @Test
    @DisplayName("Normalizes negative page, non-positive size and caps size at MAX_PAGE_SIZE")
    void normalizesAndCapsPaginationParameters() throws Exception {
        final UUID teacher = UUID.randomUUID();
        final UUID organization = UUID.randomUUID();
        when(relationship.studentsOf(eq(teacher), isNull(), isNull(), isNull(), eq(organization), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, TeacherController.MAX_PAGE_SIZE), 350));

        mockMvc.perform(get("/api/notifications/chat/teacher/students")
                        .param("page", "-5")
                        .param("size", "500")
                        .header("X-User-Id", teacher)
                        .header("X-Organization-Id", organization))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "350"));

        verify(relationship).studentsOf(eq(teacher), isNull(), isNull(), isNull(), eq(organization),
                argThat(p -> p.getPageNumber() == 0 && p.getPageSize() == TeacherController.MAX_PAGE_SIZE));
    }

    @Test
    @DisplayName("Lists the courses and cohorts taught by the teacher")
    void listsTeacherCourses() throws Exception {
        final UUID teacher = UUID.randomUUID();
        final UUID course = UUID.randomUUID();
        final UUID parentCourse = UUID.randomUUID();

        when(relationship.coursesOf(teacher)).thenReturn(List.of(
                new TeacherCourseView(course, "Programacion", parentCourse, "Grupo 1", CourseStatus.ACTIVE)));

        mockMvc.perform(get("/api/notifications/chat/teacher/courses")
                        .header("X-User-Id", teacher))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].course_id").value(course.toString()))
                .andExpect(jsonPath("$[0].display_name").value("Programacion"))
                .andExpect(jsonPath("$[0].parent_course_id").value(parentCourse.toString()))
                .andExpect(jsonPath("$[0].cohort_name").value("Grupo 1"))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"));
    }
}
