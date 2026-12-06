package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink.BadgesChanged;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink.RoadmapsChanged;
import com.utn.tpi.roadmap.services.recovery.RecoveryStreamService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #508: cada cambio de los roadmaps o del catálogo de insignias de un curso avisa por el SSE del curso, para que
 * las pantallas del staff se actualicen sin recargar. Base real (Flyway en H2): cada caso usa su curso.
 */
@SpringBootTest
class CourseEventsPushTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    /** Dueño de la cohorte: solo {@link #owner} en {@link #course}. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Comisiones de Courses del curso. */
    @MockitoBean
    private CourseGroupsClient courseGroups;

    /** El stream real, espiado: nadie está suscripto, solo se mira qué se le publica. */
    @MockitoSpyBean
    private RecoveryStreamService stream;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID owner = UUID.randomUUID();

    private final UUID group = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(owner, course)).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
        when(courseGroups.groupsOf(course)).thenReturn(List.of(new CourseGroup(group, "2W1")));
    }

    /** Ajustes, alta, edición, visibilidad y archivo de roadmaps avisan cada uno con su cambio. */
    @Test
    void everyRoadmapChangeNotifiesTheCourse() throws Exception {
        json(put(API + "/courses/" + course + "/settings"), "{\"multiple_roadmaps_allowed\":true}")
                .andExpect(status().isOk());
        verify(stream).publish(course, CourseEventSink.ROADMAPS_CHANGED, new RoadmapsChanged("settings", null));

        UUID primary = createRoadmap("Principal");
        UUID extra = createRoadmap("Extra");
        verify(stream).publish(course, CourseEventSink.ROADMAPS_CHANGED, new RoadmapsChanged("created", primary));
        verify(stream).publish(course, CourseEventSink.ROADMAPS_CHANGED, new RoadmapsChanged("created", extra));

        json(patch(API + "/roadmaps/" + extra), "{\"name\":\"Extra renombrado\"}").andExpect(status().isOk());
        verify(stream).publish(course, CourseEventSink.ROADMAPS_CHANGED, new RoadmapsChanged("updated", extra));

        json(put(API + "/roadmaps/" + extra + "/groups"), "{\"all\":false,\"group_ids\":[\"" + group + "\"]}")
                .andExpect(status().isOk());
        verify(stream).publish(course, CourseEventSink.ROADMAPS_CHANGED, new RoadmapsChanged("visibility", extra));

        mvc.perform(post(API + "/roadmaps/" + extra + "/archive").with(asOwner())).andExpect(status().isNoContent());
        verify(stream).publish(course, CourseEventSink.ROADMAPS_CHANGED, new RoadmapsChanged("archived", extra));
        verify(stream).publish(course, CourseEventSink.BADGES_CHANGED, new BadgesChanged("catalog", null, null));
    }

    /** Un roadmap rechazado (nombre repetido) no avisa nada. */
    @Test
    void aRejectedChangeDoesNotNotify() throws Exception {
        json(put(API + "/courses/" + course + "/settings"), "{\"multiple_roadmaps_allowed\":true}")
                .andExpect(status().isOk());
        createRoadmap("Repetido");
        clearInvocations(stream);

        json(post(API + "/courses/" + course + "/roadmaps"), "{\"name\":\"repetido\"}")
                .andExpect(status().isConflict());

        verify(stream, never()).publish(eq(course), any(), any());
    }

    /** Crear y borrar una insignia del profesor avisa que cambió el catálogo. */
    @Test
    void creatingAndDeletingABadgeNotifiesTheCatalogChange() throws Exception {
        String body = json(post(API + "/courses/" + course + "/badges"),
                "{\"name\":\"Constante\",\"type\":\"CROSS_CUTTING\",\"criterion\":\"MIN_XP\","
                        + "\"criterion_value\":500,\"icon_code\":\"GENERIC_STAR\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID badge = UUID.fromString(JsonPath.read(body, "$.data.id"));
        verify(stream).publish(course, CourseEventSink.BADGES_CHANGED, new BadgesChanged("catalog", badge, null));

        mvc.perform(delete(API + "/courses/" + course + "/badges/" + badge).with(asOwner()))
                .andExpect(status().isNoContent());

        verify(stream, times(2)).publish(course, CourseEventSink.BADGES_CHANGED,
                new BadgesChanged("catalog", badge, null));
    }

    private UUID createRoadmap(String name) throws Exception {
        String body = json(post(API + "/courses/" + course + "/roadmaps"), "{\"name\":\"" + name + "\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.roadmap_id"));
    }

    private ResultActions json(MockHttpServletRequestBuilder request, String content) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(content).with(asOwner()));
    }

    private RequestPostProcessor asOwner() {
        return RoadmapTestSupport.actingAs(Roles.COURSE_PROFESSOR, owner);
    }
}
