package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantFocusDto;
import org.springframework.data.domain.Page;

/**
 * One page of the participants list and, when a user was asked for, where that user is.
 *
 * @param page participants of the page, with the real totals
 * @param focus position of the asked user, or null when no user was asked for
 */
@SuppressWarnings("PMD.CommentSize")
public record CohortParticipantsPage(Page<CohortParticipantDto> page, CohortParticipantFocusDto focus) {
}
