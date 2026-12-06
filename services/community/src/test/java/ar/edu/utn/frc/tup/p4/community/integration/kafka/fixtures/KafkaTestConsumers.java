package ar.edu.utn.frc.tup.p4.community.integration.kafka.fixtures;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.annotation.Import;

@Import({CoursesRecordingConsumer.class, AlwaysFailingConsumer.class})
public class KafkaTestConsumers {
}
