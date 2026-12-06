package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceExitScanner;
import ar.edu.utn.frc.tup.p4.entities.AttendanceExitScannerStatus;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceExitScannerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Phones enabled to scan the exit passes of a class. Only a professor of the cohort
 * enables one: they show a single-use code on their own screen, and the phone that scans
 * it receives a credential. The professor can enable as many phones as needed (their
 * assistants) and remove any of them.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class AttendanceExitScannerService {

    /** Random bytes in a pairing code: 128 bits, written as 32 hexadecimal characters. */
    private static final int CODE_BYTES = 16;

    /** Random bytes in a phone credential: 256 bits. */
    private static final int CREDENTIAL_BYTES = 32;

    /** Tries to number a new phone when another professor enables one at the same moment. */
    private static final int NUMBER_ATTEMPTS = 3;

    /** Classes persistence. */
    private final ClassSessionRepository classRepository;

    /** Phones persistence. */
    private final AttendanceExitScannerRepository scannerRepository;

    /** Authorization of the module. */
    private final AttendanceAccessService accessService;

    /** Keeps the insert of a phone apart, so a numbering clash can be retried. */
    private final TransactionTemplate transactions;

    /** Tells the current instant. */
    private final Clock clock;

    /** Seconds a pairing code can be scanned. */
    private final int pairingSeconds;

    /**
     * A phone the professor is enabling, with the code to show on screen.
     *
     * @param scanner the phone
     * @param pairingCode single-use code; it is never stored and never returned again
     * @param expiresInSeconds seconds the code can be scanned
     */
    public record NewScanner(AttendanceExitScanner scanner, String pairingCode, int expiresInSeconds) {
    }

    /**
     * A phone and its state.
     *
     * @param scanner the phone
     * @param status removed, enabled, waiting for its code to be scanned, or expired unused
     */
    public record ScannerState(AttendanceExitScanner scanner, AttendanceExitScannerStatus status) {
    }

    /**
     * An enabled phone and the class it scans for.
     *
     * @param scanner the phone
     * @param session the class
     */
    public record ScannerContext(AttendanceExitScanner scanner, ClassSession session) {
    }

    /**
     * A phone that has just been enabled, with the credential it must keep.
     *
     * @param context the phone and its class
     * @param credential secret the phone sends back; it is never stored
     */
    public record PairedScanner(ScannerContext context, String credential) {
    }

    /**
     * Creates the service.
     *
     * @param classes classes persistence
     * @param scanners phones persistence
     * @param access authorization of the module
     * @param transactionTemplate keeps the insert of a phone apart
     * @param attendanceClock tells the current instant
     * @param codeSeconds seconds a pairing code can be scanned
     */
    public AttendanceExitScannerService(ClassSessionRepository classes, AttendanceExitScannerRepository scanners,
                                        AttendanceAccessService access, TransactionTemplate transactionTemplate,
                                        Clock attendanceClock,
                                        @Value("${attendance.exit.pairing-seconds:120}") int codeSeconds) {
        this.classRepository = classes;
        this.scannerRepository = scanners;
        this.accessService = access;
        this.transactions = transactionTemplate;
        this.clock = attendanceClock;
        this.pairingSeconds = codeSeconds;
    }

    /**
     * Prepares a new phone of an open exit class and returns its single-use code.
     *
     * @param classId exit class
     * @return the phone and the code to show on the screen of the professor
     */
    public NewScanner enable(UUID classId) {
        ClassSession session = accessService.loadForWrite(classId);
        AttendanceExitRules.requireExitClass(session);
        AttendanceExitRules.requireOpen(session);
        UUID professorId = accessService.currentUserId();
        DataIntegrityViolationException lastClash = null;
        for (int attempt = 0; attempt < NUMBER_ATTEMPTS; attempt++) {
            try {
                return transactions.execute(status -> insert(session, professorId));
            } catch (DataIntegrityViolationException clash) {
                lastClash = clash;
            }
        }
        throw lastClash;
    }

    /**
     * Phones of an exit class, in the order they were enabled.
     *
     * @param classId exit class
     * @return each phone with its state
     */
    @Transactional(readOnly = true)
    public List<ScannerState> list(UUID classId) {
        ClassSession session = accessService.loadForWrite(classId);
        AttendanceExitRules.requireExitClass(session);
        LocalDateTime now = now();
        return scannerRepository.findByClassSessionIdOrderByNumberAsc(classId).stream()
                .map(scanner -> new ScannerState(scanner, scanner.statusAt(now)))
                .toList();
    }

    /**
     * Removes a phone: it can no longer scan passes and its pending code stops working.
     *
     * @param classId exit class
     * @param scannerId phone to remove
     */
    @Transactional
    public void revoke(UUID classId, UUID scannerId) {
        ClassSession session = accessService.loadForWrite(classId);
        AttendanceExitRules.requireExitClass(session);
        AttendanceExitScanner scanner = scannerRepository.findById(scannerId)
                .filter(found -> found.getClassSessionId().equals(classId))
                .orElseThrow(() -> new AttendanceRuleException(HttpStatus.NOT_FOUND, "SCANNER_NOT_FOUND",
                        "This phone is not enabled for this class"));
        scanner.revoke(accessService.currentUserId(), now());
        scannerRepository.save(scanner);
    }

    /**
     * Enables the phone that scanned a pairing code. Each code enables one phone only.
     *
     * @param classId class in the code
     * @param code code shown on the screen of the professor
     * @return the phone, its class and the credential it must keep
     */
    @Transactional
    public PairedScanner pair(UUID classId, String code) {
        LocalDateTime now = now();
        AttendanceExitScanner scanner = scannerRepository.findByPairingCodeHash(AttendanceExitRules.sha256(code))
                .filter(found -> found.getClassSessionId().equals(classId) && found.canPair(now))
                .orElseThrow(AttendanceExitScannerService::pairingInvalid);
        ClassSession session = activeExitClass(classId);
        AttendanceExitRules.requireOpen(session);
        String credential = AttendanceExitRules.randomCookieValue(CREDENTIAL_BYTES);
        if (scannerRepository.pair(scanner.getId(), AttendanceExitRules.sha256(credential), now) == 0) {
            throw pairingInvalid();
        }
        AttendanceExitScanner paired = scannerRepository.findById(scanner.getId()).orElseThrow();
        return new PairedScanner(new ScannerContext(paired, session), credential);
    }

    /**
     * The enabled phone a credential belongs to.
     *
     * @param credential value the phone sent, null when it sent none
     * @return the phone and its class
     */
    @Transactional(readOnly = true)
    public ScannerContext resolve(String credential) {
        if (credential == null || credential.isBlank()) {
            throw notEnabled();
        }
        AttendanceExitScanner scanner = scannerRepository.findByCredentialHash(AttendanceExitRules.sha256(credential))
                .filter(found -> !found.isRevoked())
                .orElseThrow(AttendanceExitScannerService::notEnabled);
        ClassSession session = classRepository.findById(scanner.getClassSessionId())
                .filter(ClassSession::isActive)
                .orElseThrow(AttendanceExitScannerService::notEnabled);
        return new ScannerContext(scanner, session);
    }

    /**
     * Records that a phone scanned a pass.
     *
     * @param scanner the phone
     */
    public void markUsed(AttendanceExitScanner scanner) {
        scanner.setLastUsedAt(now());
        scannerRepository.save(scanner);
    }

    private NewScanner insert(ClassSession session, UUID professorId) {
        String code = AttendanceExitRules.randomHex(CODE_BYTES);
        AttendanceExitScanner scanner = new AttendanceExitScanner();
        scanner.setClassSessionId(session.getId());
        scanner.setNumber((int) scannerRepository.countByClassSessionId(session.getId()) + 1);
        scanner.setPairingCodeHash(AttendanceExitRules.sha256(code));
        scanner.setPairingExpiresAt(now().plusSeconds(pairingSeconds));
        scanner.markCreatedBy(professorId);
        return new NewScanner(scannerRepository.saveAndFlush(scanner), code, pairingSeconds);
    }

    private ClassSession activeExitClass(UUID classId) {
        ClassSession session = classRepository.findById(classId)
                .filter(ClassSession::isActive)
                .orElseThrow(AttendanceExitScannerService::pairingInvalid);
        AttendanceExitRules.requireExitClass(session);
        return session;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private static AttendanceRuleException pairingInvalid() {
        return new AttendanceRuleException(HttpStatus.BAD_REQUEST, "PAIRING_CODE_INVALID",
                "This code expired or was already used; ask the professor for a new one");
    }

    private static AttendanceRuleException notEnabled() {
        return new AttendanceRuleException(HttpStatus.FORBIDDEN, "SCANNER_NOT_ENABLED",
                "This phone is not enabled to scan exit passes");
    }
}
