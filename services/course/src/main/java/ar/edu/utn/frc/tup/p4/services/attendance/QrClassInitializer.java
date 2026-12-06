package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.services.attendance.network.ClientIpResolver;
import org.springframework.stereotype.Component;

/** Gives a new QR class its secret and the network baseline of the professor. */
@Component
public class QrClassInitializer {

    /** Makes the secrets. */
    private final QrTokenService tokenService;

    /** Reads the address of the professor. */
    private final ClientIpResolver ipResolver;

    /**
     * Creates the initializer.
     *
     * @param tokens QR token service
     * @param resolver client address resolver
     */
    public QrClassInitializer(QrTokenService tokens, ClientIpResolver resolver) {
        this.tokenService = tokens;
        this.ipResolver = resolver;
    }

    /**
     * Prepares a QR class before it is saved.
     *
     * @param session class being created
     */
    public void prepare(ClassSession session) {
        session.setQrSecret(tokenService.newSecret());
        session.setTeacherIp(ipResolver.resolveCurrent().orElse(null));
    }
}
