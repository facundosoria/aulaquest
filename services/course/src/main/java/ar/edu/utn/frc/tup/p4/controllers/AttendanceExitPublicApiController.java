package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceExitPassOwnerDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceExitScannerSessionDto;
import ar.edu.utn.frc.tup.p4.dtos.PairAttendanceExitScannerRequestDto;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitRedemptionService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitRedemptionService.PassOwner;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitScannerService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitScannerService.PairedScanner;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitScannerService.ScannerContext;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.util.WebUtils;

import java.time.Duration;

/**
 * The phone that scans exit passes. It may have no session (an assistant's phone), so it
 * works with the HttpOnly credential cookie it receives when it scans the pairing code
 * the professor shows on their own screen.
 */
@SuppressWarnings("PMD.CommentSize")
@Controller
public class AttendanceExitPublicApiController implements AttendanceExitPublicApi {

    /** Cookie that holds the credential of the phone; it is never returned in a body or logged. */
    static final String SCANNER_COOKIE = "fu_xsc";

    /** Enabled phones. */
    private final AttendanceExitScannerService scannerService;

    /** Scans at the door. */
    private final AttendanceExitRedemptionService redemptionService;

    /** Current request, to read the credential cookie. */
    private final HttpServletRequest request;

    /** Path the cookie is sent to: the anonymous attendance endpoints only. */
    private final String cookiePath;

    /** Whether the cookie is Secure; only a plain http development setup turns it off. */
    private final boolean cookieSecure;

    /** How long a phone keeps its credential. */
    private final Duration cookieLifetime;

    /**
     * Creates the controller.
     *
     * @param scanners enabled phones
     * @param redemptions scans at the door
     * @param servletRequest current request
     * @param publicPath base path of the anonymous course API
     * @param secure whether the cookie is Secure
     * @param lifetimeHours hours a phone keeps its credential
     */
    public AttendanceExitPublicApiController(AttendanceExitScannerService scanners,
                                             AttendanceExitRedemptionService redemptions,
                                             HttpServletRequest servletRequest,
                                             @Value("${app.api.public-path:/api/course/public}") String publicPath,
                                             @Value("${attendance.ticket.cookie-secure:true}") boolean secure,
                                             @Value("${attendance.exit.scanner-cookie-hours:12}") long lifetimeHours) {
        this.scannerService = scanners;
        this.redemptionService = redemptions;
        this.request = servletRequest;
        this.cookiePath = publicPath + "/attendance";
        this.cookieSecure = secure;
        this.cookieLifetime = Duration.ofHours(lifetimeHours);
    }

    /** {@inheritDoc} Enables this phone with the code the professor showed on screen. */
    @Override
    public ResponseEntity<AttendanceExitScannerSessionDto> pairAttendanceExitScanner(
            PairAttendanceExitScannerRequestDto body) {
        PairedScanner paired = scannerService.pair(body.getClassId(), body.getCode());
        ResponseCookie cookie = ResponseCookie.from(SCANNER_COOKIE, paired.credential())
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Strict")
                .path(cookiePath)
                .maxAge(cookieLifetime)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(toDto(paired.context()));
    }

    /** {@inheritDoc} The class this phone scans for. */
    @Override
    public ResponseEntity<AttendanceExitScannerSessionDto> getAttendanceExitScanner() {
        return ResponseEntity.ok(toDto(scannerService.resolve(credential())));
    }

    /** {@inheritDoc} Who owns a scanned pass. */
    @Override
    public ResponseEntity<AttendanceExitPassOwnerDto> getAttendanceExitPassOwner(String pass) {
        return ResponseEntity.ok(toDto(redemptionService.inspect(credential(), pass)));
    }

    /** {@inheritDoc} Sets the owner of a scanned pass present. */
    @Override
    public ResponseEntity<AttendanceExitPassOwnerDto> redeemAttendanceExitPass(String pass) {
        return ResponseEntity.ok(toDto(redemptionService.redeem(credential(), pass)));
    }

    private String credential() {
        Cookie cookie = WebUtils.getCookie(request, SCANNER_COOKIE);
        return cookie == null ? null : cookie.getValue();
    }

    private AttendanceExitScannerSessionDto toDto(ScannerContext context) {
        return new AttendanceExitScannerSessionDto()
                .classId(context.session().getId())
                .classDate(context.session().getClassDate())
                .label(context.session().getLabel())
                .classStatus(AttendanceClassStatusDto.valueOf(context.session().getStatus().name()))
                .number(context.scanner().getNumber());
    }

    private AttendanceExitPassOwnerDto toDto(PassOwner owner) {
        return new AttendanceExitPassOwnerDto()
                .studentId(owner.card().studentId())
                .fullName(owner.card().fullName())
                .studentNumber(owner.card().studentNumber())
                .avatarUrl(owner.card().avatarUrl())
                .registered(owner.registered());
    }
}
