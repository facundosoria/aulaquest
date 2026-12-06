package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.jayway.jsonpath.JsonPath;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Content format of posts, answers and comments end to end on PostgreSQL: the format is stored,
 * returned next to the body, kept in the revisions, and read by the feed excerpt and the agent mention.
 */
class ContentFormatEndpointIT extends AbstractIntegrationTest {

    private final UUID author = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID teacher = UUID.randomUUID();
    private UUID cohortId;
    private UUID forumId;

    @BeforeEach
    void seedForum() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id)"
                + " VALUES (?, ?, ?, ?)", cohortId, UUID.randomUUID(), "Format community",
                TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", teacher);
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, teacher)).thenReturn(Optional.of("PROFESSOR"));
    }

    @Test
    @DisplayName("Un post sin content_format es MARKDOWN: respuesta, base y detalle")
    void postWithoutFormatIsMarkdown() throws Exception {
        final String body = publish("{\"title\":\"Como funciona el outbox\",\"content_markdown\":\"Un **post**\","
                + "\"post_type\":\"QUESTION\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.content_format").value("MARKDOWN"))
                .andReturn().getResponse().getContentAsString();
        final String postId = JsonPath.read(body, "$.id");

        assertThat(jdbc.queryForObject("SELECT content_format FROM posts WHERE id = ?::uuid", String.class, postId))
                .isEqualTo("MARKDOWN");
        mvc.perform(get("/api/community/posts/{id}", postId).with(asUser(author)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_markdown").value("Un **post**"))
                .andExpect(jsonPath("$.content_format").value("MARKDOWN"));
    }

    @Test
    @DisplayName("Un post HTML se guarda como HTML, el detalle lo devuelve y el extracto del feed no tiene etiquetas")
    void htmlPostIsStoredReturnedAndExcerptedWithoutTags() throws Exception {
        final String html = "<h2>Titulo</h2><p>Hola <b>mundo</b> &amp; todos</p>"
                + "<script>alert(1)</script><table><tr><td>celda</td></tr></table>";
        final String body = publish("{\"title\":\"Pregunta en formato HTML\",\"content_markdown\":"
                + jsonString(html) + ",\"post_type\":\"QUESTION\",\"content_format\":\"HTML\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content_format").value("HTML"))
                .andReturn().getResponse().getContentAsString();
        final String postId = JsonPath.read(body, "$.id");

        assertThat(jdbc.queryForObject("SELECT content_format FROM posts WHERE id = ?::uuid", String.class, postId))
                .isEqualTo("HTML");
        mvc.perform(get("/api/community/posts/{id}", postId).with(asUser(author)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_markdown").value(html))
                .andExpect(jsonPath("$.content_format").value("HTML"));
        final String feed = mvc.perform(get("/api/community/cohorts/{id}/posts", cohortId).with(asUser(author)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        final String excerpt = JsonPath.read(feed, "$.items[0].excerpt");
        assertThat(excerpt).isEqualTo("Titulo Hola mundo & todos celda");
    }

    @Test
    @DisplayName("Un content_format fuera de MARKDOWN|HTML responde 422 y no guarda nada")
    void unknownFormatIsRejected() throws Exception {
        publish("{\"title\":\"Pregunta con formato raro\",\"content_markdown\":\"x\",\"post_type\":\"QUESTION\","
                + "\"content_format\":\"RTF\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'content_format')]").exists());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM posts", Integer.class)).isZero();
    }

    @Test
    @DisplayName("Editar un post puede cambiar el formato y la revision guarda el formato anterior")
    void editingAPostChangesTheFormatAndKeepsTheOldOneInTheRevision() throws Exception {
        final String postId = createPost("Pregunta que cambia de formato", "Cuerpo **markdown**", null);

        edit(postId, "{\"content_markdown\":\"<p>Cuerpo html</p>\",\"content_format\":\"HTML\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_format").value("HTML"))
                .andExpect(jsonPath("$.content_markdown").value("<p>Cuerpo html</p>"));
        // Without content_format the stored one is kept.
        edit(postId, "{\"content_markdown\":\"<p>Otro cuerpo</p>\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_format").value("HTML"));
        // A format alone would reinterpret the stored text: it is refused.
        edit(postId, "{\"title\":\"Pregunta que cambia de titulo\",\"content_format\":\"MARKDOWN\"}")
                .andExpect(status().isUnprocessableContent());
        edit(postId, "{\"content_markdown\":\"x\",\"content_format\":\"TEXT\"}")
                .andExpect(status().isUnprocessableContent());

        mvc.perform(get("/api/community/cohorts/{id}/content-revisions", cohortId)
                        .param("target_type", "POST").param("target_id", postId).with(asUser(teacher, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].previous_content").value("<p>Cuerpo html</p>"))
                .andExpect(jsonPath("$.items[0].previous_content_format").value("HTML"))
                .andExpect(jsonPath("$.items[1].previous_content").value("Cuerpo **markdown**"))
                .andExpect(jsonPath("$.items[1].previous_content_format").value("MARKDOWN"));
    }

    @Test
    @DisplayName("Las respuestas guardan y devuelven el formato, y editar lo puede cambiar")
    void answersCarryTheirFormat() throws Exception {
        final String postId = createPost("Pregunta para responder", "Cuerpo", null);

        final String htmlAnswer = answer(postId, "{\"content_markdown\":\"<p>Con <b>html</b></p>\","
                + "\"content_format\":\"HTML\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.content_format").value("HTML")).andReturn().getResponse().getContentAsString();
        final String plainAnswer = answer(postId, "{\"content_markdown\":\"Con **markdown**\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content_format").value("MARKDOWN")).andReturn().getResponse()
                .getContentAsString();
        answer(postId, "{\"content_markdown\":\"x\",\"content_format\":\"TEXT\"}")
                .andExpect(status().isUnprocessableContent());

        final String thread = mvc.perform(get("/api/community/posts/{id}", postId).with(asUser(author)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<java.util.List<String>>read(thread, "$.answers[*].content_format"))
                .containsExactlyInAnyOrder("HTML", "MARKDOWN");

        final String plainId = JsonPath.read(plainAnswer, "$.id");
        mvc.perform(patch("/api/community/answers/{id}", plainId).with(asUser(student))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"<p>Ahora html</p>\",\"content_format\":\"HTML\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_format").value("HTML"));
        assertThat(jdbc.queryForList("SELECT previous_content_format FROM content_revisions WHERE target_id = ?::uuid",
                String.class, plainId)).containsExactly("MARKDOWN");
        assertThat(JsonPath.<String>read(htmlAnswer, "$.content_format")).isEqualTo("HTML");
    }

    @Test
    @DisplayName("Los comentarios nuevos son MARKDOWN, los viejos siguen TEXT y editar uno viejo lo pasa a MARKDOWN")
    void commentsAreMarkdownAndLegacyOnesStayText() throws Exception {
        final String postId = createPost("Pregunta para comentar", "Cuerpo", null);
        final UUID legacyId = UUID.randomUUID();
        // The shape every comment had before formats: no content_format column in the insert.
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text)"
                + " VALUES (?, ?, ?::uuid, ?, ?)", legacyId, cohortId, postId, student, "un * y un # sueltos");

        mvc.perform(post("/api/community/posts/{id}/comments", postId).with(asUser(student))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Un **comentario** nuevo\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content_format").value("MARKDOWN"));
        mvc.perform(post("/api/community/posts/{id}/comments", postId).with(asUser(student))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"x\",\"content_format\":\"HTML\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[?(@.field == 'content_format')]").exists());
        mvc.perform(post("/api/community/posts/{id}/comments", postId).with(asUser(student))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"x\",\"content_format\":\"TEXT\"}"))
                .andExpect(status().isUnprocessableContent());

        final String thread = mvc.perform(get("/api/community/posts/{id}", postId).with(asUser(author)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<java.util.List<String>>read(thread, "$.comments[*].content_format"))
                .containsExactlyInAnyOrder("TEXT", "MARKDOWN");

        mvc.perform(patch("/api/community/comments/{id}", legacyId).with(asUser(student))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"ahora **con formato**\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_format").value("MARKDOWN"));
        assertThat(jdbc.queryForObject("SELECT content_format FROM post_comments WHERE id = ?", String.class, legacyId))
                .isEqualTo("MARKDOWN");
        assertThat(jdbc.queryForList("SELECT previous_content_format FROM content_revisions WHERE target_id = ?",
                String.class, legacyId)).containsExactly("TEXT");
    }

    @Test
    @DisplayName("Una mencion a @agente dentro de pre o code de un HTML no pide nota; fuera de ellos si")
    void mentionInsideHtmlCodeDoesNotCallTheAgent() throws Exception {
        final String postId = createPost("Pregunta para el agente", "Cuerpo", null);

        answer(postId, "{\"content_markdown\":\"<pre><code>@agente</code></pre><p>sin mencion</p>\","
                + "\"content_format\":\"HTML\"}").andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_agent_notes", Integer.class)).isZero();

        answer(postId, "{\"content_markdown\":\"<p>Hola @agente, ayuda</p><pre>@agente</pre>\","
                + "\"content_format\":\"HTML\"}").andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_agent_notes", Integer.class)).isEqualTo(1);

        // In Markdown the same tags are plain text, so the mention counts.
        answer(postId, "{\"content_markdown\":\"<pre>@agente</pre>\"}").andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_agent_notes", Integer.class)).isEqualTo(2);
    }

    private String createPost(final String title, final String content, final String format) throws Exception {
        final String formatField = format == null ? "" : ",\"content_format\":\"" + format + "\"";
        final String body = publish("{\"title\":" + jsonString(title) + ",\"content_markdown\":" + jsonString(content)
                + ",\"post_type\":\"QUESTION\"" + formatField + "}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private ResultActions publish(final String json) throws Exception {
        return mvc.perform(post("/api/community/forums/{forumId}/posts", forumId).with(asUser(author))
                .contentType(MediaType.APPLICATION_JSON).content(json).accept(MediaType.APPLICATION_JSON));
    }

    private ResultActions edit(final String postId, final String json) throws Exception {
        return mvc.perform(patch("/api/community/posts/{postId}", postId).with(asUser(author))
                .contentType(MediaType.APPLICATION_JSON).content(json).accept(MediaType.APPLICATION_JSON));
    }

    private ResultActions answer(final String postId, final String json) throws Exception {
        return mvc.perform(post("/api/community/posts/{postId}/answers", postId).with(asUser(student))
                .contentType(MediaType.APPLICATION_JSON).content(json).accept(MediaType.APPLICATION_JSON));
    }

    private static RequestPostProcessor asUser(final UUID userId) {
        return IdentityRequests.asUser(userId, "STUDENT");
    }

    private static RequestPostProcessor asUser(final UUID userId, final String role) {
        return IdentityRequests.asUser(userId, role);
    }

    private static String jsonString(final String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
