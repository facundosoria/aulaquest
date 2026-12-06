package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EgressWatchProperties;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/** Decides whether a blocked destination host belongs to the configured list of AI and code sites. */
@Component
@SuppressWarnings("PMD.CommentSize")
public class EgressWatchlist {

    /** Configured hosts, lower case, without surrounding blanks. */
    private final List<String> hosts;

    /**
     * Creates the watchlist.
     * @param properties the configured hosts
     */
    public EgressWatchlist(EgressWatchProperties properties) {
        this.hosts = properties.watchedHosts().stream()
                .map(host -> host.trim().toLowerCase(Locale.ROOT))
                .filter(host -> !host.isEmpty())
                .toList();
    }

    /**
     * Whether a host is on the list, exactly or as a subdomain of a listed host.
     * @param host the destination host, may be null
     * @return true when the host is watched
     */
    public boolean watches(String host) {
        if (host == null) {
            return false;
        }
        String candidate = host.trim().toLowerCase(Locale.ROOT);
        return hosts.stream().anyMatch(listed -> candidate.equals(listed) || candidate.endsWith("." + listed));
    }
}
