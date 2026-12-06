package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StrictTimestampDeserializerTest {

    private StrictTimestampDeserializer deserializer;
    private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        deserializer = new StrictTimestampDeserializer("test_timestamp");
        mapper = new ObjectMapper();
    }

    @Test
    void parseIsoUtcTimestampNormalizedToInstant() throws IOException {
        String json = "\"2026-09-24T12:00:00Z\"";
        try (JsonParser parser = mapper.createParser(json)) {
            parser.nextToken();
            Instant instant = deserializer.deserialize(parser, mapper.getDeserializationContext());
            assertEquals(Instant.parse("2026-09-24T12:00:00Z"), instant);
        }
    }

    @Test
    void timestampIsoOffsetNormalizedToUtc() throws IOException {
        String json = "\"2026-09-24T09:00:00-03:00\"";
        try (JsonParser parser = mapper.createParser(json)) {
            parser.nextToken();
            Instant instant = deserializer.deserialize(parser, mapper.getDeserializationContext());
            assertEquals(Instant.parse("2026-09-24T12:00:00Z"), instant);
        }
    }

    @Test
    void rejectEpochNumber() throws IOException {
        String json = "1727179200";
        try (JsonParser parser = mapper.createParser(json)) {
            parser.nextToken();
            InvalidTimestampException ex = assertThrows(InvalidTimestampException.class,
                    () -> deserializer.deserialize(parser, mapper.getDeserializationContext()));
            assertEquals("test_timestamp", ex.getField());
            assertEquals("1727179200", ex.getValue());
        }
    }

    @Test
    void rejectTimestampWithoutOffset() throws IOException {
        String json = "\"2026-09-24T12:00:00\"";
        try (JsonParser parser = mapper.createParser(json)) {
            parser.nextToken();
            InvalidTimestampException ex = assertThrows(InvalidTimestampException.class,
                    () -> deserializer.deserialize(parser, mapper.getDeserializationContext()));
            assertEquals("test_timestamp", ex.getField());
            assertEquals("2026-09-24T12:00:00", ex.getValue());
        }
    }

    @Test
    void rejectGarbageString() throws IOException {
        String json = "\"ayer\"";
        try (JsonParser parser = mapper.createParser(json)) {
            parser.nextToken();
            InvalidTimestampException ex = assertThrows(InvalidTimestampException.class,
                    () -> deserializer.deserialize(parser, mapper.getDeserializationContext()));
            assertEquals("test_timestamp", ex.getField());
            assertEquals("ayer", ex.getValue());
        }
    }
}
