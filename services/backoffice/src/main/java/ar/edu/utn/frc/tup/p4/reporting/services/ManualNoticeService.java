package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.notices.ManualNoticeResultDto;

import java.util.UUID;

/**
 * Sends a manual pedagogical notice to one student idempotently (S3-31).
 */
public interface ManualNoticeService {

    /**
     * Emits a notice; key collision returns stored notice.
     * @param request student, course and reason
     * @param idempotencyKey client key for idempotency
     * @param actorId user who requests the notice
     * @param organizationId organization of the course, carried by the notice
     * @return stored notice with replayed flag
     */
    ManualNoticeResultDto notify(ManualNoticeRequestDto request, String idempotencyKey, String actorId,
                                 UUID organizationId);
}
