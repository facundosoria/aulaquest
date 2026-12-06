package ar.edu.utn.frc.tup.p4.platform.stubs;

import ar.edu.utn.frc.tup.p4.platform.stubs.dto.ReceivedEvent;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * In-memory event bus stub for the development profile.
 *
 * <p>It stays disabled unless {@code challenge.stubs.enabled=true}.
 */
@RestController
@Profile("dev & !prod")
@ConditionalOnProperty(name = "challenge.stubs.enabled", havingValue = "true")
public class EventosBusStubController {

    /** Events received by the stub, in arrival order. */
    private final List<ReceivedEvent> eventosRecibidos = new CopyOnWriteArrayList<>();

    /**
     * Stores an event published by Challenge.
     *
     * @param evento event payload
     * @return 202 when the event was stored
     */
    @PostMapping("/stubs/eventos/bus")
    public ResponseEntity<Void> recibirEvento(@RequestBody Map<String, Object> evento) {
        registrar(evento);
        return ResponseEntity.accepted().build();
    }

    /**
     * Stores an event, whether it arrived over HTTP or was read from the real topic.
     *
     * @param evento event payload
     */
    public void registrar(Map<String, Object> evento) {
        eventosRecibidos.add(new ReceivedEvent(evento, OffsetDateTime.now()));
    }

    /**
     * Lists the events received by the stub.
     *
     * @return event payloads in arrival order
     */
    @GetMapping("/stubs/eventos/bus")
    public List<Map<String, Object>> listarEventos() {
        return eventosRecibidos.stream()
                .map(ReceivedEvent::evento)
                .toList();
    }
}
