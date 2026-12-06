package com.utn.socialnotifications.notifications.category.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.category.model.NotificationCategory;
import com.utn.socialnotifications.notifications.category.model.NotificationCategoryAudit;
import com.utn.socialnotifications.notifications.category.model.NotificationTypeCategory;
import com.utn.socialnotifications.notifications.category.repository.NotificationCategoryAuditRepository;
import com.utn.socialnotifications.notifications.category.service.CategoryAuditRecorder.CategoryChange;
import com.utn.socialnotifications.notifications.category.service.CategoryAuditRecorder.CategoryState;
import com.utn.socialnotifications.notifications.category.service.CategoryAuditRecorder.MappingChange;
import com.utn.socialnotifications.notifications.category.service.CategoryAuditRecorder.MappingState;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** What the audit trail keeps of each change to a category or a type mapping. */
class CategoryAuditRecorderTest {

    private static final Instant AT = Instant.parse("2026-10-30T12:00:00Z");

    private final NotificationCategoryAuditRepository repository = mock(NotificationCategoryAuditRepository.class);

    private final CategoryAuditRecorder recorder = new CategoryAuditRecorder(repository, new ObjectMapper());

    @Test
    void aCreatedCategoryKeepsOnlyTheNewSnapshot() {
        final CategoryState after = CategoryState.of(new NotificationCategory("CHAT", "Chat", 1, "admin", AT));

        recorder.recordCategory(NotificationCategoryAudit.ACTION_CREATE, new CategoryChange(null, after),
                "admin", "alta");

        final NotificationCategoryAudit audit = saved();
        assertThat(audit.getId()).isNull();
        assertThat(audit.getTargetKind()).isEqualTo(NotificationCategoryAudit.KIND_CATEGORY);
        assertThat(audit.getTargetKey()).isEqualTo("CHAT");
        assertThat(audit.getAction()).isEqualTo(NotificationCategoryAudit.ACTION_CREATE);
        assertThat(audit.getAdminId()).isEqualTo("admin");
        assertThat(audit.getReason()).isEqualTo("alta");
        assertThat(audit.getPreviousSnapshot()).isNull();
        assertThat(audit.getNewSnapshot()).contains("\"code\":\"CHAT\"").contains("\"defaultLabel\":\"Chat\"");
        assertThat(audit.getCreatedAt()).isNotNull();
    }

    @Test
    void aDeletedCategoryIsKeyedByWhatItWas() {
        final CategoryState before = new CategoryState("ALERTS", "Alertas", 2, true, false);

        recorder.recordCategory(NotificationCategoryAudit.ACTION_DELETE, new CategoryChange(before, null),
                "admin", "baja");

        final NotificationCategoryAudit audit = saved();
        assertThat(audit.getTargetKey()).isEqualTo("ALERTS");
        assertThat(audit.getPreviousSnapshot()).contains("ALERTS");
        assertThat(audit.getNewSnapshot()).isNull();
    }

    @Test
    void aMappingChangeKeepsBothSides() {
        final MappingState before = MappingState.of(new NotificationTypeCategory("CHAT_X", "CHAT", "admin", AT));
        final MappingState after = new MappingState("CHAT_X", "ALERTS");

        recorder.recordMapping(NotificationCategoryAudit.ACTION_UPDATE, new MappingChange(before, after),
                "admin", "mover");

        final NotificationCategoryAudit audit = saved();
        assertThat(audit.getTargetKind()).isEqualTo(NotificationCategoryAudit.KIND_TYPE_MAPPING);
        assertThat(audit.getTargetKey()).isEqualTo("CHAT_X");
        assertThat(audit.getPreviousSnapshot()).contains("\"categoryCode\":\"CHAT\"");
        assertThat(audit.getNewSnapshot()).contains("\"categoryCode\":\"ALERTS\"");
    }

    @Test
    void aRemovedMappingIsKeyedByWhatItWas() {
        recorder.recordMapping(NotificationCategoryAudit.ACTION_DELETE,
                new MappingChange(new MappingState("CHAT_Y", "CHAT"), null), "admin", "quitar");

        assertThat(saved().getTargetKey()).isEqualTo("CHAT_Y");
    }

    @Test
    void aSnapshotThatCannotBeWrittenFailsTheChange() throws JsonProcessingException {
        final ObjectMapper broken = mock(ObjectMapper.class);
        when(broken.writeValueAsString(any())).thenThrow(new JsonProcessingException("no") { });
        final CategoryAuditRecorder failing = new CategoryAuditRecorder(repository, broken);
        final CategoryChange change = new CategoryChange(null, new CategoryState("CHAT", "Chat", 1, true, true));

        assertThrows(IllegalStateException.class,
                () -> failing.recordCategory(NotificationCategoryAudit.ACTION_CREATE, change, "admin", "alta"));
    }

    private NotificationCategoryAudit saved() {
        final ArgumentCaptor<NotificationCategoryAudit> audit = ArgumentCaptor.forClass(NotificationCategoryAudit.class);
        verify(repository).save(audit.capture());
        return audit.getValue();
    }
}
