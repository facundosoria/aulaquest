package ar.edu.utn.frc.tup.p4.services.attendance.network;

import ar.edu.utn.frc.tup.p4.entities.NetworkZone;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Arrays;

/**
 * Tells whether two addresses belong to the same network. IPv4 addresses must
 * be equal and IPv6 addresses must share the /64 prefix, since a device rotates
 * the lower 64 bits.
 *
 * <p>Extension point: a CIDR range per classroom would replace
 * {@link #sameNetwork(String, String)}; it is deliberately not built yet.
 */
@SuppressWarnings("PMD.CommentSize")
public final class NetworkZoneClassifier {

    /** Bytes of an IPv6 /64 prefix. */
    private static final int IPV6_PREFIX_BYTES = 8;

    private NetworkZoneClassifier() {
        // Static helpers only.
    }

    /**
     * Zone of a student address against the address the professor opened the class from.
     *
     * @param baselineIp address of the professor, may be null
     * @param studentIp address of the student, may be null
     * @return CAMPUS when both are on the same network, EXTERNAL when they differ, UNKNOWN when
     *         one of them is not known
     */
    public static NetworkZone classify(String baselineIp, String studentIp) {
        InetAddress baseline = IpLiteral.parse(baselineIp);
        InetAddress student = IpLiteral.parse(studentIp);
        if (baseline == null || student == null) {
            return NetworkZone.UNKNOWN;
        }
        return same(baseline, student) ? NetworkZone.CAMPUS : NetworkZone.EXTERNAL;
    }

    /**
     * Whether two address texts are on the same network; false when one is not an IP.
     *
     * @param first first address
     * @param second second address
     * @return true when they compare equal as IPv4 or share the IPv6 /64 prefix
     */
    public static boolean sameNetwork(String first, String second) {
        InetAddress a = IpLiteral.parse(first);
        InetAddress b = IpLiteral.parse(second);
        return a != null && b != null && same(a, b);
    }

    private static boolean same(InetAddress first, InetAddress second) {
        byte[] a = first.getAddress();
        byte[] b = second.getAddress();
        if (first instanceof Inet6Address && second instanceof Inet6Address) {
            return Arrays.equals(Arrays.copyOf(a, IPV6_PREFIX_BYTES), Arrays.copyOf(b, IPV6_PREFIX_BYTES));
        }
        return Arrays.equals(a, b);
    }
}
