package ar.edu.utn.frc.tup.p4.community.agentnotes.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteStatus;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentResolution;
import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AgentNoteResolutionServiceTest {

    private static final String TOPIC = "llm.events";
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID NOTE_ID = UUID.randomUUID();
    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final String CITATIONS = "[{\"document_name\":\"Apunte\"}]";

    private PostAgentNoteJpaRepository notes;
    private ProcessedEventRepository processedEvents;
    private CohortCommunityJpaRepository communities;
    private AgentNoteResolutionService service;

    @BeforeEach
    void setUp() {
        notes = mock(PostAgentNoteJpaRepository.class);
        processedEvents = mock(ProcessedEventRepository.class);
        communities = mock(CohortCommunityJpaRepository.class);
        service = new AgentNoteResolutionService(notes, processedEvents, communities,
                mock(PostJpaRepository.class),
                mock(CommunityEventPublisher.class));
        when(processedEvents.markProcessed(EVENT_ID, TOPIC, TestOrganizations.ORGANIZATION_ID)).thenReturn(true);
    }

    private PostAgentNoteEntity pendingNote() {
        PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(NOTE_ID);
        note.setCohortId(COHORT_ID);
        note.setStatus("PENDING");
        final CohortCommunityEntity community = new CohortCommunityEntity();
        community.setCohortId(COHORT_ID);
        community.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));
        when(notes.findByIdForUpdate(NOTE_ID)).thenReturn(Optional.of(note));
        return note;
    }

    private static AgentResolution resolution(final AgentNoteStatus status) {
        return new AgentResolution(NOTE_ID, COHORT_ID, status, "Segun el apunte...", CITATIONS);
    }

    @Test
    @DisplayName("Una respuesta READY guarda el texto y las fuentes")
    void readyKeepsReplyAndCitations() {
        PostAgentNoteEntity note = pendingNote();

        assertThat(service.resolve(EVENT_ID, TOPIC, TestOrganizations.ORGANIZATION_ID, resolution(AgentNoteStatus.READY))).isTrue();

        assertThat(note.getStatus()).isEqualTo("READY");
        assertThat(note.getReplyMarkdown()).isEqualTo("Segun el apunte...");
        assertThat(note.getCitations()).isEqualTo(CITATIONS);
        assertThat(note.getUpdatedAt()).isNotNull();
        verify(notes).save(note);
    }

    @Test
    @DisplayName("Una respuesta que no es READY cierra la nota sin texto")
    void otherStatusesDropTheReply() {
        PostAgentNoteEntity note = pendingNote();

        service.resolve(EVENT_ID, TOPIC, TestOrganizations.ORGANIZATION_ID, resolution(AgentNoteStatus.LIMITED));

        assertThat(note.getStatus()).isEqualTo("LIMITED");
        assertThat(note.getReplyMarkdown()).isNull();
        assertThat(note.getCitations()).isNull();
    }

    @Test
    @DisplayName("Un evento repetido no toca la nota")
    void duplicateEventIsIgnored() {
        when(processedEvents.markProcessed(EVENT_ID, TOPIC, TestOrganizations.ORGANIZATION_ID)).thenReturn(false);

        assertThat(service.resolve(EVENT_ID, TOPIC, TestOrganizations.ORGANIZATION_ID, resolution(AgentNoteStatus.READY))).isFalse();

        verify(notes, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("Un request_id que no es una nota propia se ignora (lo usa el chat)")
    void unknownNoteIsIgnored() {
        when(notes.findByIdForUpdate(NOTE_ID)).thenReturn(Optional.empty());

        assertThat(service.resolve(EVENT_ID, TOPIC, TestOrganizations.ORGANIZATION_ID, resolution(AgentNoteStatus.READY))).isFalse();

        verify(notes, never()).save(any());
    }

    @Test
    @DisplayName("Una respuesta para otra cohorte se ignora")
    void otherCohortIsIgnored() {
        PostAgentNoteEntity note = pendingNote();
        AgentResolution foreign = new AgentResolution(NOTE_ID, UUID.randomUUID(), AgentNoteStatus.READY, "x", null);

        assertThat(service.resolve(EVENT_ID, TOPIC, TestOrganizations.ORGANIZATION_ID, foreign)).isFalse();

        assertThat(note.getStatus()).isEqualTo("PENDING");
        verify(notes, never()).save(any());
    }

    @Test
    @DisplayName("Una nota ya resuelta no cambia con una segunda respuesta")
    void resolvedNoteDoesNotChange() {
        PostAgentNoteEntity note = pendingNote();
        note.setStatus("FAILED");

        assertThat(service.resolve(EVENT_ID, TOPIC, TestOrganizations.ORGANIZATION_ID, resolution(AgentNoteStatus.READY))).isFalse();

        assertThat(note.getStatus()).isEqualTo("FAILED");
        verify(notes, never()).save(any());
    }
}
