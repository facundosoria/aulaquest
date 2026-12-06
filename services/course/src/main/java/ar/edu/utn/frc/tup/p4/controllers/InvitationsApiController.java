package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.InvitationReportDto;
import ar.edu.utn.frc.tup.p4.dtos.InvitationStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.InvitationSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.ResendInvitationsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.ResendInvitationsResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.SendInvitationsResponseDto;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationPanelService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Implementation of the generated Invitations API contract: the panel the
 * professor uses to follow the invitations of a Course Cohort.
 */
@Controller
public class InvitationsApiController implements InvitationsApi {

    /** Catalogue permission course.invitations.read. */
    private static final String INVITATIONS_READ = "course.invitations.read";
    /** Catalogue permission course.invitations.write. */
    private static final String INVITATIONS_WRITE = "course.invitations.write";
    /** Legacy administrator role. */
    private static final String ROLE_ADMIN = "ADMIN";
    /** Legacy manager role. */
    private static final String ROLE_GESTOR = "GESTOR";
    /** Legacy professor role. */
    private static final String ROLE_PROFESSOR = "PROFESSOR";

    /** Report download content type. */
    private static final MediaType TEXT_CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    /** Report file name pattern. */
    private static final String REPORT_FILE_NAME_PATTERN = "attachment; filename=\"invitation-report-%s.csv\"";

    /** Business rules of the panel, answered as response DTOs. */
    private final InvitationPanelService panelService;

    /**
     * Creates the controller.
     * @param panel business rules of the panel
     */
    public InvitationsApiController(InvitationPanelService panel) {
        this.panelService = panel;
    }

    /** This implementation delegates the counters to the service layer. */
    @Override
    @RequirePermission(value = INVITATIONS_READ, legacyRoles = {ROLE_GESTOR, ROLE_PROFESSOR, ROLE_ADMIN})
    public ResponseEntity<InvitationSummaryDto> getInvitationSummary(UUID courseCohortId) {
        return ResponseEntity.ok(panelService.summary(courseCohortId));
    }

    /** This implementation delegates the report to the service layer. */
    @Override
    @RequirePermission(value = INVITATIONS_READ, legacyRoles = {ROLE_GESTOR, ROLE_PROFESSOR, ROLE_ADMIN})
    public ResponseEntity<InvitationReportDto> getInvitationReport(
            UUID courseCohortId, List<InvitationStatusDto> status) {
        return ResponseEntity.ok(panelService.report(courseCohortId, status));
    }

    /** This implementation delegates the report export to the service layer. */
    @Override
    @RequirePermission(value = INVITATIONS_READ, legacyRoles = {ROLE_GESTOR, ROLE_PROFESSOR, ROLE_ADMIN})
    public ResponseEntity<String> downloadInvitationReport(UUID courseCohortId, List<InvitationStatusDto> status) {
        String csv = panelService.reportCsv(courseCohortId, status);
        return ResponseEntity.ok()
                .contentType(TEXT_CSV_UTF8)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        String.format(Locale.ROOT, REPORT_FILE_NAME_PATTERN, courseCohortId))
                .body(csv);
    }

    /** This implementation delegates the bulk invitation to the service layer. */
    @Override
    @RequirePermission(value = INVITATIONS_WRITE, legacyRoles = {ROLE_GESTOR, ROLE_PROFESSOR})
    public ResponseEntity<SendInvitationsResponseDto> sendPendingInvitations(UUID courseCohortId) {
        return ResponseEntity.ok(new SendInvitationsResponseDto().invited(panelService.sendPending(courseCohortId)));
    }

    /** This implementation delegates the new invitations to the service layer. */
    @Override
    @RequirePermission(value = INVITATIONS_WRITE, legacyRoles = {ROLE_GESTOR, ROLE_PROFESSOR})
    public ResponseEntity<ResendInvitationsResponseDto> resendInvitations(
            UUID courseCohortId, ResendInvitationsRequestDto resendInvitationsRequestDto) {
        return ResponseEntity.ok(panelService.resend(courseCohortId, resendInvitationsRequestDto.getRosterEntryIds()));
    }
}
