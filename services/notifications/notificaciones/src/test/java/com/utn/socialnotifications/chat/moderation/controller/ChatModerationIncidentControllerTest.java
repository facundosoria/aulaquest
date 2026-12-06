package com.utn.socialnotifications.chat.moderation.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.moderation.dto.ChatModerationIncidentResponse;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.IncidentStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationIncidentRepository;
import com.utn.socialnotifications.chat.moderation.service.ChatModerationIncidentService;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * Unit test suite for {@link ChatModerationIncidentController} (HU 4/3 / T06 & T07): who may read
 * incidents and under which organization. The query itself is proven against PostgreSQL in
 * {@code ChatModerationIncidentIsolationIntegrationTest}.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU 4/3 - Chat Moderation Incident Controller Tests")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class ChatModerationIncidentControllerTest {

    private static final UUID CALLER = UUID.fromString("8f9c2a1e-0000-4000-8000-000000000001");

    private static final UUID COURSE = UUID.fromString("8f9c2a1e-0000-4000-8000-0000000000c1");

    private static final Pageable PAGE = PageRequest.of(0, 20);

    @Mock
    private ChatModerationIncidentRepository incidentRepository;

    @Mock
    private ChatChannelMemberRepository memberRepository;

    private ChatModerationIncidentController controller;

    @BeforeEach
    void setUp() {
        // The controller reads through the service, which is what keeps the transport layer out of
        // the repositories. Wrapping the real service around the mocks keeps these tests asserting the
        // access rules the service actually applies.
        controller = new ChatModerationIncidentController(
                new ChatModerationIncidentService(incidentRepository, memberRepository));
    }

    @Test
    @DisplayName("An admin lists the incidents of their organization")
    @SuppressWarnings("unchecked")
    void anAdminListsTheIncidentsOfTheirOrganization() {
        final UUID incidentId = UUID.randomUUID();
        when(incidentRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(incident(incidentId))));

        final Page<ChatModerationIncidentResponse> result = controller.getModerationIncidents(
                COURSE, IncidentStatus.PENDING, ModerationSeverity.HIGH, PAGE, Organizations.ORG_B,
                principal(), admin());

        assertEquals(1, result.getTotalElements());
        assertEquals(incidentId, result.getContent().get(0).incidentId());
        assertEquals(ModerationSeverity.HIGH, result.getContent().get(0).severity());
        assertEquals("THREAT", result.getContent().get(0).category());
        verifyNoInteractions(memberRepository);
    }

    @Test
    @DisplayName("A docente reads the incidents of a course they teach")
    @SuppressWarnings("unchecked")
    void aDocenteReadsTheIncidentsOfTheirCourse() {
        when(memberRepository.isTeacherOfCourse(CALLER, COURSE)).thenReturn(true);
        when(incidentRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(incident(UUID.randomUUID()))));

        final Page<ChatModerationIncidentResponse> result = controller.getModerationIncidents(
                COURSE, null, null, PAGE, Organizations.ORG_A, principal(), docente());

        assertEquals(1, result.getTotalElements());
    }

    @Test
    @DisplayName("A docente cannot read the incidents of a course they do not teach")
    @SuppressWarnings("unchecked")
    void aDocenteCannotReadAnotherCourse() {
        when(memberRepository.isTeacherOfCourse(CALLER, COURSE)).thenReturn(false);

        assertThrows(ChannelAccessDeniedException.class, () -> controller.getModerationIncidents(
                COURSE, null, null, PAGE, Organizations.ORG_A, principal(), docente()));

        verify(incidentRepository, never()).findAll(any(Specification.class), any(Pageable.class));
    }

    @Test
    @DisplayName("A docente cannot list the incidents of the whole organization")
    @SuppressWarnings("unchecked")
    void aDocenteCannotListTheWholeOrganization() {
        assertThrows(ChannelAccessDeniedException.class, () -> controller.getModerationIncidents(
                null, null, null, PAGE, Organizations.ORG_A, principal(), docente()));

        verify(incidentRepository, never()).findAll(any(Specification.class), any(Pageable.class));
    }

    @Test
    @DisplayName("A caller without organization context gets 404, never the incidents of TUP")
    void aCallerWithoutOrganizationContextGetsNotFound() {
        final ApiException failure = assertThrows(ApiException.class, () -> controller.getModerationIncidents(
                COURSE, null, null, PAGE, null, principal(), admin()));

        assertEquals(HttpStatus.NOT_FOUND, failure.getStatus());
        verifyNoInteractions(incidentRepository, memberRepository);
    }

    private static ChatModerationIncident incident(final UUID incidentId) {
        return ChatModerationIncident.builder()
                .withIncidentId(incidentId)
                .withMessageId(UUID.randomUUID())
                .withStatus(IncidentStatus.PENDING)
                .withSeverity(ModerationSeverity.HIGH)
                .withCategory("THREAT")
                .withRetentionHold(true)
                .withCreatedAt(Instant.now())
                .build();
    }

    private static GatewayPrincipal principal() {
        return new GatewayPrincipal("user", CALLER.toString());
    }

    private static Authentication admin() {
        return new UsernamePasswordAuthenticationToken("admin", "n/a", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    }

    private static Authentication docente() {
        return new UsernamePasswordAuthenticationToken("docente", "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR")));
    }
}
