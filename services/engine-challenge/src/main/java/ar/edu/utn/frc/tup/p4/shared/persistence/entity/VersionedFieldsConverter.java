package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Guarda el conjunto de campos modificados de una versión como texto
 * separado por comas ({@code "TITLE,RETRIES"}). Se usa texto y no un array
 * de PostgreSQL para que el mapeo funcione igual contra H2 en los tests.
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Converter
public final class VersionedFieldsConverter implements AttributeConverter<Set<VersionedField>, String> {

    /** Logger for converter warnings. */
    private static final Logger LOG = LoggerFactory.getLogger(VersionedFieldsConverter.class);

    /** Separador entre nombres de campos en la columna. */
    private static final String SEPARATOR = ",";

    @Override
    public String convertToDatabaseColumn(Set<VersionedField> fields) {
        if (fields == null || fields.isEmpty()) {
            return null;
        }
        return EnumSet.copyOf(fields).stream().map(Enum::name).collect(Collectors.joining(SEPARATOR));
    }

    @Override
    public Set<VersionedField> convertToEntityAttribute(String column) {
        Set<VersionedField> fields = EnumSet.noneOf(VersionedField.class);
        if (column == null || column.isBlank()) {
            return fields;
        }
        Arrays.stream(column.split(SEPARATOR))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .forEach(name -> {
                    try {
                        fields.add(VersionedField.valueOf(name));
                    } catch (IllegalArgumentException ex) {
                        LOG.warn("Ignoring unknown or corrupted versioned field name '{}'", name);
                    }
                });
        return fields;
    }
}
