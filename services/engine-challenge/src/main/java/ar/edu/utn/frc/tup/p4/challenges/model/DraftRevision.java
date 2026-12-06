package ar.edu.utn.frc.tup.p4.challenges.model;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Identity of a draft's academic definition at the moment it is frozen for publication.
 * A draft is overwritten in place, so its version number does not identify its content;
 * this digest does. It covers only Motor's own definition: content owned by Tema 05 is
 * identified by the opaque revision Tema 05 returns, never by this value.
 */
@SuppressWarnings("PMD.CommentSize")
public final class DraftRevision {

    /** Digest algorithm; fixed so a stored revision stays comparable. */
    private static final String ALGORITHM = "SHA-256";
    /** Marker for an absent value; every present value starts with a different, length-prefixed tag. */
    private static final String ABSENT = "~";

    private DraftRevision() {
    }

    /** Computes the revision of a definition.
     * @param definition academic definition being frozen
     * @return lowercase hexadecimal SHA-256 of its canonical form
     */
    public static String of(AcademicDefinition definition) {
        try {
            byte[] digest = MessageDigest.getInstance(ALGORITHM)
                    .digest(canonical(definition).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(ALGORITHM + " is not available", unavailable);
        }
    }

    /** Computes the revision a practical draft is frozen and published with.
     * A practical draft's content reference only records that Tema 05 announced the content, and it
     * is always the challenge identity once set; it is fixed here so the announcement arriving after
     * the freeze cannot change the frozen identity of the draft.
     * @param challengeId practical challenge identity
     * @param definition current draft definition
     * @return revision of the definition with its content reference set
     */
    public static String ofPractical(UUID challengeId, AcademicDefinition definition) {
        return of(definition.withContentReference(challengeId.toString()));
    }

    private static String canonical(Object value) {
        if (value == null) {
            return ABSENT;
        }
        if (value instanceof Record record) {
            return Arrays.stream(record.getClass().getRecordComponents())
                    .sorted(Comparator.comparing(RecordComponent::getName))
                    .map(component -> text('n', component.getName()) + canonical(read(record, component)))
                    .collect(Collectors.joining(",", "{", "}"));
        }
        if (value instanceof Collection<?> items) {
            return items.stream().map(DraftRevision::canonical).collect(Collectors.joining(",", "[", "]"));
        }
        if (value instanceof Enum<?> constant) {
            return text('e', constant.name());
        }
        return text('v', value.toString());
    }

    // Encodes a value as a tag, its length and its text, so it can never be read as anything else.
    // Without the length, a value holding separator characters could masquerade as the next field.
    private static String text(char tag, String value) {
        return tag + Integer.toString(value.length()) + ":" + value;
    }

    private static Object read(Record record, RecordComponent component) {
        try {
            return component.getAccessor().invoke(record);
        } catch (IllegalAccessException | InvocationTargetException failure) {
            throw new IllegalStateException("Cannot read " + component.getName(), failure);
        }
    }
}
