package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.ClaimAttendanceRequestDto;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceStudentService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceTicketService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

import java.time.Duration;

/**
 * Anonymous entry of the QR flow: the scan. It only checks the code and hands out the ticket
 * cookie; it never registers attendance.
 */
@SuppressWarnings("PMD.CommentSize")
@Controller
public class AttendancePublicApiController implements AttendancePublicApi {

    /** Student side of the QR flow. */
    private final AttendanceStudentService studentService;

    /** Knows how long a ticket lives. */
    private final AttendanceTicketService ticketService;

    /** Path the ticket cookie is sent to: the whole course API, so claim and confirm both see it. */
    private final String cookiePath;

    /** Whether the cookie is Secure; only a plain http development setup turns it off. */
    private final boolean cookieSecure;

    /**
     * Creates the controller.
     *
     * @param students student side of the QR flow
     * @param tickets ticket service
     * @param path base path of the course API
     * @param secure whether the cookie is Secure
     */
    public AttendancePublicApiController(AttendanceStudentService students, AttendanceTicketService tickets,
                                         @Value("${app.api.private-path:/api/course}") String path,
                                         @Value("${attendance.ticket.cookie-secure:true}") boolean secure) {
        this.studentService = students;
        this.ticketService = tickets;
        this.cookiePath = path;
        this.cookieSecure = secure;
    }

    /** {@inheritDoc} Validates the scanned code and sets the ticket cookie. */
    @Override
    public ResponseEntity<Void> claimAttendance(ClaimAttendanceRequestDto request) {
        String ticket = studentService.claim(request.getClassId(), request.getToken());
        ResponseCookie cookie = ResponseCookie.from(AttendanceTicketService.COOKIE_NAME, ticket)
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Strict")
                .path(cookiePath)
                .maxAge(Duration.ofSeconds(ticketService.ttlSeconds()))
                .build();
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie.toString()).build();
    }
}
