package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.Institution;

import java.util.UUID;

/** Organization used by test fixtures; the service itself has no default organization. */
public final class TestOrganization {

    /** Organization that owns the fixtures of a test. */
    public static final UUID ID = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    private TestOrganization() {
    }

    /** Builds a Course Base owned by {@link #ID}.
     * @param institution owning institution
     * @param name full name
     * @return the unsaved Course Base
     */
    public static CourseBase courseBase(Institution institution, String name) {
        return courseBase(institution, null, name, null, null, null);
    }

    /** Builds a Course Base owned by {@link #ID}.
     * @param institution owning institution
     * @param name full name
     * @param shortDescription short description
     * @return the unsaved Course Base
     */
    public static CourseBase courseBase(Institution institution, String name, String shortDescription) {
        return courseBase(institution, null, name, shortDescription, null, null);
    }

    /** Builds a Course Base owned by {@link #ID}.
     * @param institution owning institution
     * @param name full name
     * @param shortDescription short description
     * @param longDescription long description
     * @return the unsaved Course Base
     */
    public static CourseBase courseBase(Institution institution, String name, String shortDescription,
                                        String longDescription) {
        return courseBase(institution, null, name, shortDescription, longDescription, null);
    }

    /** Builds a Course Base owned by {@link #ID}.
     * @param institution owning institution
     * @param name full name
     * @param shortDescription short description
     * @param longDescription long description
     * @param userId creating user
     * @return the unsaved Course Base
     */
    public static CourseBase courseBase(Institution institution, String name, String shortDescription,
                                        String longDescription, UUID userId) {
        return courseBase(institution, null, name, shortDescription, longDescription, userId);
    }

    /** Builds a Course Base owned by {@link #ID}.
     * @param institution owning institution
     * @param shortName short name
     * @param name full name
     * @param shortDescription short description
     * @param longDescription long description
     * @param userId creating user
     * @return the unsaved Course Base
     */
    public static CourseBase courseBase(Institution institution, String shortName, String name,
                                        String shortDescription, String longDescription, UUID userId) {
        return new CourseBase(institution, shortName, name, shortDescription, longDescription, userId, ID);
    }
}
