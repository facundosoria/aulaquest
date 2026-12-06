package ar.edu.utn.frc.tup.p4.services.courseParameter;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CourseParameterJsonTest {

    @Test
    void writeAndReadRoundTripSuccessfully() {
        Map<String, Object> data = Map.of("key", "test", "num", 42);
        String json = CourseParameterJson.write(data);

        assertThat(json).contains("\"key\":\"test\"");
        assertThat(json).contains("\"num\":42");

        Object parsed = CourseParameterJson.read(json);
        assertThat(parsed).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> parsedMap = (Map<String, Object>) parsed;
        assertThat(parsedMap.get("key")).isEqualTo("test");
        assertThat(parsedMap.get("num")).isEqualTo(42);
    }

    @Test
    void readThrowsIllegalArgumentExceptionOnInvalidJson() {
        assertThrows(IllegalArgumentException.class, () -> CourseParameterJson.read("not valid json {"));
    }

    @Test
    void writeThrowsIllegalArgumentExceptionOnUnserializableValue() {
        Object selfReferencing = new Object() {
            public Object getSelf() {
                return this;
            }
        };

        assertThrows(IllegalArgumentException.class, () -> CourseParameterJson.write(selfReferencing));
    }
}
