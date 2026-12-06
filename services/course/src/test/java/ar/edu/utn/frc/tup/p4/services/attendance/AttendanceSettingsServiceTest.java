package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AbsenceThresholdType;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertLevel;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertRule;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertType;
import ar.edu.utn.frc.tup.p4.entities.AttendanceEntryMode;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatusColor;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceSettingsRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceStatusRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.NewStatus;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsUpdate;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsWithStatuses;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.StatusChange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Business rules of the attendance settings and statuses, with every collaborator mocked. */
@ExtendWith(MockitoExtension.class)
class AttendanceSettingsServiceTest {

    @Mock
    private AttendanceStatusRepository statusRepository;

    @Mock
    private AttendanceSettingsRepository settingsRepository;

    @Mock
    private AttendanceRecordRepository recordRepository;

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private AttendanceAccessService accessService;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private ApplicationEventPublisher events;

    private AttendanceSettingsService service;

    private final UUID cohortId = UUID.randomUUID();

    private AttendanceSettings settings;

    private List<AttendanceStatus> statuses;

    @BeforeEach
    void setUp() {
        service = new AttendanceSettingsService(statusRepository, settingsRepository, recordRepository,
                cohortRepository, accessService, currentUserProvider, events);
        settings = new AttendanceSettings();
        settings.setCourseCohortId(cohortId);
        statuses = new ArrayList<>();
        statuses.add(status("PRESENT", "Presente", "P", true, 0));
        statuses.add(status("ABSENT", "Ausente", "A", true, 1));
    }

    private AttendanceStatus status(String code, String name, String letter, boolean system, int order) {
        AttendanceStatus status = new AttendanceStatus();
        status.setId(UUID.randomUUID());
        status.setCourseCohortId(cohortId);
        status.setCode(code);
        status.setName(name);
        status.setLetter(letter);
        status.setColor(AttendanceStatusColor.GRAY);
        status.setValue(BigDecimal.ONE.setScale(2));
        status.setSystemDefined(system);
        status.setSortOrder(order);
        return status;
    }

    /** Makes the defaults "already exist" so load() never takes the creation path. */
    private void stubExistingDefaults() {
        when(settingsRepository.findByCourseCohortId(cohortId)).thenReturn(Optional.of(settings));
        when(statusRepository.countByCourseCohortId(cohortId)).thenReturn((long) statuses.size());
        when(statusRepository.findByCourseCohortIdOrderBySortOrderAscCreatedDatetimeAsc(cohortId))
                .thenReturn(statuses);
    }

    private SettingsUpdate update(String nextKey, int count, int percent, Integer qrStep) {
        return new SettingsUpdate(AttendanceEntryMode.KEYS, nextKey, AbsenceThresholdType.PERCENT,
                count, percent, qrStep, null);
    }

    private void assertRule(Runnable action, HttpStatus http, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(AttendanceRuleException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(code);
                    assertThat(ex.getStatusCode()).isEqualTo(http);
                });
    }

    private AttendanceStatus customStatus() {
        AttendanceStatus custom = status("TARDE", "Tarde", "T", false, 2);
        statuses.add(custom);
        stubExistingDefaults();
        when(statusRepository.findByIdAndCourseCohortId(custom.getId(), cohortId))
                .thenReturn(Optional.of(custom));
        return custom;
    }

    // ---- load / defaults ----

    @Test
    void getSettings_withoutDefaults_createsSettingsAndTwoSystemStatuses() {
        when(settingsRepository.findByCourseCohortId(cohortId))
                .thenReturn(Optional.empty(), Optional.empty(), Optional.of(settings));
        when(statusRepository.countByCourseCohortId(cohortId)).thenReturn(0L, 0L);
        when(statusRepository.findByCourseCohortIdOrderBySortOrderAscCreatedDatetimeAsc(cohortId))
                .thenReturn(statuses);

        SettingsWithStatuses result = service.getSettings(cohortId);

        verify(accessService).requireRead(cohortId);
        // The cohort row is locked so two concurrent first accesses create the defaults once.
        verify(cohortRepository).findByIdAndActiveTrueForUpdate(cohortId);
        ArgumentCaptor<AttendanceStatus> saved = ArgumentCaptor.forClass(AttendanceStatus.class);
        verify(statusRepository, Mockito.times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(AttendanceStatus::getCode)
                .containsExactly("PRESENT", "ABSENT");
        assertThat(saved.getAllValues()).allMatch(AttendanceStatus::isSystemDefined);
        assertThat(saved.getAllValues().get(0).getValue()).isEqualByComparingTo("1");
        assertThat(saved.getAllValues().get(1).getValue()).isEqualByComparingTo("0");
        verify(settingsRepository).save(any(AttendanceSettings.class));
        assertThat(result.statuses()).hasSize(2);
    }

    @Test
    void getSettings_withExistingDefaults_doesNotLockNorCreate() {
        stubExistingDefaults();

        SettingsWithStatuses result = service.getSettings(cohortId);

        verify(cohortRepository, never()).findByIdAndActiveTrueForUpdate(any());
        verify(statusRepository, never()).save(any());
        // Missing alert rules are filled with their defaults on every read.
        assertThat(result.settings().getAlertRules()).hasSize(AttendanceAlertType.values().length);
    }

    @Test
    void qrStepSeconds_withoutSettings_usesDefaultAndNeverCreatesAnything() {
        when(settingsRepository.findByCourseCohortId(cohortId)).thenReturn(Optional.empty());

        assertThat(service.qrStepSeconds(cohortId)).isEqualTo(AttendanceSettings.DEFAULT_QR_STEP_SECONDS);

        verify(settingsRepository, never()).save(any());
        verify(accessService, never()).requireRead(any());
    }

    // ---- updateSettings ----

    @Test
    void updateSettings_validValues_persistsAndRequestsAlertCheck() {
        stubExistingDefaults();
        UUID userId = UUID.randomUUID();
        when(currentUserProvider.getUserId()).thenReturn(userId);

        service.updateSettings(cohortId, update("Enter", 3, 40, 5));

        verify(accessService).requireWrite(cohortId);
        assertThat(settings.getNextStudentKey()).isEqualTo("Enter");
        assertThat(settings.getEntryMode()).isEqualTo(AttendanceEntryMode.KEYS);
        assertThat(settings.getAbsenceThresholdType()).isEqualTo(AbsenceThresholdType.PERCENT);
        assertThat(settings.getAbsenceThresholdCount()).isEqualTo(3);
        assertThat(settings.getAbsenceThresholdPercent()).isEqualTo(40);
        assertThat(settings.getQrStepSeconds()).isEqualTo(5);
        assertThat(settings.getLastUpdatedUser()).isEqualTo(userId);
        verify(settingsRepository).save(settings);
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue()).isEqualTo(new AbsenceReevaluationRequested(cohortId));
    }

    @Test
    void updateSettings_nullQrStep_leavesItUntouched() {
        stubExistingDefaults();
        settings.setQrStepSeconds(3);

        service.updateSettings(cohortId, update("Enter", 3, 40, null));

        assertThat(settings.getQrStepSeconds()).isEqualTo(3);
    }

    @Test
    void updateSettings_alertRules_areCopiedNotShared() {
        stubExistingDefaults();
        AttendanceAlertRule incoming = new AttendanceAlertRule(AttendanceAlertLevel.LOW, false);
        SettingsUpdate update = new SettingsUpdate(AttendanceEntryMode.CHECKS, "Enter",
                AbsenceThresholdType.COUNT, 3, 40, null,
                Map.of(AttendanceAlertType.SHARED_DEVICE, incoming));

        service.updateSettings(cohortId, update);

        AttendanceAlertRule stored = settings.getAlertRules().get(AttendanceAlertType.SHARED_DEVICE);
        assertThat(stored).isNotSameAs(incoming);
        assertThat(stored.getLevel()).isEqualTo(AttendanceAlertLevel.LOW);
        assertThat(stored.isVisible()).isFalse();
    }

    @Test
    void updateSettings_invalidCount_isRejectedBeforeAnyWrite() {
        stubExistingDefaults();

        assertRule(() -> service.updateSettings(cohortId, update("Enter", 0, 40, null)),
                HttpStatus.BAD_REQUEST, "INVALID_THRESHOLD_COUNT");

        verify(settingsRepository, never()).save(any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    void updateSettings_percentOutOfRange_isRejected() {
        stubExistingDefaults();

        assertRule(() -> service.updateSettings(cohortId, update("Enter", 3, 0, null)),
                HttpStatus.BAD_REQUEST, "INVALID_THRESHOLD_PERCENT");
        assertRule(() -> service.updateSettings(cohortId, update("Enter", 3, 101, null)),
                HttpStatus.BAD_REQUEST, "INVALID_THRESHOLD_PERCENT");
    }

    @Test
    void updateSettings_percentBoundaries_areAccepted() {
        stubExistingDefaults();

        service.updateSettings(cohortId, update("Enter", 1, 1, null));
        service.updateSettings(cohortId, update("Enter", 1, 100, null));

        assertThat(settings.getAbsenceThresholdPercent()).isEqualTo(100);
    }

    @Test
    void updateSettings_qrStepOutOfRange_isRejected() {
        stubExistingDefaults();

        assertRule(() -> service.updateSettings(cohortId, update("Enter", 3, 40, 2)),
                HttpStatus.BAD_REQUEST, "INVALID_QR_STEP");
        assertRule(() -> service.updateSettings(cohortId, update("Enter", 3, 40, 6)),
                HttpStatus.BAD_REQUEST, "INVALID_QR_STEP");
    }

    @Test
    void updateSettings_invalidNextKeys_areRejected() {
        stubExistingDefaults();

        assertRule(() -> service.updateSettings(cohortId, update(null, 3, 40, null)),
                HttpStatus.BAD_REQUEST, "INVALID_NEXT_KEY");
        assertRule(() -> service.updateSettings(cohortId, update("", 3, 40, null)),
                HttpStatus.BAD_REQUEST, "INVALID_NEXT_KEY");
        assertRule(() -> service.updateSettings(cohortId,
                        update("x".repeat(AttendanceSettings.MAX_KEY_LENGTH + 1), 3, 40, null)),
                HttpStatus.BAD_REQUEST, "INVALID_NEXT_KEY");
    }

    @Test
    void updateSettings_reservedKey_isRejected() {
        stubExistingDefaults();

        assertRule(() -> service.updateSettings(cohortId, update("Backspace", 3, 40, null)),
                HttpStatus.BAD_REQUEST, "RESERVED_NEXT_KEY");
    }

    @Test
    void updateSettings_keyUsedByActiveStatusLetter_isRejectedCaseInsensitively() {
        stubExistingDefaults();

        assertRule(() -> service.updateSettings(cohortId, update("p", 3, 40, null)),
                HttpStatus.BAD_REQUEST, "NEXT_KEY_USED_BY_STATUS");
    }

    @Test
    void updateSettings_keyOfInactiveStatusLetter_isAllowed() {
        statuses.get(0).setActive(false);
        stubExistingDefaults();

        service.updateSettings(cohortId, update("P", 3, 40, null));

        assertThat(settings.getNextStudentKey()).isEqualTo("P");
    }

    // ---- createStatus ----

    @Test
    void createStatus_valid_buildsGrayComplementaryStatusAfterTheLastOne() {
        stubExistingDefaults();
        when(statusRepository.save(any(AttendanceStatus.class))).thenAnswer(i -> i.getArgument(0));

        AttendanceStatus created = service.createStatus(cohortId,
                new NewStatus("  Tarde  ", "t", AttendanceStatusColor.RED));

        assertThat(created.getName()).isEqualTo("Tarde");
        assertThat(created.getLetter()).isEqualTo("T");
        assertThat(created.getCode()).isEqualTo("TARDE");
        // The requested color is ignored on purpose: custom tags are always gray.
        assertThat(created.getColor()).isEqualTo(AttendanceStatusColor.GRAY);
        assertThat(created.getValue()).isEqualByComparingTo("1");
        assertThat(created.isSystemDefined()).isFalse();
        assertThat(created.getSortOrder()).isEqualTo(2);
    }

    @Test
    void createStatus_atLimit_isRejected() {
        for (int i = statuses.size(); i < AttendanceSettingsService.MAX_STATUSES; i++) {
            statuses.add(status("S" + i, "S" + i, String.valueOf((char) ('B' + i)), false, i));
        }
        stubExistingDefaults();

        assertRule(() -> service.createStatus(cohortId, new NewStatus("Extra", "Z", null)),
                HttpStatus.BAD_REQUEST, "MAX_STATUSES_REACHED");
    }

    @Test
    void createStatus_invalidNames_areRejected() {
        stubExistingDefaults();

        assertRule(() -> service.createStatus(cohortId, new NewStatus("   ", "T", null)),
                HttpStatus.BAD_REQUEST, "EMPTY_NAME");
        assertRule(() -> service.createStatus(cohortId, new NewStatus(null, "T", null)),
                HttpStatus.BAD_REQUEST, "EMPTY_NAME");
        assertRule(() -> service.createStatus(cohortId,
                        new NewStatus("n".repeat(AttendanceStatus.MAX_NAME_LENGTH + 1), "T", null)),
                HttpStatus.BAD_REQUEST, "NAME_TOO_LONG");
    }

    @Test
    void createStatus_invalidLetters_areRejected() {
        stubExistingDefaults();

        assertRule(() -> service.createStatus(cohortId, new NewStatus("Tarde", "1", null)),
                HttpStatus.BAD_REQUEST, "INVALID_LETTER");
        assertRule(() -> service.createStatus(cohortId, new NewStatus("Tarde", "TT", null)),
                HttpStatus.BAD_REQUEST, "INVALID_LETTER");
        assertRule(() -> service.createStatus(cohortId, new NewStatus("Tarde", null, null)),
                HttpStatus.BAD_REQUEST, "INVALID_LETTER");
    }

    @Test
    void createStatus_spanishEnieIsAValidLetter() {
        stubExistingDefaults();
        when(statusRepository.save(any(AttendanceStatus.class))).thenAnswer(i -> i.getArgument(0));

        AttendanceStatus created = service.createStatus(cohortId, new NewStatus("Nandu", "ñ", null));

        assertThat(created.getLetter()).isEqualTo("Ñ");
    }

    @Test
    void createStatus_duplicateActiveLetter_isRejected() {
        stubExistingDefaults();

        assertRule(() -> service.createStatus(cohortId, new NewStatus("Pausa", "p", null)),
                HttpStatus.BAD_REQUEST, "DUPLICATE_LETTER");
    }

    @Test
    void createStatus_letterEqualToNextStudentKey_isRejected() {
        settings.setNextStudentKey("Z");
        stubExistingDefaults();

        assertRule(() -> service.createStatus(cohortId, new NewStatus("Zeta", "z", null)),
                HttpStatus.BAD_REQUEST, "LETTER_USED_AS_NEXT_KEY");
    }

    @Test
    void createStatus_codeSlug_stripsAccentsAndSymbols() {
        stubExistingDefaults();
        when(statusRepository.save(any(AttendanceStatus.class))).thenAnswer(i -> i.getArgument(0));

        AttendanceStatus created = service.createStatus(cohortId,
                new NewStatus("!Retiro Ánticipado!", "R", null));

        assertThat(created.getCode()).isEqualTo("RETIRO_ANTICIPADO");
    }

    @Test
    void createStatus_codeCollision_appendsIncrementingSuffix() {
        stubExistingDefaults();
        when(statusRepository.existsByCourseCohortIdAndCode(cohortId, "TARDE")).thenReturn(true);
        when(statusRepository.existsByCourseCohortIdAndCode(cohortId, "TARDE_2")).thenReturn(true);
        when(statusRepository.save(any(AttendanceStatus.class))).thenAnswer(i -> i.getArgument(0));

        AttendanceStatus created = service.createStatus(cohortId, new NewStatus("Tarde", "T", null));

        assertThat(created.getCode()).isEqualTo("TARDE_3");
    }

    @Test
    void createStatus_symbolOnlyName_fallsBackToGenericCode() {
        stubExistingDefaults();
        when(statusRepository.save(any(AttendanceStatus.class))).thenAnswer(i -> i.getArgument(0));

        AttendanceStatus created = service.createStatus(cohortId, new NewStatus("???", "Q", null));

        assertThat(created.getCode()).isEqualTo("STATUS");
    }

    // ---- updateStatus ----

    @Test
    void updateStatus_unknownStatus_returnsNotFound() {
        stubExistingDefaults();
        UUID missing = UUID.randomUUID();
        when(statusRepository.findByIdAndCourseCohortId(missing, cohortId)).thenReturn(Optional.empty());

        assertRule(() -> service.updateStatus(cohortId, missing, new StatusChange("x", null, null, null)),
                HttpStatus.NOT_FOUND, "STATUS_NOT_FOUND");
    }

    @Test
    void updateStatus_deactivatingSystemStatus_isRejected() {
        stubExistingDefaults();
        AttendanceStatus present = statuses.get(0);
        when(statusRepository.findByIdAndCourseCohortId(present.getId(), cohortId))
                .thenReturn(Optional.of(present));

        assertRule(() -> service.updateStatus(cohortId, present.getId(),
                        new StatusChange(null, null, null, false)),
                HttpStatus.BAD_REQUEST, "SYSTEM_STATUS_PROTECTED");
    }

    @Test
    void updateStatus_renamingSystemStatus_isAllowedAndKeepsOtherFields() {
        stubExistingDefaults();
        AttendanceStatus present = statuses.get(0);
        when(statusRepository.findByIdAndCourseCohortId(present.getId(), cohortId))
                .thenReturn(Optional.of(present));
        when(statusRepository.save(present)).thenReturn(present);

        AttendanceStatus changed = service.updateStatus(cohortId, present.getId(),
                new StatusChange("Asistio", null, null, null));

        assertThat(changed.getName()).isEqualTo("Asistio");
        assertThat(changed.getLetter()).isEqualTo("P");
        assertThat(changed.isActive()).isTrue();
    }

    @Test
    void updateStatus_ownLetter_doesNotCountAsDuplicate() {
        stubExistingDefaults();
        AttendanceStatus present = statuses.get(0);
        when(statusRepository.findByIdAndCourseCohortId(present.getId(), cohortId))
                .thenReturn(Optional.of(present));
        when(statusRepository.save(present)).thenReturn(present);

        service.updateStatus(cohortId, present.getId(), new StatusChange(null, "p", null, null));

        assertThat(present.getLetter()).isEqualTo("P");
    }

    @Test
    void updateStatus_letterOfAnotherActiveStatus_isRejected() {
        stubExistingDefaults();
        AttendanceStatus present = statuses.get(0);
        when(statusRepository.findByIdAndCourseCohortId(present.getId(), cohortId))
                .thenReturn(Optional.of(present));

        assertRule(() -> service.updateStatus(cohortId, present.getId(),
                        new StatusChange(null, "A", null, null)),
                HttpStatus.BAD_REQUEST, "DUPLICATE_LETTER");
    }

    @Test
    void updateStatus_deactivatingCustomStatus_skipsLetterCollisionCheck() {
        AttendanceStatus custom = status("TARDE", "Tarde", "A", false, 2);
        statuses.add(custom);
        stubExistingDefaults();
        when(statusRepository.findByIdAndCourseCohortId(custom.getId(), cohortId))
                .thenReturn(Optional.of(custom));
        when(statusRepository.save(custom)).thenReturn(custom);

        // Its letter clashes with ABSENT, but an inactive status does not hold a letter.
        AttendanceStatus changed = service.updateStatus(cohortId, custom.getId(),
                new StatusChange(null, null, null, false));

        assertThat(changed.isActive()).isFalse();
    }

    // ---- deleteStatus ----

    @Test
    void deleteStatus_systemStatus_isProtected() {
        stubExistingDefaults();
        AttendanceStatus absent = statuses.get(1);
        when(statusRepository.findByIdAndCourseCohortId(absent.getId(), cohortId))
                .thenReturn(Optional.of(absent));

        assertRule(() -> service.deleteStatus(cohortId, absent.getId(), true),
                HttpStatus.CONFLICT, "SYSTEM_STATUS_PROTECTED");
        verify(statusRepository, never()).delete(any());
    }

    @Test
    void deleteStatus_usedAsRecordMark_isRejectedEvenWhenForced() {
        AttendanceStatus custom = customStatus();
        when(recordRepository.existsByStatusId(custom.getId())).thenReturn(true);

        assertRule(() -> service.deleteStatus(cohortId, custom.getId(), true),
                HttpStatus.CONFLICT, "STATUS_HAS_RECORDS");
        verify(recordRepository, never()).removeTag(any());
        verify(statusRepository, never()).delete(any());
    }

    @Test
    void deleteStatus_usedAsTagWithoutForce_isRejected() {
        AttendanceStatus custom = customStatus();
        when(recordRepository.existsByTag(custom.getId())).thenReturn(true);

        assertRule(() -> service.deleteStatus(cohortId, custom.getId(), false),
                HttpStatus.CONFLICT, "STATUS_HAS_RECORDS");
        verify(statusRepository, never()).delete(any());
    }

    @Test
    void deleteStatus_usedAsTagWithForce_removesTagFirstThenDeletes() {
        AttendanceStatus custom = customStatus();
        when(recordRepository.existsByTag(custom.getId())).thenReturn(true);

        service.deleteStatus(cohortId, custom.getId(), true);

        InOrder order = Mockito.inOrder(recordRepository, statusRepository);
        order.verify(recordRepository).removeTag(custom.getId());
        order.verify(statusRepository).delete(custom);
    }

    @Test
    void deleteStatus_unused_deletesWithoutTouchingRecords() {
        AttendanceStatus custom = customStatus();

        service.deleteStatus(cohortId, custom.getId(), false);

        verify(recordRepository, never()).removeTag(any());
        verify(statusRepository).delete(custom);
    }
}
