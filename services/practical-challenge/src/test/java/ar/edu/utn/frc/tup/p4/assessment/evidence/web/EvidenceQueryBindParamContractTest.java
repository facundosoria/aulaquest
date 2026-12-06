package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.BindParam;

import java.lang.reflect.Constructor;
import java.lang.reflect.Parameter;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the snake_case query names of the evidence read controller. The query records bind by
 * component name unless {@code @BindParam} says otherwise, so a multi-word component without the
 * annotation would silently publish a camelCase query parameter.
 */
class EvidenceQueryBindParamContractTest {

    private static final Pattern SNAKE_CASE = Pattern.compile("^[a-z0-9]+(_[a-z0-9]+)*$");

    /** Query name of every multi-word component, in declaration order. */
    private static List<String> multiWordQueryNames(Class<?> query) throws NoSuchMethodException {
        RecordComponent[] components = query.getRecordComponents();
        Class<?>[] types = Arrays.stream(components).map(RecordComponent::getType).toArray(Class<?>[]::new);
        Constructor<?> canonical = query.getDeclaredConstructor(types);
        Parameter[] parameters = canonical.getParameters();
        List<String> names = new ArrayList<>();
        for (int index = 0; index < components.length; index++) {
            String component = components[index].getName();
            BindParam bind = parameters[index].getAnnotation(BindParam.class);
            boolean multiWord = !component.equals(component.toLowerCase());
            if (multiWord) {
                assertThat(bind).as("%s.%s needs @BindParam", query.getSimpleName(), component).isNotNull();
                assertThat(bind.value()).as("%s.%s query name", query.getSimpleName(), component)
                        .matches(SNAKE_CASE);
                names.add(bind.value());
            }
        }
        return names;
    }

    @Test
    void theTimelineQueryPublishesSnakeCaseNames() throws Exception {
        assertThat(multiWordQueryNames(EvidenceReadController.TimelineQuery.class)).containsExactly(
                "from_ts", "to_ts", "session_id", "event_id", "include_registrations");
    }

    @Test
    void theTutorQueryPublishesSnakeCaseNames() throws Exception {
        assertThat(multiWordQueryNames(EvidenceReadController.TutorQuery.class))
                .containsExactly("from_ts", "to_ts", "metadata_only");
    }
}
