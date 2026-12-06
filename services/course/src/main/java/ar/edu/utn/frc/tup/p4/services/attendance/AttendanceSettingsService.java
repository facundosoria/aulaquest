package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AbsenceThresholdType;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Attendance settings and statuses of a Course Cohort. The defaults (the two
 * system statuses and the default settings) are created lazily and
 * idempotently on first access.
 */
@Service
@SuppressWarnings({"PMD.GodClass", "PMD.TooManyMethods", "PMD.CommentSize"})
public class AttendanceSettingsService {

    /** Maximum number of statuses a cohort may hold, system ones included. */
    public static final int MAX_STATUSES = 6;

    /** Code of the system status that counts as full attendance. */
    public static final String PRESENT_CODE = "PRESENT";

    /** Code of the system status that counts as an absence. */
    public static final String ABSENT_CODE = "ABSENT";

    /** Lowest accepted absence count threshold. */
    private static final int MIN_THRESHOLD_COUNT = 1;

    /** Lowest accepted absence percent threshold. */
    private static final int MIN_THRESHOLD_PERCENT = 1;

    /** Highest accepted absence percent threshold. */
    private static final int MAX_THRESHOLD_PERCENT = 100;

    /** Decimals a status value may have. */
    private static final int VALUE_SCALE = AttendanceStatus.VALUE_SCALE;

    /** Characters of the status code kept free for a numeric suffix. */
    private static final int CODE_SUFFIX_ROOM = 4;

    /** Accepted letters: one uppercase letter, the Spanish enie included. */
    private static final Pattern LETTER_PATTERN = Pattern.compile("[A-ZÑ]");

    /** Characters that are not part of a status code slug. */
    private static final Pattern NON_CODE_CHARACTERS = Pattern.compile("[^A-Z0-9]+");

    /** Keys that already have a meaning in the manual list and cannot move to the next student. */
    private static final Set<String> RESERVED_KEYS = Set.of(
            "Backspace", "Delete", "Tab", "Escape", "ArrowUp",
            "Shift", "Control", "Alt", "Meta", "AltGraph", "CapsLock", "Fn", "FnLock",
            "Hyper", "Super", "Symbol", "SymbolLock", "NumLock", "ScrollLock");

    /** Statuses persistence. */
    private final AttendanceStatusRepository statusRepository;

    /** Settings persistence. */
    private final AttendanceSettingsRepository settingsRepository;

    /** Records persistence, to protect statuses already in use. */
    private final AttendanceRecordRepository recordRepository;

    /** Cohort persistence, used to serialize the creation of defaults. */
    private final CourseCohortRepository cohortRepository;

    /** Authorization of the module. */
    private final AttendanceAccessService accessService;

    /** Authenticated user supplier. */
    private final CurrentUserProvider currentUserProvider;

    /** Asks for the absence alerts to be checked once the settings are committed. */
    private final ApplicationEventPublisher applicationEvents;

    /**
     * Creates the service.
     *
     * @param statuses statuses persistence
     * @param settings settings persistence
     * @param records records persistence
     * @param cohorts cohort persistence
     * @param access authorization of the module
     * @param userProvider authenticated user supplier
     * @param events Spring application event publisher
     */
    public AttendanceSettingsService(AttendanceStatusRepository statuses,
                                     AttendanceSettingsRepository settings,
                                     AttendanceRecordRepository records,
                                     CourseCohortRepository cohorts,
                                     AttendanceAccessService access,
                                     CurrentUserProvider userProvider,
                                     ApplicationEventPublisher events) {
        this.statusRepository = statuses;
        this.settingsRepository = settings;
        this.recordRepository = records;
        this.cohortRepository = cohorts;
        this.accessService = access;
        this.currentUserProvider = userProvider;
        this.applicationEvents = events;
    }

    /**
     * Settings of a cohort together with its statuses.
     *
     * @param settings the settings row
     * @param statuses every status of the cohort, in legend order
     */
    public record SettingsWithStatuses(AttendanceSettings settings, List<AttendanceStatus> statuses) {
    }

    /**
     * New values of the settings.
     *
     * @param entryMode how the manual list is marked
     * @param nextStudentKey key that moves to the next student
     * @param absenceThresholdType how the absence threshold is read
     * @param absenceThresholdCount absences that flag a student
     * @param absenceThresholdPercent percentage of absences that flags a student
     * @param qrStepSeconds seconds each QR code lives, null to leave it as it is
     * @param alertRules level and visibility per alert type, null to leave them as they are
     */
    public record SettingsUpdate(AttendanceEntryMode entryMode,
                                 String nextStudentKey,
                                 AbsenceThresholdType absenceThresholdType,
                                 int absenceThresholdCount,
                                 int absenceThresholdPercent,
                                 Integer qrStepSeconds,
                                 Map<AttendanceAlertType, AttendanceAlertRule> alertRules) {
    }

    /**
     * Values of a new status.
     *
     * @param name display name
     * @param letter keyboard letter
     * @param color display color
     */
    public record NewStatus(String name, String letter, AttendanceStatusColor color) {
    }

    /**
     * Changes to a status; a null member is left as it is.
     *
     * @param name new display name
     * @param letter new keyboard letter
     * @param color new display color
     * @param active new active flag
     */
    public record StatusChange(String name, String letter, AttendanceStatusColor color, Boolean active) {
    }

    /**
     * Reads the settings and statuses of a cohort, creating the defaults when missing.
     *
     * @param courseCohortId Course Cohort identifier
     * @return settings and statuses
     */
    @Transactional
    public SettingsWithStatuses getSettings(UUID courseCohortId) {
        accessService.requireRead(courseCohortId);
        return load(courseCohortId);
    }

    /**
     * Seconds each QR code lives in a cohort. It never creates anything, so an anonymous student
     * scan can ask for it; a cohort without settings uses the default.
     *
     * @param courseCohortId Course Cohort identifier
     * @return seconds of one QR window
     */
    @Transactional(readOnly = true)
    public int qrStepSeconds(UUID courseCohortId) {
        return settingsRepository.findByCourseCohortId(courseCohortId)
                .map(AttendanceSettings::getQrStepSeconds)
                .orElse(AttendanceSettings.DEFAULT_QR_STEP_SECONDS);
    }

    /**
     * Replaces the settings of a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param update new values
     * @return settings and statuses after the change
     */
    @Transactional
    public SettingsWithStatuses updateSettings(UUID courseCohortId, SettingsUpdate update) {
        accessService.requireWrite(courseCohortId);
        SettingsWithStatuses current = load(courseCohortId);
        validateNextKey(update.nextStudentKey(), current.statuses());
        requireInRange(update.absenceThresholdCount(), MIN_THRESHOLD_COUNT, Integer.MAX_VALUE,
                "INVALID_THRESHOLD_COUNT", "The absence count must be greater than 0");
        requireInRange(update.absenceThresholdPercent(), MIN_THRESHOLD_PERCENT, MAX_THRESHOLD_PERCENT,
                "INVALID_THRESHOLD_PERCENT", "The absence percent must be between 1 and 100");

        if (update.qrStepSeconds() != null) {
            requireInRange(update.qrStepSeconds(), AttendanceSettings.MIN_QR_STEP_SECONDS,
                    AttendanceSettings.MAX_QR_STEP_SECONDS, "INVALID_QR_STEP",
                    "The QR time must be between 3 and 5 seconds");
        }

        AttendanceSettings settings = current.settings();
        if (update.qrStepSeconds() != null) {
            settings.setQrStepSeconds(update.qrStepSeconds());
        }
        if (update.alertRules() != null) {
            update.alertRules().forEach((type, rule) -> settings.getAlertRules()
                    .put(type, new AttendanceAlertRule(rule.getLevel(), rule.isVisible())));
        }
        settings.setEntryMode(update.entryMode());
        settings.setNextStudentKey(update.nextStudentKey());
        settings.setAbsenceThresholdType(update.absenceThresholdType());
        settings.setAbsenceThresholdCount(update.absenceThresholdCount());
        settings.setAbsenceThresholdPercent(update.absenceThresholdPercent());
        settings.markUpdatedBy(currentUserProvider.getUserId());
        settingsRepository.save(settings);
        requestAbsenceAlertCheck(courseCohortId);
        return current;
    }

    /**
     * Asks for the absence alerts of a cohort to be checked once the running transaction commits.
     *
     * @param courseCohortId Course Cohort identifier
     */
    public void requestAbsenceAlertCheck(UUID courseCohortId) {
        applicationEvents.publishEvent(new AbsenceReevaluationRequested(courseCohortId));
    }

    /**
     * Adds a custom status to a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param request values of the new status
     * @return the created status
     */
    @Transactional
    public AttendanceStatus createStatus(UUID courseCohortId, NewStatus request) {
        accessService.requireWrite(courseCohortId);
        SettingsWithStatuses current = load(courseCohortId);
        List<AttendanceStatus> statuses = current.statuses();
        if (statuses.size() >= MAX_STATUSES) {
            throw rule(HttpStatus.BAD_REQUEST, "MAX_STATUSES_REACHED",
                    "A cohort holds at most " + MAX_STATUSES + " statuses");
        }
        String name = validName(request.name());
        String letter = validLetter(request.letter());
        requireLetterFree(letter, null, statuses, current.settings());

        AttendanceStatus status = new AttendanceStatus();
        status.setCourseCohortId(courseCohortId);
        status.setCode(uniqueCode(courseCohortId, name));
        status.setName(name);
        status.setLetter(letter);
        // The color is not configurable: present is green, absent is red and the tags are gray.
        status.setColor(AttendanceStatusColor.GRAY);
        // A complementary status never changes what the attendance counts: that is only present or absent.
        status.setValue(BigDecimal.ONE.setScale(VALUE_SCALE));
        status.setSystemDefined(false);
        status.setSortOrder(statuses.stream().mapToInt(AttendanceStatus::getSortOrder).max().orElse(-1) + 1);
        status.markCreatedBy(currentUserProvider.getUserId());
        return statusRepository.save(status);
    }

    /**
     * Changes a status of a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param statusId status identifier
     * @param change fields to change
     * @return the changed status
     */
    @Transactional
    public AttendanceStatus updateStatus(UUID courseCohortId, UUID statusId, StatusChange change) {
        accessService.requireWrite(courseCohortId);
        SettingsWithStatuses current = load(courseCohortId);
        AttendanceStatus status = findStatus(courseCohortId, statusId);

        if (status.isSystemDefined()) {
            requireSystemStatusIntact(change);
        }
        String letter = change.letter() == null ? status.getLetter() : validLetter(change.letter());
        boolean active = change.active() == null ? status.isActive() : change.active();
        if (active) {
            requireLetterFree(letter, status.getId(), current.statuses(), current.settings());
        }
        if (change.name() != null) {
            status.setName(validName(change.name()));
        }
        status.setLetter(letter);
        status.setActive(active);
        // The color is not configurable: a tag is always gray. An incoming color is ignored.
        status.markUpdatedBy(currentUserProvider.getUserId());
        return statusRepository.save(status);
    }

    /**
     * Deletes a status. One that records already carry is only deleted when forced: it is then
     * removed from those records first.
     *
     * @param courseCohortId Course Cohort identifier
     * @param statusId status identifier
     * @param force true to delete the status even if records carry it
     */
    @Transactional
    public void deleteStatus(UUID courseCohortId, UUID statusId, boolean force) {
        accessService.requireWrite(courseCohortId);
        load(courseCohortId);
        AttendanceStatus status = findStatus(courseCohortId, statusId);
        if (status.isSystemDefined()) {
            throw rule(HttpStatus.CONFLICT, "SYSTEM_STATUS_PROTECTED", "A system status cannot be deleted");
        }
        if (recordRepository.existsByStatusId(statusId)) {
            throw rule(HttpStatus.CONFLICT, "STATUS_HAS_RECORDS",
                    "A status used as the mark of a record cannot be deleted");
        }
        if (recordRepository.existsByTag(statusId)) {
            if (!force) {
                throw rule(HttpStatus.CONFLICT, "STATUS_HAS_RECORDS",
                        "A status that already has records needs a confirmation to be deleted");
            }
            recordRepository.removeTag(statusId);
        }
        statusRepository.delete(status);
    }

    /**
     * Loads the settings and statuses of a cohort, creating the defaults when
     * missing. The caller has already authorized the access.
     *
     * @param courseCohortId Course Cohort identifier
     * @return settings and statuses
     */
    @Transactional
    public SettingsWithStatuses load(UUID courseCohortId) {
        if (!defaultsExist(courseCohortId)) {
            // Serialize concurrent first accesses so the defaults are created once.
            cohortRepository.findByIdAndActiveTrueForUpdate(courseCohortId);
            createMissingDefaults(courseCohortId);
        }
        AttendanceSettings settings = settingsRepository.findByCourseCohortId(courseCohortId).orElseThrow();
        settings.fillMissingAlertRules();
        List<AttendanceStatus> statuses =
                statusRepository.findByCourseCohortIdOrderBySortOrderAscCreatedDatetimeAsc(courseCohortId);
        return new SettingsWithStatuses(settings, statuses);
    }

    private boolean defaultsExist(UUID courseCohortId) {
        return settingsRepository.findByCourseCohortId(courseCohortId).isPresent()
                && statusRepository.countByCourseCohortId(courseCohortId) > 0;
    }

    private void createMissingDefaults(UUID courseCohortId) {
        if (settingsRepository.findByCourseCohortId(courseCohortId).isEmpty()) {
            AttendanceSettings settings = new AttendanceSettings();
            settings.setCourseCohortId(courseCohortId);
            settings.fillMissingAlertRules();
            settings.markCreatedBy(currentUserProvider.getUserId());
            settingsRepository.save(settings);
        }
        if (statusRepository.countByCourseCohortId(courseCohortId) == 0) {
            statusRepository.save(systemStatus(courseCohortId, PRESENT_CODE, "Presente", "P",
                    AttendanceStatusColor.GREEN, BigDecimal.ONE, 0));
            statusRepository.save(systemStatus(courseCohortId, ABSENT_CODE, "Ausente", "A",
                    AttendanceStatusColor.RED, BigDecimal.ZERO, 1));
        }
    }

    private AttendanceStatus systemStatus(UUID courseCohortId, String code, String name, String letter,
                                          AttendanceStatusColor color, BigDecimal value, int order) {
        AttendanceStatus status = new AttendanceStatus();
        status.setCourseCohortId(courseCohortId);
        status.setCode(code);
        status.setName(name);
        status.setLetter(letter);
        status.setColor(color);
        status.setValue(value.setScale(VALUE_SCALE));
        status.setSystemDefined(true);
        status.setSortOrder(order);
        status.markCreatedBy(currentUserProvider.getUserId());
        return status;
    }

    private AttendanceStatus findStatus(UUID courseCohortId, UUID statusId) {
        return statusRepository.findByIdAndCourseCohortId(statusId, courseCohortId)
                .orElseThrow(() -> rule(HttpStatus.NOT_FOUND, "STATUS_NOT_FOUND", "Attendance status not found"));
    }

    private void requireSystemStatusIntact(StatusChange change) {
        if (Boolean.FALSE.equals(change.active())) {
            throw rule(HttpStatus.BAD_REQUEST, "SYSTEM_STATUS_PROTECTED",
                    "A system status cannot be deactivated");
        }
    }

    private String validName(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw rule(HttpStatus.BAD_REQUEST, "EMPTY_NAME", "The name cannot be empty");
        }
        if (trimmed.length() > AttendanceStatus.MAX_NAME_LENGTH) {
            throw rule(HttpStatus.BAD_REQUEST, "NAME_TOO_LONG",
                    "The name has at most " + AttendanceStatus.MAX_NAME_LENGTH + " characters");
        }
        return trimmed;
    }

    private String validLetter(String letter) {
        String normalized = letter == null ? "" : letter.trim().toUpperCase(Locale.ROOT);
        if (!LETTER_PATTERN.matcher(normalized).matches()) {
            throw rule(HttpStatus.BAD_REQUEST, "INVALID_LETTER", "The letter must be a single letter from A to Z");
        }
        return normalized;
    }

    private void requireLetterFree(String letter, UUID ownStatusId, List<AttendanceStatus> statuses,
                                   AttendanceSettings settings) {
        for (AttendanceStatus other : statuses) {
            if (other.isActive() && !other.getId().equals(ownStatusId) && other.getLetter().equals(letter)) {
                throw rule(HttpStatus.BAD_REQUEST, "DUPLICATE_LETTER",
                        "The letter " + letter + " is already used by " + other.getName());
            }
        }
        if (settings.getNextStudentKey().equalsIgnoreCase(letter)) {
            throw rule(HttpStatus.BAD_REQUEST, "LETTER_USED_AS_NEXT_KEY",
                    "The letter " + letter + " is the key that moves to the next student");
        }
    }

    private void validateNextKey(String key, List<AttendanceStatus> statuses) {
        if (key == null || key.isEmpty() || key.length() > AttendanceSettings.MAX_KEY_LENGTH) {
            throw rule(HttpStatus.BAD_REQUEST, "INVALID_NEXT_KEY", "The next student key is not valid");
        }
        if (RESERVED_KEYS.contains(key)) {
            throw rule(HttpStatus.BAD_REQUEST, "RESERVED_NEXT_KEY", "That key is reserved");
        }
        boolean usedByStatus = statuses.stream()
                .anyMatch(status -> status.isActive() && status.getLetter().equalsIgnoreCase(key));
        if (usedByStatus) {
            throw rule(HttpStatus.BAD_REQUEST, "NEXT_KEY_USED_BY_STATUS", "That key is used by a status");
        }
    }

    private void requireInRange(int value, int min, int max, String code, String message) {
        if (value < min || value > max) {
            throw rule(HttpStatus.BAD_REQUEST, code, message);
        }
    }

    private String uniqueCode(UUID courseCohortId, String name) {
        String slug = NON_CODE_CHARACTERS.matcher(
                java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
                        .replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT)).replaceAll("_").replaceAll("^_+|_+$", "");
        String base = slug.isEmpty() ? "STATUS" : slug;
        if (base.length() > AttendanceStatus.MAX_CODE_LENGTH - CODE_SUFFIX_ROOM) {
            base = base.substring(0, AttendanceStatus.MAX_CODE_LENGTH - CODE_SUFFIX_ROOM);
        }
        String code = base;
        int suffix = 2;
        while (statusRepository.existsByCourseCohortIdAndCode(courseCohortId, code)) {
            code = base + "_" + suffix++;
        }
        return code;
    }

    private AttendanceRuleException rule(HttpStatus status, String code, String message) {
        return new AttendanceRuleException(status, code, message);
    }
}
