package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportSearchTerm;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Free-text search of the moderation history, the way the front shows it: the
 * moderator name, the action and the role in the words of the table, the target
 * type, the reason, and the date as printed ({@link ReportSearchTerm}).
 */
final class ModerationAuditSearch {

    /** Words the audit table shows for each action code. */
    private static final Map<String, String> ACTION_WORDS = Map.ofEntries(
            Map.entry(ModerationAuditLogEntity.ACTION_HIDE_CONTENT, "ocultar contenido"),
            Map.entry(ModerationAuditLogEntity.ACTION_RESTORE_CONTENT, "restaurar contenido"),
            Map.entry(ModerationAuditLogEntity.ACTION_CLOSE_POST, "cerrar pregunta"),
            Map.entry(ModerationAuditLogEntity.ACTION_REOPEN_POST, "reabrir pregunta"),
            Map.entry(ModerationAuditLogEntity.ACTION_LOCK_POST, "bloquear"),
            Map.entry(ModerationAuditLogEntity.ACTION_UNLOCK_POST, "desbloquear"),
            Map.entry(ModerationAuditLogEntity.ACTION_MARK_DUPLICATE, "marcar como duplicada"),
            Map.entry(ModerationAuditLogEntity.ACTION_FEATURE_POST, "destacar"),
            Map.entry(ModerationAuditLogEntity.ACTION_EDIT_TITLE, "editar titulo título"),
            Map.entry(ModerationAuditLogEntity.ACTION_EDIT_BODY, "editar contenido"),
            Map.entry(ModerationAuditLogEntity.ACTION_EDIT_TAGS, "editar etiquetas"),
            Map.entry(ModerationAuditLogEntity.ACTION_ARCHIVE_COMMUNITY, "archivar comunidad"),
            Map.entry(ModerationAuditLogEntity.ACTION_REACTIVATE_COMMUNITY, "reactivar comunidad"),
            Map.entry(ModerationAuditLogEntity.ACTION_REPROVISION_COMMUNITY, "reprovisionar comunidad"));

    /** Words the audit table shows for each platform role. */
    private static final Map<String, String> ROLE_WORDS = Map.of(
            "STUDENT", "alumno",
            "PROFESSOR", "docente",
            "PROFESSOR_READ_ONLY", "docente solo lectura",
            "GESTOR", "gestor",
            "ADMIN", "administrador");

    private ModerationAuditSearch() {
    }

    /**
     * Tells whether an entry matches the term.
     *
     * @param entry stored audit entry
     * @param moderatorName resolved name of its moderator
     * @param term parsed search term, not empty
     * @return true when the term is part of the date or of a shown field
     */
    static boolean matches(final ModerationAuditLogEntity entry, final String moderatorName,
                           final ReportSearchTerm term) {
        return term.matchesInstant(entry.getCreatedAt())
                || Stream.of(moderatorName, entry.getAction(), ACTION_WORDS.get(entry.getAction()),
                                entry.getModeratorSystemRole(), ROLE_WORDS.get(entry.getModeratorSystemRole()),
                                entry.isCohortModeratorDelegation() ? "moderador alumno" : null,
                                entry.getTargetType(), entry.getReason())
                        .filter(Objects::nonNull)
                        .anyMatch(field -> field.toLowerCase(Locale.ROOT).contains(term.needle()));
    }
}
