package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentText;

import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The released consent texts, loaded at startup. The hash of each normalized
 * text identifies the exact words the student saw; startup fails if a version
 * has no usable text.
 */
@Component
public class ConsentCatalog {

    /** Texts by version: the current one and the older ones still accepted. */
    private final Map<String, ConsentText> texts = new HashMap<>();

    /** The version the app must show. */
    private final ConsentText currentText;

    /**
     * Loads the texts.
     * @param properties which versions to load
     * @param loader finds the files on the classpath
     */
    public ConsentCatalog(ConsentProperties properties, ResourceLoader loader) {
        Stream.concat(Stream.of(properties.currentVersion()), properties.acceptedVersions().stream())
                .forEach(version -> texts.put(version, load(loader, version, properties.locale())));
        this.currentText = texts.get(properties.currentVersion());
    }

    /**
     * Gives the version the app must show.
     * @return the current text
     */
    public ConsentText current() {
        return currentText;
    }

    /**
     * Finds a version that is still accepted.
     * @param version the version the app reports
     * @return its text, or empty when the version is unknown or no longer accepted
     */
    public Optional<ConsentText> find(String version) {
        return Optional.ofNullable(version).map(texts::get);
    }

    /**
     * Normalizes a text so the same words always give the same hash: no byte order
     * mark, {@code \n} line ends, no trailing spaces, no trailing blank lines and one
     * final line end.
     * @param raw the text as read from the file
     * @return the normalized text
     */
    static String normalize(String raw) {
        String text = raw.startsWith("﻿") ? raw.substring(1) : raw;
        StringBuilder lines = new StringBuilder();
        for (String line : text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            lines.append(line.stripTrailing()).append('\n');
        }
        return lines.toString().stripTrailing() + "\n";
    }

    /**
     * Hashes a normalized text.
     * @param normalized the normalized text
     * @return lowercase hex SHA-256 of its UTF-8 bytes
     */
    static String hash(String normalized) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static ConsentText load(ResourceLoader loader, String version, String locale) {
        Resource file = loader.getResource("classpath:assessment/consent/" + version + "." + locale + ".md");
        if (!file.exists()) {
            throw new IllegalStateException("Consent text " + version + "." + locale + ".md was not found");
        }
        try {
            String text = normalize(new String(file.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            if (text.isBlank()) {
                throw new IllegalStateException("Consent text " + version + "." + locale + ".md is empty");
            }
            return new ConsentText(version, locale, text, hash(text));
        } catch (IOException e) {
            throw new UncheckedIOException("Consent text " + version + "." + locale + ".md could not be read", e);
        }
    }
}
