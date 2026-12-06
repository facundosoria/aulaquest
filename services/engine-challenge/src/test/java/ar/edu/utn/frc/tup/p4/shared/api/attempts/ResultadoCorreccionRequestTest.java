package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Unit tests for Jackson serialization/deserialization of ResultadoCorreccionRequest. */
class ResultadoCorreccionRequestTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
    }

    @Test
    void deserializesJsonWithComplejidadSpanishField() throws Exception {
        String json = """
                {
                    "nota": 85.50,
                    "clave_idempotencia": "key-123",
                    "complejidad": "high"
                }
                """;

        ResultadoCorreccionRequest request = objectMapper.readValue(json, ResultadoCorreccionRequest.class);

        assertThat(request.score()).isEqualByComparingTo("85.50");
        assertThat(request.idempotencyKey()).isEqualTo("key-123");
        assertThat(request.complexity()).isEqualTo("high");
    }

    @Test
    void deserializesJsonWithoutComplexityAsNull() throws Exception {
        String json = """
                {
                    "nota": 90.00,
                    "clave_idempotencia": "key-789"
                }
                """;

        ResultadoCorreccionRequest request = objectMapper.readValue(json, ResultadoCorreccionRequest.class);

        assertThat(request.score()).isEqualByComparingTo("90.00");
        assertThat(request.complexity()).isNull();
    }

    @Test
    void deserializesUsedItems() throws Exception {
        String canonicalJson = """
                {
                    "nota": 60.00,
                    "clave_idempotencia": "key-1",
                    "used_items": "item-1,item-2"
                }
                """;
        ResultadoCorreccionRequest canonical = objectMapper.readValue(canonicalJson, ResultadoCorreccionRequest.class);
        assertThat(canonical.usedItems()).isEqualTo("item-1,item-2");
    }
}
