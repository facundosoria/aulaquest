package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ModerationAuditLogJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests for ModerationAuditService.
 */
@ExtendWith(MockitoExtension.class)
class ModerationAuditServiceTest {

    @Mock
    private ModerationAuditLogJpaRepository repository;

    private ObjectMapper objectMapper;
    private ModerationAuditService service;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        service = new ModerationAuditService(repository, objectMapper);
    }

    @Test
    void recordAudit_whenStudentModerator_savesAuditWithDelegationTrueAndStudentRole() {
        final UUID cohortId = UUID.randomUUID();
        final UUID moderatorId = UUID.randomUUID();
        final UUID postId = UUID.randomUUID();
        final UserIdentity user = new UserIdentity(moderatorId, Set.of("STUDENT"));

        final ModerationAuditEntry entry = new ModerationAuditEntry(
                cohortId,
                user,
                CommunityRole.STUDENT_MODERATOR,
                ModerationAuditLogEntity.ACTION_EDIT_TAGS,
                "POST",
                postId,
                "Tags desactualizados",
                List.of("java"),
                List.of("java", "spring")
        );

        when(repository.save(any(ModerationAuditLogEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        final ModerationAuditLogEntity result = service.recordAudit(entry);

        assertThat(result).isNotNull();
        assertThat(result.getCohortId()).isEqualTo(cohortId);
        assertThat(result.getModeratorUserId()).isEqualTo(moderatorId);
        assertThat(result.getModeratorSystemRole()).isEqualTo("STUDENT");
        assertThat(result.isCohortModeratorDelegation()).isTrue();
        assertThat(result.getAction()).isEqualTo(ModerationAuditLogEntity.ACTION_EDIT_TAGS);
        assertThat(result.getTargetType()).isEqualTo("POST");
        assertThat(result.getTargetId()).isEqualTo(postId);
        assertThat(result.getReason()).isEqualTo("Tags desactualizados");
        assertThat(result.getDetails()).contains("\"before\":[\"java\"]");
        assertThat(result.getDetails()).contains("\"after\":[\"java\",\"spring\"]");
        assertThat(result.getCreatedAt()).isNotNull();

        final ArgumentCaptor<ModerationAuditLogEntity> captor = ArgumentCaptor.forClass(ModerationAuditLogEntity.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().isCohortModeratorDelegation()).isTrue();
    }

    @Test
    void recordAudit_whenProfessor_savesAuditWithDelegationFalseAndProfessorRole() {
        final UUID cohortId = UUID.randomUUID();
        final UUID professorId = UUID.randomUUID();
        final UUID answerId = UUID.randomUUID();
        final UserIdentity user = new UserIdentity(professorId, Set.of("PROFESSOR"));

        final ModerationAuditEntry entry = new ModerationAuditEntry(
                cohortId,
                user,
                CommunityRole.PROFESSOR,
                ModerationAuditLogEntity.ACTION_EDIT_BODY,
                "ANSWER",
                answerId,
                "Correccion de sintaxis de codigo",
                "int a = 1",
                "int a = 2"
        );

        when(repository.save(any(ModerationAuditLogEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        final ModerationAuditLogEntity result = service.recordAudit(entry);

        assertThat(result.getModeratorSystemRole()).isEqualTo("PROFESSOR");
        assertThat(result.isCohortModeratorDelegation()).isFalse();
        assertThat(result.getAction()).isEqualTo("EDIT_BODY");
        assertThat(result.getTargetType()).isEqualTo("ANSWER");
        assertThat(result.getDetails()).contains("\"before\":\"int a = 1\"");
    }

    @Test
    void recordAudit_whenAdmin_savesAuditWithDelegationFalseAndAdminRole() {
        final UUID cohortId = UUID.randomUUID();
        final UUID adminId = UUID.randomUUID();
        final UUID postId = UUID.randomUUID();
        final UserIdentity user = new UserIdentity(adminId, Set.of("ADMIN"));

        final ModerationAuditEntry entry = new ModerationAuditEntry(
                cohortId,
                user,
                CommunityRole.ADMIN,
                ModerationAuditLogEntity.ACTION_EDIT_TITLE,
                "POST",
                postId,
                "Normalizacion de titulo",
                "Duda java",
                "Duda sobre colecciones en Java"
        );

        when(repository.save(any(ModerationAuditLogEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        final ModerationAuditLogEntity result = service.recordAudit(entry);

        assertThat(result.getModeratorSystemRole()).isEqualTo("ADMIN");
        assertThat(result.isCohortModeratorDelegation()).isFalse();
        assertThat(result.getAction()).isEqualTo("EDIT_TITLE");
    }

    @Test
    void recordAudit_whenReasonNullOrBlank_throwsValidationFailed() {
        final UUID cohortId = UUID.randomUUID();
        final UUID userId = UUID.randomUUID();
        final UserIdentity user = new UserIdentity(userId, Set.of("PROFESSOR"));

        final ModerationAuditEntry entryWithNullReason = new ModerationAuditEntry(
                cohortId, user, CommunityRole.PROFESSOR, "EDIT_BODY", "POST", UUID.randomUUID(),
                null, "old", "new"
        );

        final ModerationAuditEntry entryWithBlankReason = new ModerationAuditEntry(
                cohortId, user, CommunityRole.PROFESSOR, "EDIT_BODY", "POST", UUID.randomUUID(),
                "   ", "old", "new"
        );

        assertThatThrownBy(() -> service.recordAudit(entryWithNullReason))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("reason");

        assertThatThrownBy(() -> service.recordAudit(entryWithBlankReason))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("reason");
    }

    @Test
    void recordAudit_whenGestor_savesAuditWithGestorRole() {
        final UUID cohortId = UUID.randomUUID();
        final UUID gestorId = UUID.randomUUID();
        final UUID postId = UUID.randomUUID();
        final UserIdentity user = new UserIdentity(gestorId, Set.of("GESTOR"));

        final ModerationAuditEntry entry = new ModerationAuditEntry(
                cohortId, user, CommunityRole.ADMIN, "EDIT_BODY", "POST", postId,
                "Edicion administrativa", "antes", "despues"
        );
        when(repository.save(any(ModerationAuditLogEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        final ModerationAuditLogEntity result = service.recordAudit(entry);
        assertThat(result.getModeratorSystemRole()).isEqualTo("GESTOR");
    }

    @Test
    void recordAudit_whenProfessorReadOnly_savesAuditWithProfessorReadOnlyRole() {
        final UUID cohortId = UUID.randomUUID();
        final UUID profId = UUID.randomUUID();
        final UUID postId = UUID.randomUUID();
        final UserIdentity user = new UserIdentity(profId, Set.of("PROFESSOR_READ_ONLY"));

        final ModerationAuditEntry entry = new ModerationAuditEntry(
                cohortId, user, CommunityRole.PROFESSOR, "EDIT_TITLE", "POST", postId,
                "Revision de titulo", "antes", "despues"
        );
        when(repository.save(any(ModerationAuditLogEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        final ModerationAuditLogEntity result = service.recordAudit(entry);
        assertThat(result.getModeratorSystemRole()).isEqualTo("PROFESSOR_READ_ONLY");
    }

    @Test
    void recordAudit_trimsReasonCorrectly() {
        final UUID cohortId = UUID.randomUUID();
        final UUID userId = UUID.randomUUID();
        final UserIdentity user = new UserIdentity(userId, Set.of("PROFESSOR"));

        final ModerationAuditEntry entry = new ModerationAuditEntry(
                cohortId, user, CommunityRole.PROFESSOR, "EDIT_BODY", "POST", UUID.randomUUID(),
                "   Motivo con espacios   ", "old", "new"
        );
        when(repository.save(any(ModerationAuditLogEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        final ModerationAuditLogEntity result = service.recordAudit(entry);
        assertThat(result.getReason()).isEqualTo("Motivo con espacios");
    }

    @Test
    void recordAudit_whenRequiredParametersMissing_throwsValidationFailed() {
        final UUID cohortId = UUID.randomUUID();
        final UUID userId = UUID.randomUUID();
        final UserIdentity user = new UserIdentity(userId, Set.of("ADMIN"));

        assertThatThrownBy(() -> service.recordAudit(null))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("must not be null");

        final ModerationAuditEntry nullCohort = new ModerationAuditEntry(
                null, user, CommunityRole.ADMIN, "EDIT_TITLE", "POST", UUID.randomUUID(),
                "reason", "old", "new"
        );
        assertThatThrownBy(() -> service.recordAudit(nullCohort))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("cohort_id");

        final ModerationAuditEntry nullUser = new ModerationAuditEntry(
                cohortId, null, CommunityRole.ADMIN, "EDIT_TITLE", "POST", UUID.randomUUID(),
                "reason", "old", "new"
        );
        assertThatThrownBy(() -> service.recordAudit(nullUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("user identity");

        final ModerationAuditEntry nullUserId = new ModerationAuditEntry(
                cohortId, new UserIdentity(null, Set.of("ADMIN")), CommunityRole.ADMIN,
                "EDIT_TITLE", "POST", UUID.randomUUID(), "reason", "old", "new"
        );
        assertThatThrownBy(() -> service.recordAudit(nullUserId))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("user identity");

        final ModerationAuditEntry nullRole = new ModerationAuditEntry(
                cohortId, user, null, "EDIT_TITLE", "POST", UUID.randomUUID(),
                "reason", "old", "new"
        );
        assertThatThrownBy(() -> service.recordAudit(nullRole))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("community role");

        final ModerationAuditEntry nullAction = new ModerationAuditEntry(
                cohortId, user, CommunityRole.ADMIN, null, "POST", UUID.randomUUID(),
                "reason", "old", "new"
        );
        assertThatThrownBy(() -> service.recordAudit(nullAction))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("action");

        final ModerationAuditEntry nullTargetType = new ModerationAuditEntry(
                cohortId, user, CommunityRole.ADMIN, "EDIT_TITLE", null, UUID.randomUUID(),
                "reason", "old", "new"
        );
        assertThatThrownBy(() -> service.recordAudit(nullTargetType))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("target_type");

        final ModerationAuditEntry nullTargetId = new ModerationAuditEntry(
                cohortId, user, CommunityRole.ADMIN, "EDIT_TITLE", "POST", null,
                "reason", "old", "new"
        );
        assertThatThrownBy(() -> service.recordAudit(nullTargetId))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("target_id");
    }

    @Test
    void recordAudit_whenSerializationFails_throwsIllegalStateException() throws Exception {
        final ObjectMapper failingMapper = org.mockito.Mockito.mock(ObjectMapper.class);
        final ModerationAuditService failingService = new ModerationAuditService(repository, failingMapper);

        when(failingMapper.writeValueAsString(any()))
                .thenThrow(new com.fasterxml.jackson.core.JsonParseException(null, "Serialization error"));

        final ModerationAuditEntry entry = new ModerationAuditEntry(
                UUID.randomUUID(), new UserIdentity(UUID.randomUUID(), Set.of("ADMIN")),
                CommunityRole.ADMIN, "EDIT_TITLE", "POST", UUID.randomUUID(),
                "reason", "old", "new"
        );

        assertThatThrownBy(() -> failingService.recordAudit(entry))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Failed to serialize");
    }

    @Test
    void previousStatusBeforeHide_whenNoHideAudit_returnsDefault() {
        final UUID postId = UUID.randomUUID();
        when(repository.findFirstByTargetTypeAndTargetIdAndActionOrderByCreatedAtDesc(
                "POST", postId, ModerationAuditLogEntity.ACTION_HIDE_CONTENT))
                .thenReturn(null);

        final String status = service.previousStatusBeforeHide("POST", postId, "OPEN");

        assertThat(status).isEqualTo("OPEN");
    }

    @Test
    void previousStatusBeforeHide_whenHideAuditHasBeforeStatus_returnsIt() {
        final UUID postId = UUID.randomUUID();
        final ModerationAuditLogEntity hideEntry = new ModerationAuditLogEntity();
        hideEntry.setDetails("{\"action\":\"HIDE_CONTENT\",\"before\":{\"status\":\"CLOSED\"},"
                + "\"after\":{\"status\":\"HIDDEN\"}}");
        when(repository.findFirstByTargetTypeAndTargetIdAndActionOrderByCreatedAtDesc(
                "POST", postId, ModerationAuditLogEntity.ACTION_HIDE_CONTENT))
                .thenReturn(hideEntry);

        final String status = service.previousStatusBeforeHide("POST", postId, "OPEN");

        assertThat(status).isEqualTo("CLOSED");
    }

    @Test
    void previousStatusBeforeHide_whenDetailsMissing_returnsDefault() {
        final UUID postId = UUID.randomUUID();
        final ModerationAuditLogEntity hideEntry = new ModerationAuditLogEntity();
        hideEntry.setDetails("   ");
        when(repository.findFirstByTargetTypeAndTargetIdAndActionOrderByCreatedAtDesc(
                "POST", postId, ModerationAuditLogEntity.ACTION_HIDE_CONTENT))
                .thenReturn(hideEntry);

        final String status = service.previousStatusBeforeHide("POST", postId, "OPEN");

        assertThat(status).isEqualTo("OPEN");
    }

    @Test
    void previousStatusBeforeHide_whenDetailsMalformed_returnsDefault() {
        final UUID postId = UUID.randomUUID();
        final ModerationAuditLogEntity hideEntry = new ModerationAuditLogEntity();
        hideEntry.setDetails("{esto no es json");
        when(repository.findFirstByTargetTypeAndTargetIdAndActionOrderByCreatedAtDesc(
                "POST", postId, ModerationAuditLogEntity.ACTION_HIDE_CONTENT))
                .thenReturn(hideEntry);

        final String status = service.previousStatusBeforeHide("POST", postId, "OPEN");

        assertThat(status).isEqualTo("OPEN");
    }

    @Test
    void previousStatusBeforeHide_whenBeforeHasNoStatus_returnsDefault() {
        final UUID postId = UUID.randomUUID();
        final ModerationAuditLogEntity hideEntry = new ModerationAuditLogEntity();
        hideEntry.setDetails("{\"before\":{\"otro_campo\":\"x\"}}");
        when(repository.findFirstByTargetTypeAndTargetIdAndActionOrderByCreatedAtDesc(
                "POST", postId, ModerationAuditLogEntity.ACTION_HIDE_CONTENT))
                .thenReturn(hideEntry);

        final String status = service.previousStatusBeforeHide("POST", postId, "OPEN");

        assertThat(status).isEqualTo("OPEN");
    }
}
