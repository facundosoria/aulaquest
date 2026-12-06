package com.utn.tpi.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.ParticipantsUnavailableException;
import com.utn.tpi.roadmap.clients.users.UserProfile;
import com.utn.tpi.roadmap.clients.users.UserProfilesClient;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ProfessorCharacterDtos.ProfessorCharacterRequest;
import com.utn.tpi.roadmap.dtos.ProfessorCharacterDtos.ProfessorCharacterView;
import com.utn.tpi.roadmap.entities.ProfessorCharacterEntity;
import com.utn.tpi.roadmap.repositories.ProfessorCharacterRepository;
import com.utn.tpi.roadmap.services.ProfessorCharacterService;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProfessorCharacterServiceTest {

    @Mock
    private ProfessorCharacterRepository repository;

    @Mock
    private CourseParticipantsClient participantsClient;

    @Mock
    private UserProfilesClient userProfilesClient;

    private ProfessorCharacterService service;
    private OrganizationContext.Scope scope;

    private final UUID professorId = UUID.randomUUID();
    private final UUID courseCohortId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        scope = OrganizationContext.open(TestOrganization.ID);
        service = new ProfessorCharacterService(repository, participantsClient, userProfilesClient, new ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        if (scope != null) {
            scope.close();
        }
    }

    @Test
    void characterWithoutSavedConfigReturnsDefaultViewWithEmptyDialogues() {
        when(repository.findByProfessorId(professorId)).thenReturn(Optional.empty());
        when(userProfilesClient.profileOf(professorId)).thenReturn(Optional.of(new UserProfile(professorId, "Juan", "Pérez", "12345", null)));

        ProfessorCharacterView view = service.characterOf(professorId);

        assertThat(view.professorId()).isEqualTo(professorId);
        assertThat(view.professorName()).isEqualTo("Juan Pérez");
        assertThat(view.avatar()).isNull();
        assertThat(view.dialogues()).isEmpty();
    }

    @Test
    void saveCreatesNewCharacterAndPersists() {
        when(userProfilesClient.profileOf(professorId)).thenReturn(Optional.of(new UserProfile(professorId, "Juan", "Pérez", "12345", null)));

        Map<String, Object> avatar = Map.of("characterClass", "Knight", "headStyle", "Knight");
        List<String> dialogues = List.of("Hola, soy Juan Pérez", "¡Éxitos en el desafío!");
        ProfessorCharacterRequest request = new ProfessorCharacterRequest(avatar, dialogues);

        ProfessorCharacterView view = service.save(professorId, request);

        assertThat(view.professorId()).isEqualTo(professorId);
        assertThat(view.professorName()).isEqualTo("Juan Pérez");
        assertThat(view.avatar()).isEqualTo(avatar);
        assertThat(view.dialogues()).isEqualTo(dialogues);
        verify(repository).upsert(any(UUID.class), any(String.class), any(String.class));
    }

    @Test
    void saveReplacesExistingCharacter() {
        when(userProfilesClient.profileOf(professorId)).thenReturn(Optional.of(new UserProfile(professorId, "Juan", "Pérez", "12345", null)));

        Map<String, Object> avatar = Map.of("characterClass", "Knight");
        List<String> dialogues = List.of("Nuevo diálogo");
        ProfessorCharacterRequest request = new ProfessorCharacterRequest(avatar, dialogues);

        ProfessorCharacterView view = service.save(professorId, request);

        assertThat(view.avatar()).isEqualTo(avatar);
        assertThat(view.dialogues()).isEqualTo(dialogues);
        verify(repository).upsert(any(UUID.class), any(String.class), any(String.class));
    }

    @Test
    void saveRejectsAvatarExceedingMaxLength() {
        String longText = String.join("", Collections.nCopies(2100, "a"));
        Map<String, Object> hugeAvatar = Map.of("key", longText);
        ProfessorCharacterRequest request = new ProfessorCharacterRequest(hugeAvatar, List.of("Hola"));

        assertThatThrownBy(() -> service.save(professorId, request))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getMessageKey())
                .isEqualTo("avatar.too-large");
    }

    @Test
    void saveRejectsDialoguesExceedingMaxLength() {
        String longText = String.join("", Collections.nCopies(700, "b"));
        List<String> hugeDialogues = List.of(longText, longText, longText);
        ProfessorCharacterRequest request = new ProfessorCharacterRequest(Map.of("class", "Knight"), hugeDialogues);

        assertThatThrownBy(() -> service.save(professorId, request))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getMessageKey())
                .isEqualTo("dialogues.too-large");
    }

    @Test
    void charactersOfCourseReturnsAssignedProfessorsWithProfiles() {
        when(participantsClient.assignedProfessorIds(courseCohortId)).thenReturn(Set.of(professorId));
        when(repository.findByProfessorIdIn(Set.of(professorId))).thenReturn(List.of(
                ProfessorCharacterEntity.builder()
                        .organizationId(TestOrganization.ID)
                        .professorId(professorId)
                        .avatar("{\"characterClass\":\"Knight\"}")
                        .dialogues("[\"Frase 1\",\"Frase 2\"]")
                        .updatedAt(Instant.now())
                        .build()
        ));
        when(userProfilesClient.profilesOf(List.of(professorId))).thenReturn(Map.of(
                professorId, new UserProfile(professorId, "Juan", "Pérez", "12345", null)
        ));

        List<ProfessorCharacterView> views = service.charactersOfCohort(courseCohortId);

        assertThat(views).hasSize(1);
        ProfessorCharacterView profView = views.get(0);
        assertThat(profView.professorId()).isEqualTo(professorId);
        assertThat(profView.professorName()).isEqualTo("Juan Pérez");
        assertThat(profView.dialogues()).containsExactly("Frase 1", "Frase 2");
    }

    @Test
    void charactersOfCourseReturnsEmptyDialoguesIfProfessorHasNoSavedCharacter() {
        when(participantsClient.assignedProfessorIds(courseCohortId)).thenReturn(Set.of(professorId));
        when(repository.findByProfessorIdIn(Set.of(professorId))).thenReturn(List.of());
        when(userProfilesClient.profilesOf(List.of(professorId))).thenReturn(Map.of(
                professorId, new UserProfile(professorId, "Ana", "Gómez", "54321", null)
        ));

        List<ProfessorCharacterView> views = service.charactersOfCohort(courseCohortId);

        assertThat(views).hasSize(1);
        ProfessorCharacterView profView = views.get(0);
        assertThat(profView.professorId()).isEqualTo(professorId);
        assertThat(profView.professorName()).isEqualTo("Ana Gómez");
        assertThat(profView.avatar()).isNull();
        assertThat(profView.dialogues()).isEmpty();
    }

    @Test
    void charactersOfCoursePropagatesClientException() {
        when(participantsClient.assignedProfessorIds(courseCohortId))
                .thenThrow(new ParticipantsUnavailableException(new RuntimeException("Courses unavailable")));

        assertThatThrownBy(() -> service.charactersOfCohort(courseCohortId))
                .isInstanceOf(ParticipantsUnavailableException.class);
    }

    @Test
    void charactersOfCourseReturnsEmptyListWhenCohortHasNoAssignedProfessors() {
        when(participantsClient.assignedProfessorIds(courseCohortId)).thenReturn(Set.of());

        List<ProfessorCharacterView> views = service.charactersOfCohort(courseCohortId);

        assertThat(views).isEmpty();
    }

    @Test
    void characterOfHandlesExceptionFromUserProfilesClient() {
        when(repository.findByProfessorId(professorId)).thenReturn(Optional.empty());
        when(userProfilesClient.profileOf(professorId)).thenThrow(new RuntimeException("Timeout"));

        ProfessorCharacterView view = service.characterOf(professorId);

        assertThat(view.professorId()).isEqualTo(professorId);
        assertThat(view.professorName()).isEmpty();
        assertThat(view.dialogues()).isEmpty();
    }
}
