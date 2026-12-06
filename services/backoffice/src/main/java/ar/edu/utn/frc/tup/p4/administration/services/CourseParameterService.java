package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.CourseParameterDefaultDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;

import java.util.List;

/**
 * Read and validation use cases of the course parameters (COURSE) that
 * Courses (T02) consumes (S3-05).
 * System parameters (SYSTEM) are never exposed here.
 */
public interface CourseParameterService {

    /**
     * Lists every course parameter with its current global value.
     *
     * @return course parameters, never containing SYSTEM ones
     */
    List<CourseParameterDefaultDto> getCourseDefaults();

    /**
     * Lists course parameters filtered by lifecycle status.
     *
     * @param status lifecycle status (e.g. ACTIVE, DEPRECATED) or null for all
     * @return course parameters, never containing SYSTEM ones
     */
    List<CourseParameterDefaultDto> getCourseDefaults(String status);

    /**
     * Lists effective COURSE values for the required organization context.
     *
     * @return the COURSE parameters as this organization sees them
     */
    List<CourseParameterDefaultDto> getEffectiveCourseDefaults();

    /**
     * Gets one course parameter with its current global value.
     *
     * @param paramKey parameter identifier
     * @return the course parameter
     * @throws ParameterNotFoundException if the key is unknown or SYSTEM
     */
    CourseParameterDefaultDto getCourseDefault(String paramKey);

    /**
     * Validates a candidate override value without persisting anything.
     *
     * @param paramKey parameter identifier
     * @param value candidate value
     * @return validation outcome carrying the current global version
     * @throws ParameterNotFoundException if the key is unknown or SYSTEM
     */
    ValidationResult validateCourseOverride(String paramKey, Object value);
}
