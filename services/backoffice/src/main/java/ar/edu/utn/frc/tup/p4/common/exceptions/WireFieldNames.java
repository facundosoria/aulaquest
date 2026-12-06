package ar.edu.utn.frc.tup.p4.common.exceptions;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Translates Java property paths into the names the client sends on the wire.
 */
public final class WireFieldNames {

    /** Splits a bean property path into its segments. */
    private static final Pattern PATH_SEPARATOR = Pattern.compile("\\.");

    /** Index or key suffix of a collection segment, e.g. {@code [0]}. */
    private static final String INDEX_START = "[";

    /**
     * Utility constructor preventing instantiation.
     */
    private WireFieldNames() {
    }

    /**
     * Resolves a (possibly nested) Java path to its serialized form.
     *
     * @param rootType class that owns the first segment, may be null
     * @param javaPath Java property path such as {@code items[0].paramKey}
     * @return the wire path, or the original path when it cannot be resolved
     */
    public static String resolvePath(Class<?> rootType, String javaPath) {
        if (rootType == null || javaPath == null || javaPath.isBlank()) {
            return javaPath;
        }
        StringBuilder wirePath = new StringBuilder();
        Class<?> currentType = rootType;
        for (String segment : PATH_SEPARATOR.split(javaPath)) {
            int indexStart = segment.indexOf(INDEX_START);
            String name = indexStart >= 0 ? segment.substring(0, indexStart) : segment;
            String suffix = indexStart >= 0 ? segment.substring(indexStart) : "";
            Optional<Field> field = findField(currentType, name);
            if (!wirePath.isEmpty()) {
                wirePath.append('.');
            }
            wirePath.append(field.map(WireFieldNames::wireName).orElse(name)).append(suffix);
            currentType = field.map(WireFieldNames::elementType).orElse(null);
        }
        return wirePath.toString();
    }

    /**
     * Resolves one property name declared directly on the given type.
     *
     * @param ownerType class that declares the property, may be null
     * @param javaName Java property name
     * @return the wire name, or the original name when it cannot be resolved
     */
    public static String resolveName(Class<?> ownerType, String javaName) {
        if (ownerType == null || javaName == null) {
            return javaName;
        }
        return findField(ownerType, javaName).map(WireFieldNames::wireName).orElse(javaName);
    }

    private static Optional<Field> findField(Class<?> type, String name) {
        Class<?> current = type;
        while (current != null && current != Object.class) {
            try {
                return Optional.of(current.getDeclaredField(name));
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return Optional.empty();
    }

    private static String wireName(Field field) {
        JsonProperty property = field.getAnnotation(JsonProperty.class);
        if (property == null || property.value().isEmpty()) {
            return field.getName();
        }
        return property.value();
    }

    private static Class<?> elementType(Field field) {
        Class<?> type = field.getType();
        boolean container = Collection.class.isAssignableFrom(type) || Map.class.isAssignableFrom(type);
        if (type.isArray()) {
            return type.getComponentType();
        }
        if (container && field.getGenericType() instanceof ParameterizedType parameterized) {
            Type[] arguments = parameterized.getActualTypeArguments();
            Type last = arguments[arguments.length - 1];
            return last instanceof Class<?> clazz ? clazz : null;
        }
        return container ? null : type;
    }
}
