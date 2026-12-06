package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionClosureMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserChargeMetrics;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps {@code ops/prometheus/auction-alerts.yml} and the code from drifting
 * apart (US #8397, Task #11469): every metric and every label value an alert
 * selects must be exported by the Prometheus registry of the application.
 */
@DisplayName("Auction alert rules against the exported metrics")
class AuctionAlertRulesTest {

    private static final Path RULES = Path.of("ops", "prometheus", "auction-alerts.yml");
    private static final Pattern SELECTOR = Pattern.compile("(market_auctions_\\w+)(?:\\{([^}]*)})?");
    private static final Pattern MATCHER = Pattern.compile("(\\w+)=~?\"([^\"]*)\"");

    private String scrape;

    @BeforeEach
    void exportTheMetrics() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        new AuctionClosureMetrics(registry);
        new AuctionLoserChargeMetrics(registry);
        new AuctionSettlementMetrics(Mockito.mock(AuctionSettlementStepRepository.class), registry,
                Clock.systemUTC()).registerMetrics();
        new AuctionOperationMetrics(Mockito.mock(AuctionRepository.class), registry, Clock.systemUTC())
                .registerMetrics();
        scrape = registry.scrape();
    }

    @Test
    @DisplayName("every metric the alerts select is exported")
    void everyMetricOfTheRules_shouldBeExported() throws IOException {
        List<String> names = selectors().stream().map(Selector::name).distinct().toList();

        assertThat(names).isNotEmpty();
        for (String name : names) {
            assertThat(scrape).as("metric %s used by an alert", name).containsPattern("(?m)^" + name + "[{ ]");
        }
    }

    @Test
    @DisplayName("every label value the alerts select is exported with that metric")
    void everyLabelValueOfTheRules_shouldBeExported() throws IOException {
        List<Selector> labelled = selectors().stream().filter(selector -> !selector.labels().isEmpty()).toList();

        assertThat(labelled).isNotEmpty();
        for (Selector selector : labelled) {
            for (String[] label : selector.labels()) {
                for (String value : label[1].split("\\|")) {
                    assertThat(scrape).as("%s{%s=\"%s\"} used by an alert", selector.name(), label[0], value)
                            .containsPattern("(?m)^" + selector.name() + "\\{[^}]*\\b" + label[0] + "=\""
                                    + Pattern.quote(value) + "\"");
                }
            }
        }
    }

    private static List<Selector> selectors() throws IOException {
        String rules = Files.readAllLines(RULES).stream()
                .filter(line -> !line.stripLeading().startsWith("#")).reduce("", (a, b) -> a + "\n" + b);
        List<Selector> found = new ArrayList<>();
        Matcher selector = SELECTOR.matcher(rules);
        while (selector.find()) {
            List<String[]> labels = new ArrayList<>();
            if (selector.group(2) != null) {
                Matcher matcher = MATCHER.matcher(selector.group(2));
                while (matcher.find()) {
                    labels.add(new String[] {matcher.group(1), matcher.group(2)});
                }
            }
            found.add(new Selector(selector.group(1), labels));
        }
        return found;
    }

    private record Selector(String name, List<String[]> labels) {
    }
}
