package com.utn.tpi.roadmap.clients.courses;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/** Doble en memoria de las comisiones de Courses (HT-10, T-10.2). */
class InMemoryCourseGroupsClientTest {

    private static final UUID COHORT = UUID.randomUUID();

    private static final CourseGroup GROUP_2W1 = new CourseGroup(UUID.randomUUID(), "2W1");

    private static final CourseGroup GROUP_2W2 = new CourseGroup(UUID.randomUUID(), "2W2");

    private final InMemoryCourseGroupsClient client = new InMemoryCourseGroupsClient();

    @Test
    @DisplayName("arranca sin comisiones ni membresías")
    void startsEmpty() {
        assertThat(client.groupsOf(COHORT)).isEmpty();
        assertThat(client.groupsByStudent(COHORT)).isEmpty();
    }

    @Test
    @DisplayName("un alumno puede estar en varias comisiones o en ninguna, como en Courses")
    void assignsSeveralGroupsOrNone() {
        UUID inBoth = UUID.randomUUID();
        UUID inNone = UUID.randomUUID();
        client.assign(COHORT, inBoth, GROUP_2W2, GROUP_2W1);
        client.assign(COHORT, inNone);

        assertThat(client.groupsOf(COHORT)).containsExactly(GROUP_2W1, GROUP_2W2);
        assertThat(client.groupsByStudent(COHORT).get(inBoth)).containsExactly(GROUP_2W1, GROUP_2W2);
        assertThat(client.groupsByStudent(COHORT).get(inNone)).isEmpty();
        assertThat(client.groupsByStudent(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("simula la caída de Courses y se limpia entre escenarios")
    void simulatesTheOutageAndResets() {
        client.addGroup(COHORT, GROUP_2W1);
        client.setUnavailable(true);

        assertThatExceptionOfType(GroupsUnavailableException.class).isThrownBy(() -> client.groupsOf(COHORT));
        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> client.groupsByStudent(COHORT));

        client.reset();

        assertThat(client.groupsOf(COHORT)).isEmpty();
    }
}
