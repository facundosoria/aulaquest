package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.AbsenceThresholdTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertLevelDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertRuleDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceAlertTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceEntryModeDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceHistoryResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceHistoryStudentDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceHistorySummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceLiveDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceLiveRecordDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceMethodDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceMyHistoryDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceQrTokenDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceRosterStudentDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceSettingsResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceStatusColorDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.NetworkZoneDto;
import ar.edu.utn.frc.tup.p4.entities.AbsenceThresholdType;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlert;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertLevel;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertRule;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertType;
import ar.edu.utn.frc.tup.p4.entities.NetworkZone;
import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceEntryMode;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatusColor;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceClassService.ClassDetail;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceAlertService.VisibleAlert;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceQrClassService.Live;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceQrClassService.QrToken;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.History;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.MyHistory;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.StudentHistory;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsWithStatuses;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Converts the attendance entities and results into the HTTP DTOs. */
@SuppressWarnings({"PMD.ReturnEmptyCollectionRatherThanNull", "PMD.AvoidInstantiatingObjectsInLoops"})
@Component
@NoArgsConstructor
public class AttendanceMapper {

    /**
     * Maps the settings together with its statuses.
     *
     * @param data settings and statuses
     * @return response DTO
     */
    public AttendanceSettingsResponseDto toSettingsDto(SettingsWithStatuses data) {
        AttendanceSettings settings = data.settings();
        return new AttendanceSettingsResponseDto()
                .entryMode(AttendanceEntryModeDto.valueOf(settings.getEntryMode().name()))
                .nextStudentKey(settings.getNextStudentKey())
                .alertHighVisible(settings.isAlertHighVisible())
                .alertMediumVisible(settings.isAlertMediumVisible())
                .alertLowVisible(settings.isAlertLowVisible())
                .absenceThresholdType(AbsenceThresholdTypeDto.valueOf(settings.getAbsenceThresholdType().name()))
                .absenceThresholdCount(settings.getAbsenceThresholdCount())
                .absenceThresholdPercent(settings.getAbsenceThresholdPercent())
                .qrStepSeconds(settings.getQrStepSeconds())
                .alertRules(settings.getAlertRules().entrySet().stream()
                        .map(entry -> new AttendanceAlertRuleDto()
                                .type(AttendanceAlertTypeDto.valueOf(entry.getKey().name()))
                                .level(AttendanceAlertLevelDto.valueOf(entry.getValue().getLevel().name()))
                                .visible(entry.getValue().isVisible()))
                        .toList())
                .statuses(data.statuses().stream().map(this::toDto).toList());
    }

    /**
     * Maps one status.
     *
     * @param status status entity
     * @return status DTO
     */
    public AttendanceStatusDto toDto(AttendanceStatus status) {
        return new AttendanceStatusDto()
                .id(status.getId())
                .code(status.getCode())
                .name(status.getName())
                .letter(status.getLetter())
                .color(AttendanceStatusColorDto.valueOf(status.getColor().name()))
                .value(status.getValue())
                .systemDefined(status.isSystemDefined())
                .active(status.isActive())
                .sortOrder(status.getSortOrder());
    }

    /**
     * Maps one class.
     *
     * @param session class entity
     * @return class DTO
     */
    public AttendanceClassDto toDto(ClassSession session) {
        return new AttendanceClassDto()
                .id(session.getId())
                .courseCohortId(session.getCourseCohortId())
                .classDate(session.getClassDate())
                .label(session.getLabel())
                .method(AttendanceMethodDto.valueOf(session.getMethod().name()))
                .status(AttendanceClassStatusDto.valueOf(session.getStatus().name()));
    }

    /**
     * Maps a page of classes to a paginated class response DTO.
     *
     * @param page the page of classes
     * @return the mapped paginated class response
     */
    public AttendanceClassPageResponseDto mapToAttendanceClassPageResponse(Page<ClassSession> page) {
        if (page == null) {
            return new AttendanceClassPageResponseDto()
                    .content(List.of())
                    .page(0)
                    .size(0)
                    .totalElements(0L)
                    .totalPages(0);
        }
        return new AttendanceClassPageResponseDto()
                .content(page.getContent().stream().map(this::toDto).toList())
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages());
    }

    /**
     * Maps a class with its roster.
     *
     * @param detail class and roster
     * @return detail DTO
     */
    public AttendanceClassDetailDto toDto(ClassDetail detail) {
        ClassSession session = detail.session();
        return new AttendanceClassDetailDto()
                .id(session.getId())
                .courseCohortId(session.getCourseCohortId())
                .classDate(session.getClassDate())
                .label(session.getLabel())
                .method(AttendanceMethodDto.valueOf(session.getMethod().name()))
                .status(AttendanceClassStatusDto.valueOf(session.getStatus().name()))
                .students(detail.students().stream()
                        .map(marked -> new AttendanceRosterStudentDto()
                                .studentId(marked.student().studentId())
                                .fullName(marked.student().fullName())
                                .email(marked.student().email())
                                .studentNumber(marked.student().studentNumber())
                                .statusId(marked.statusId())
                                .tagIds(new ArrayList<>(marked.tagIds()))
                                .observation(marked.observation()))
                        .toList());
    }

    /**
     * Maps the history of a cohort.
     *
     * @param history matrix, metrics and summary
     * @return history DTO
     */
    public AttendanceHistoryResponseDto toDto(History history) {
        List<AttendanceClassDto> classes = history.classes().stream().map(this::toDto).toList();
        return new AttendanceHistoryResponseDto()
                .classes(classes)
                .students(history.students().stream().map(this::toDto).toList())
                .summary(new AttendanceHistorySummaryDto()
                        .classesGiven(history.classesGiven())
                        .averageAttendancePercent(history.averageAttendancePercent())
                        .flaggedCount(history.flaggedCount()));
    }

    /**
     * Maps the history of one student.
     *
     * @param history classes, statuses and the student's own marks
     * @return history DTO
     */
    public AttendanceMyHistoryDto toDto(MyHistory history) {
        Map<String, UUID> statusByClass = new HashMap<>();
        history.statusByClass().forEach((classId, statusId) -> statusByClass.put(classId.toString(), statusId));
        return new AttendanceMyHistoryDto()
                .classes(history.classes().stream().map(this::toDto).toList())
                .statuses(history.statuses().stream().map(this::toDto).toList())
                .statusByClass(statusByClass)
                .tagsByClass(tagsByClass(history.tagsByClass()))
                .observationByClass(observationByClass(history.observationByClass()))
                .classesGiven(history.classesGiven())
                .flagged(history.metrics().flagged())
                .observation(history.observation())
                .absences(history.metrics().absences())
                .attendancePercent(history.metrics().attendancePercent());
    }

    private Map<String, List<UUID>> tagsByClass(Map<UUID, Set<UUID>> tags) {
        Map<String, List<UUID>> result = new HashMap<>();
        tags.forEach((classId, ids) -> result.put(classId.toString(), new ArrayList<>(ids)));
        return result;
    }

    private Map<String, String> observationByClass(Map<UUID, String> observations) {
        Map<String, String> result = new HashMap<>();
        observations.forEach((classId, text) -> result.put(classId.toString(), text));
        return result;
    }

    private AttendanceHistoryStudentDto toDto(StudentHistory row) {
        Map<String, UUID> statusByClass = new HashMap<>();
        row.statusByClass().forEach((classId, statusId) -> statusByClass.put(classId.toString(), statusId));
        return new AttendanceHistoryStudentDto()
                .studentId(row.student().studentId())
                .fullName(row.student().fullName())
                .email(row.student().email())
                .studentNumber(row.student().studentNumber())
                .statusByClass(statusByClass)
                .tagsByClass(tagsByClass(row.tagsByClass()))
                .observationByClass(observationByClass(row.observationByClass()))
                .absences(row.metrics().absences())
                .attendancePercent(row.metrics().attendancePercent())
                .flagged(row.metrics().flagged())
                .observation(row.observation());
    }

    /**
     * Maps the live state of a QR class.
     *
     * @param live counters, records and alerts
     * @return live DTO
     */
    public AttendanceLiveDto toDto(Live live) {
        return new AttendanceLiveDto()
                .present(live.present())
                .total((int) live.total())
                .classStatus(AttendanceClassStatusDto.valueOf(live.classStatus().name()))
                .records(live.records().stream()
                        .map(record -> new AttendanceLiveRecordDto()
                                .studentId(record.getStudentId())
                                .statusId(record.getStatusId()))
                        .toList())
                .alerts(live.alerts().stream().map(this::toDto).toList())
                .hiddenAlertsCount(live.hiddenAlertsCount());
    }

    /**
     * Maps a QR token.
     *
     * @param token token and time to live
     * @return token DTO
     */
    public AttendanceQrTokenDto toDto(QrToken token) {
        return new AttendanceQrTokenDto().token(token.token()).expiresInSeconds(token.expiresInSeconds());
    }

    private AttendanceAlertDto toDto(VisibleAlert visible) {
        AttendanceAlert alert = visible.alert();
        return new AttendanceAlertDto()
                .id(alert.getId())
                .type(AttendanceAlertTypeDto.valueOf(alert.getType().name()))
                .level(AttendanceAlertLevelDto.valueOf(visible.level().name()))
                .networkZone(NetworkZoneDto.valueOf(alert.getNetworkZone().name()))
                .studentId(alert.getStudentId())
                .relatedStudentId(alert.getRelatedStudentId())
                .createdDatetime(alert.getCreatedDatetime().atZone(ZoneId.systemDefault()).toOffsetDateTime());
    }

    /**
     * Reads an alert level DTO.
     *
     * @param dto level DTO
     * @return entity enum, null when absent
     */
    public AttendanceAlertLevel toEntity(AttendanceAlertLevelDto dto) {
        return dto == null ? null : AttendanceAlertLevel.valueOf(dto.name());
    }

    /**
     * Reads the alert rules of a settings update.
     *
     * @param dtos rule DTOs, null when the request does not change them
     * @return rules by alert type, null when absent
     */
    public Map<AttendanceAlertType, AttendanceAlertRule> toEntity(List<AttendanceAlertRuleDto> dtos) {
        if (dtos == null) {
            return null;
        }
        Map<AttendanceAlertType, AttendanceAlertRule> rules = new EnumMap<>(AttendanceAlertType.class);
        for (AttendanceAlertRuleDto dto : dtos) {
            rules.put(AttendanceAlertType.valueOf(dto.getType().name()),
                    new AttendanceAlertRule(AttendanceAlertLevel.valueOf(dto.getLevel().name()),
                            Boolean.TRUE.equals(dto.getVisible())));
        }
        return rules;
    }

    /**
     * Reads a network zone DTO.
     *
     * @param dto zone DTO
     * @return entity enum, null when absent
     */
    public NetworkZone toEntity(NetworkZoneDto dto) {
        return dto == null ? null : NetworkZone.valueOf(dto.name());
    }

    /**
     * Reads an entry mode DTO.
     *
     * @param dto entry mode DTO
     * @return entity enum
     */
    public AttendanceEntryMode toEntity(AttendanceEntryModeDto dto) {
        return AttendanceEntryMode.valueOf(dto.name());
    }

    /**
     * Reads a threshold type DTO.
     *
     * @param dto threshold type DTO
     * @return entity enum
     */
    public AbsenceThresholdType toEntity(AbsenceThresholdTypeDto dto) {
        return AbsenceThresholdType.valueOf(dto.name());
    }

    /**
     * Reads a method DTO.
     *
     * @param dto method DTO
     * @return entity enum
     */
    public AttendanceMethod toEntity(AttendanceMethodDto dto) {
        return AttendanceMethod.valueOf(dto.name());
    }

    /**
     * Reads a color DTO.
     *
     * @param dto color DTO
     * @return entity enum, null when absent
     */
    public AttendanceStatusColor toEntity(AttendanceStatusColorDto dto) {
        return dto == null ? null : AttendanceStatusColor.valueOf(dto.name());
    }

    /**
     * Reads a class status DTO.
     *
     * @param dto class status DTO
     * @return entity enum
     */
    public AttendanceClassStatus toEntity(AttendanceClassStatusDto dto) {
        return AttendanceClassStatus.valueOf(dto.name());
    }
}
