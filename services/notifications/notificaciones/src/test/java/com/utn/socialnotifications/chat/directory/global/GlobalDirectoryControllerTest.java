package com.utn.socialnotifications.chat.directory.global;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.live.UserPresenceStatus;
import com.utn.socialnotifications.chat.request.MessageRequestFolder;
import com.utn.socialnotifications.chat.request.MessageRequestStatus;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * The global directory over HTTP: who may call it, how its filters are validated and the shape of
 * its answer.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GlobalDirectoryControllerTest {

    private static final String PATH = "/api/notifications/chat/directory";
    private static final UUID ME = UUID.randomUUID();

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @MockitoBean
    private GlobalDirectoryService service;

    @Test
    void rejectsAnonymousCallers() throws Exception {
        assertEquals(401, get("", Map.of()).statusCode());
    }

    @Test
    void anAdminDoesNotUseTheChat() throws Exception {
        final HttpResponse<String> response = get("", user("ADMIN"));

        assertEquals(403, response.statusCode());
        assertTrue(response.body().contains("\"code\":\"NOTIFICATIONS_CHAT_DIRECTORY_PARTICIPANTS_ONLY\""),
                response.body());
        assertTrue(response.body().contains("\"allowedRoles\":[\"STUDENT\",\"PROFESSOR\"]"), response.body());
        assertTrue(response.body().contains("errors/access-denied"), response.body());
        verify(service, never()).list(any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void anAdminHasNoCourseChips() throws Exception {
        final HttpResponse<String> response = get("/courses", user("ADMIN"));

        assertEquals(403, response.statusCode());
        assertTrue(response.body().contains("NOTIFICATIONS_CHAT_DIRECTORY_PARTICIPANTS_ONLY"), response.body());
        verify(service, never()).courses(any());
    }

    @Test
    void anAdminNamesPeopleForTheSupportChatsAndTheBell() throws Exception {
        final UUID student = UUID.randomUUID();
        when(service.names(List.of(student))).thenReturn(List.of(
                new DirectoryNameResponse(student, "Ana", "Gómez", "Ana Gómez", "STUDENT")));

        final HttpResponse<String> response = get("/people?ids=" + student, user("ADMIN"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"full_name\":\"Ana Gómez\""), response.body());
    }

    @Test
    void aStudentGetsThePageInSnakeCase() throws Exception {
        final UUID ana = UUID.randomUUID();
        final UUID room = UUID.randomUUID();
        when(service.list(eq(ME), isNull(), eq("ana"), eq(0), eq(20))).thenReturn(new DirectoryPersonPage(
                List.of(new DirectoryPersonResponse(ana, "Ana", "Gómez", "Ana Gómez", "PROFESSOR", true,
                        UserPresenceStatus.ONLINE, room, MessageRequestStatus.PENDING, MessageRequestFolder.SPAM)),
                0, 20, 1, 1));

        final HttpResponse<String> response = get("?q=ana", user("STUDENT"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"user_id\":\"" + ana + "\""), response.body());
        assertTrue(response.body().contains("\"shares_course\":true"), response.body());
        assertTrue(response.body().contains("\"conversation_id\":\"" + room + "\""), response.body());
        assertTrue(response.body().contains("\"request_status\":\"PENDING\""), response.body());
        assertTrue(response.body().contains("\"incoming_request_folder\":\"SPAM\""), response.body());
        assertTrue(response.body().contains("\"presence\":\"ONLINE\""), response.body());
        assertTrue(response.body().contains("\"total_elements\":1"), response.body());
    }

    @Test
    void capsThePageSize() throws Exception {
        when(service.list(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new DirectoryPersonPage(List.of(), 0, 50, 0, 0));

        assertEquals(200, get("?size=500&page=-3", user("PROFESSOR")).statusCode());

        verify(service).list(ME, null, null, 0, 50);
    }

    @Test
    void theCourseScopeNeedsACourse() throws Exception {
        final HttpResponse<String> response = get("?scope=course", user("STUDENT"));

        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("course_id"), response.body());
    }

    @Test
    void anUnknownScopeIsRefused() throws Exception {
        assertEquals(400, get("?scope=mine", user("STUDENT")).statusCode());
    }

    @Test
    void aTooLongSearchIsRefused() throws Exception {
        assertEquals(400, get("?q=" + "a".repeat(101), user("STUDENT")).statusCode());
    }

    @Test
    void aCourseTheCallerIsNotInAnswers403() throws Exception {
        final UUID course = UUID.randomUUID();
        when(service.list(ME, course, null, 0, 20)).thenThrow(new NotCourseMemberException());

        final HttpResponse<String> response = get("?scope=course&course_id=" + course, user("STUDENT"));

        assertEquals(403, response.statusCode());
        assertTrue(response.body().contains("NOTIFICATIONS_CHAT_NOT_A_MEMBER"), response.body());
    }

    @Test
    void listsTheCallersCourses() throws Exception {
        final UUID course = UUID.randomUUID();
        when(service.courses(ME)).thenReturn(List.of(new DirectoryCourseResponse(course, "Álgebra", "STUDENT")));

        final HttpResponse<String> response = get("/courses", user("STUDENT"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"course_id\":\"" + course + "\""), response.body());
    }

    @Test
    void namesPeopleByIdForTheChatAndTheBell() throws Exception {
        final UUID professor = UUID.randomUUID();
        when(service.names(List.of(professor))).thenReturn(List.of(
                new DirectoryNameResponse(professor, "Profesor 1", "Demo", "Profesor 1 Demo", "PROFESSOR")));

        final HttpResponse<String> response = get("/people?ids=" + professor, user("STUDENT"));

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"full_name\":\"Profesor 1 Demo\""), response.body());
        assertTrue(response.body().contains("\"role\":\"PROFESSOR\""), response.body());
    }

    @Test
    void refusesToNameMoreThanAPageOfPeople() throws Exception {
        final String ids = java.util.stream.IntStream.range(0, 51).mapToObj(i -> UUID.randomUUID().toString())
                .collect(java.util.stream.Collectors.joining(","));

        assertEquals(400, get("/people?ids=" + ids, user("STUDENT")).statusCode());
        assertEquals(401, get("/people?ids=" + UUID.randomUUID(), Map.of()).statusCode());
    }

    private HttpResponse<String> get(final String suffix, final Map<String, String> headers)
            throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest
                .newBuilder(URI.create("http://localhost:" + port + PATH + suffix)).GET();
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, String> user(final String roles) {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, ME.toString(),
                IdentityHeaders.USER_ROLES, roles);
    }
}
