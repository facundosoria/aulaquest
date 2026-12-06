package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentRosterNames;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentRosterNames.PersonName;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Writes the invitation report as CSV for the professor to download. The cells
 * come from the roster and from other services, so a cell a spreadsheet would
 * read as a formula is defused, and quotes and separators are escaped.
 */
@SuppressWarnings("PMD.CommentSize")
public final class InvitationReportCsv {

    /** Columns of the report. */
    public static final String HEADER =
            "institutional_email,first_name,last_name,status,reason,failed_at,send_attempts";

    /** First characters a spreadsheet reads as the start of a formula. */
    private static final List<Character> FORMULA_STARTS = List.of('=', '+', '-', '@', '\t', '\r');

    private InvitationReportCsv() {
    }

    /**
     * Builds the CSV of the given entries.
     * @param rows entries of the report
     * @param names names of the accounts behind the emails, by lowercase email; an entry
     *              without an account leaves its name cells empty
     * @return the header and one line per entry
     */
    public static String build(Collection<StudentRoster> rows, Map<String, PersonName> names) {
        StringBuilder csv = new StringBuilder(HEADER);
        for (StudentRoster row : rows) {
            PersonName name = row.getInstitutionalEmail() == null ? null
                    : names.get(StudentRosterNames.key(row.getInstitutionalEmail()));
            csv.append('\n')
                    .append(cell(row.getInstitutionalEmail())).append(',')
                    .append(cell(name == null ? null : name.firstName())).append(',')
                    .append(cell(name == null ? null : name.lastName())).append(',')
                    .append(cell(row.getInvitationStatus().name())).append(',')
                    .append(cell(row.getBounceReason())).append(',')
                    .append(cell(row.getBouncedAt() == null ? null : row.getBouncedAt().toString())).append(',')
                    .append(row.getSendAttempts());
        }
        return csv.toString();
    }

    private static String cell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String safe = FORMULA_STARTS.contains(value.charAt(0)) ? "'" + value : value;
        boolean needsQuotes = safe.contains(",") || safe.contains("\"") || safe.contains("\n")
                || safe.contains("\r");
        return needsQuotes ? "\"" + safe.replace("\"", "\"\"") + "\"" : safe;
    }
}
