package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Rule of the PAR-26 institutional email domains, read by T01 on
 * self-registration (issue #181).
 */
public final class EmailDomainRules {

    /**
     * A lowercase host name with at least one dot, e.g. frc.utn.edu.ar:
     * labels of letters, digits and inner hyphens, up to 63 characters
     * each and 253 in total. It rejects an address (@), a scheme, a path,
     * spaces and uppercase.
     */
    private static final Pattern DOMAIN = Pattern.compile(
            "^(?=.{1,253}$)[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$");

    /** Constants and static rules only: it must not be instantiated. */
    private EmailDomainRules() {
    }

    /**
     * Requires a list of distinct, lowercase email domains; an empty list means
     * unrestricted.
     *
     * @param key parameter key
     * @param value new value
     * @throws InvalidParameterValueException if the value breaks the rule
     */
    public static void validate(String key, Object value) {
        if (!(value instanceof List<?> domains)) {
            throw new InvalidParameterValueException(
                    ValueRulesSupport.VALUE_FOR + key + " must be a list of email domains");
        }
        Set<String> seen = new HashSet<>();
        for (Object domain : domains) {
            if (!(domain instanceof String text) || !DOMAIN.matcher(text).matches()) {
                throw new InvalidParameterValueException(ValueRulesSupport.VALUE_FOR + key
                        + " has an invalid email domain '" + domain + "' (lowercase, e.g. frc.utn.edu.ar)");
            }
            if (!seen.add(text)) {
                throw new InvalidParameterValueException(
                        ValueRulesSupport.VALUE_FOR + key + " repeats the email domain '" + text + "'");
            }
        }
    }
}
