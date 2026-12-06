package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.accounting.AccountingEquipSummaryDto;

import java.util.Optional;

/**
 * Client reading a student's lives from Accounting (Tema 08) through the
 * Gateway, with a service token (US-6268 T01). Used before a life purchase
 * creates its hold, so a student at the life cap (PAR-12) is never charged
 * for lives Accounting would not credit.
 */
public interface AccountingEquipSummaryClient {

    /**
     * Reads the student's equip summary in the course cohort.
     *
     * @param courseId course cohort identifier, the same one the hold uses
     * @param studentId identifier of the student
     * @return the summary, or empty when Accounting has no account for the
     *     student in that course (HTTP 404)
     * @throws ar.edu.utn.frc.tup.p4.exceptions.AccountingServiceUnavailableException
     *         when Accounting cannot answer (timeout, 5xx or any other error)
     */
    Optional<AccountingEquipSummaryDto> getEquipSummary(String courseId, String studentId);
}
