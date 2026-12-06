package com.utn.socialnotifications.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;

class KafkaErrorHandlerDedupTest {

    private static final String DEFAULT_ERROR_HANDLER = "org.springframework.kafka.listener.DefaultErrorHandler";

    @Test
    void exactlyOneDefaultErrorHandlerBean() {
        JavaClasses classes = new ClassFileImporter().importPackages("com.utn.socialnotifications");
        List<JavaMethod> beans = classes.stream()
                .flatMap(javaClass -> javaClass.getMethods().stream())
                .filter(method -> method.isAnnotatedWith(Bean.class))
                .filter(method -> method.getReturnType().getName().equals(DEFAULT_ERROR_HANDLER))
                .toList();
        assertEquals(1, beans.size(),
                "A second DefaultErrorHandler bean makes the kafka profile fail with NoUniqueBeanDefinitionException");
    }
}