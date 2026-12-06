package ar.edu.utn.frc.tup.p4.assessment.session.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Localized messages of the public install script. Each language is one UTF-8 {@code .properties}
 * bundle under {@code launch/}, read with an explicit reader so accents survive.
 */
@SuppressWarnings("PMD.CommentSize")
public final class InstallMessages {

    /** Classpath pattern of the bundles. */
    private static final String RESOURCE = "launch/install-messages_%s.properties";

    /** The messages of one language, by key. */
    private final Map<String, String> values;

    private InstallMessages(Map<String, String> messages) {
        this.values = messages;
    }

    /**
     * Loads the bundle of a language.
     * @param language the language
     * @return its messages
     */
    @SuppressWarnings("PMD.UseProperClassLoader")
    public static InstallMessages load(InstallLanguage language) {
        String resource = RESOURCE.formatted(language.name().toLowerCase(Locale.ROOT));
        Properties properties = new Properties();
        try (InputStream in = InstallMessages.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("missing classpath resource " + resource);
            }
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new IllegalStateException("cannot read " + resource, failure);
        }
        Map<String, String> messages = new TreeMap<>();
        for (String key : properties.stringPropertyNames()) {
            messages.put(key, properties.getProperty(key));
        }
        return new InstallMessages(messages);
    }

    /**
     * Gives a message.
     * @param key the bundle key
     * @return its text
     * @throws IllegalArgumentException when the bundle has no such key
     */
    public String message(String key) {
        String value = values.get(key);
        if (value == null) {
            throw new IllegalArgumentException("missing install message " + key);
        }
        return value;
    }

    /**
     * Gives every message of the language.
     * @return an unmodifiable map from key to text, in key order
     */
    public Map<String, String> all() {
        return Collections.unmodifiableMap(values);
    }
}
