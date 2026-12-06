package com.utn.socialnotifications.notifications.templates.model;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.EqualsAndHashCode;
import lombok.Getter;

/**
 * Immutable domain model of a configurable notification template (G02-T01). A template
 * belongs to exactly one event type, declares its variables (required and with
 * fallbacks) and evolves through versions without overwriting approved ones.
 *
 * <p>Canonical placeholder syntax: {@code {{nombre_variable}}} with the
 * variable name in snake_case. The syntax is part of the domain contract; its
 * parsing is handled by the syntax validator (G02-T03) and the renderer (G02-T04).</p>
 *
 * <p>BR-01: a template identifier is required, unique and immutable. Uniqueness
 * is enforced by the persistence layer (G02-T02); this model guarantees
 * non-blank, valid characters and immutability.</p>
 *
 * <p>Every declared variable has an expected {@link VariableType} (G02-T06); variables
 * without an explicit type are {@link VariableType#STRING}.</p>
 */
@Getter
@EqualsAndHashCode
@SuppressWarnings("PMD.CommentSize")
public final class NotificationTemplate {

    /** Pattern a variable name must follow to be considered snake_case (BR-07). Shared with G02-T03. */
    public static final Pattern VARIABLE_NAME_PATTERN = Pattern.compile("^[a-z][a-z0-9]*(_[a-z0-9]+)*$");


    /** Unique and immutable template identifier. */
    private final String templateId;

    /** Identifier of the event type associated to this template (BR-02). */
    private final String eventType;

    /** Title text with placeholders, limited to {@link TemplateInvariants#MAX_TITLE_LENGTH} characters. */
    private final String titleTemplate;

    /** Body text with placeholders, limited to {@link TemplateInvariants#MAX_BODY_LENGTH} characters. */
    private final String bodyTemplate;

    /** Names of the variables that must be supplied in the payload (BR-04). */
    private final List<String> requiredVariables;

    /** Map of variable names to their fallback values. */
    private final Map<String, String> fallbackValues;

    /** Expected type per declared variable; missing entries default to {@link VariableType#STRING}. */
    private final Map<String, VariableType> variableTypes;

    /** Incremental version number of this template. */
    private final int version;

    /** Lifecycle status of this template. */
    private final TemplateStatus status;

    /** Identifier of the admin who last edited this template. */
    private final String updatedByAdminId;

    /** Timestamp of the last edition. */
    private final Instant updatedAt;

    /**
     * Builds a new template from a builder, validating all its invariants.
     *
     * @param builder builder holding the candidate values.
     */
    private NotificationTemplate(final Builder builder) {
        this.templateId = TemplateInvariants.requireTemplateId(builder.templateIdValue);
        this.eventType = TemplateInvariants.requireNotBlank(builder.eventTypeValue, "eventType");
        this.titleTemplate = TemplateInvariants.requireTitle(builder.titleTemplateValue);
        this.bodyTemplate = TemplateInvariants.requireBody(builder.bodyTemplateValue);
        this.requiredVariables = TemplateInvariants.normalizeRequiredVariables(builder.requiredVariablesValue);
        this.fallbackValues = TemplateInvariants.normalizeFallbackValues(builder.fallbackValuesValue);
        this.variableTypes = TemplateInvariants.normalizeVariableTypes(
                builder.variableTypesValue, this.requiredVariables, this.fallbackValues);
        this.version = TemplateInvariants.requireVersion(builder.versionValue);
        this.status = Objects.requireNonNull(builder.statusValue, "status must not be null");
        this.updatedByAdminId = TemplateInvariants.requireNotBlank(builder.updatedByAdminIdValue, "updatedByAdminId");
        this.updatedAt = Objects.requireNonNull(builder.updatedAtValue, "updatedAt must not be null");
    }

    /**
     * Starts building a template from scratch.
     *
     * @return an empty builder.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Starts building a template pre-filled with this instance's values.
     *
     * @return a builder holding a copy of this template.
     */
    public Builder toBuilder() {
        return new Builder()
                .templateId(this.templateId)
                .eventType(this.eventType)
                .titleTemplate(this.titleTemplate)
                .bodyTemplate(this.bodyTemplate)
                .requiredVariables(this.requiredVariables)
                .fallbackValues(this.fallbackValues)
                .variableTypes(this.variableTypes)
                .version(this.version)
                .status(this.status)
                .updatedByAdminId(this.updatedByAdminId)
                .updatedAt(this.updatedAt);
    }

    /**
     * Indicates whether this template can be used to render notifications (BR-05).
     *
     * @return true only when the template is approved.
     */
    public boolean isUsable() {
        return this.status == TemplateStatus.APROBADA;
    }

    /**
     * Indicates whether this template is still a draft.
     *
     * @return true when the template is in draft state.
     */
    public boolean isDraft() {
        return this.status == TemplateStatus.BORRADOR;
    }

    /**
     * Indicates whether this template is deprecated.
     *
     * @return true when the template is deprecated.
     */
    public boolean isDeprecated() {
        return this.status == TemplateStatus.DEPRECADA;
    }

    /**
     * Returns every variable declared by this template: required ones plus those with a fallback.
     *
     * @return unmodifiable set of declared variable names, in declaration order.
     */
    public Set<String> declaredVariables() {
        Set<String> declared = new LinkedHashSet<>(this.requiredVariables);
        declared.addAll(this.fallbackValues.keySet());
        return Collections.unmodifiableSet(declared);
    }

    /**
     * Returns the expected type of a variable (G02-T06).
     *
     * @param variableName variable name.
     * @return the declared type, or {@link VariableType#STRING} when none was declared.
     */
    public VariableType typeOf(final String variableName) {
        return this.variableTypes.getOrDefault(variableName, VariableType.STRING);
    }

    /**
     * Approves this draft template.
     *
     * @param adminId identifier of the approving admin.
     * @param timestamp timestamp of the approval.
     * @return a new template instance in approved state.
     */
    public NotificationTemplate approve(final String adminId, final Instant timestamp) {
        return changeStatus(TemplateStatus.APROBADA, adminId, timestamp);
    }

    /**
     * Deprecates this approved template.
     *
     * @param adminId identifier of the deprecating admin.
     * @param timestamp timestamp of the deprecation.
     * @return a new template instance in deprecated state.
     */
    public NotificationTemplate deprecate(final String adminId, final Instant timestamp) {
        return changeStatus(TemplateStatus.DEPRECADA, adminId, timestamp);
    }

    /**
     * Creates a new version of this template keeping the variable types that are still declared.
     *
     * @param titleText new title text.
     * @param bodyText new body text.
     * @param requiredVariableNames mandatory variable names.
     * @param fallbackValueMap variable names to fallback values.
     * @param adminId identifier of the editing admin.
     * @param timestamp timestamp of the edition.
     * @return a new template instance with the resulting version and state.
     * @see #createVersion(String, String, List, Map, Map, String, Instant)
     */
    public NotificationTemplate createVersion(final String titleText, final String bodyText,
                                              final List<String> requiredVariableNames,
                                              final Map<String, String> fallbackValueMap,
                                              final String adminId, final Instant timestamp) {
        Set<String> stillDeclared = new LinkedHashSet<>();
        if (requiredVariableNames != null) {
            stillDeclared.addAll(requiredVariableNames);
        }
        if (fallbackValueMap != null) {
            stillDeclared.addAll(fallbackValueMap.keySet());
        }
        Map<String, VariableType> retainedTypes = new LinkedHashMap<>();
        for (Map.Entry<String, VariableType> entry : this.variableTypes.entrySet()) {
            if (stillDeclared.contains(entry.getKey())) {
                retainedTypes.put(entry.getKey(), entry.getValue());
            }
        }
        return createVersion(titleText, bodyText, requiredVariableNames, fallbackValueMap, retainedTypes,
                adminId, timestamp);
    }

    /**
     * Creates a new version of this template with the given content. Editing an
     * approved template produces a new draft with an incremented version number (BR-06);
     * editing a draft keeps the same version. Deprecated templates cannot be edited.
     *
     * @param titleText new title text.
     * @param bodyText new body text.
     * @param requiredVariableNames mandatory variable names.
     * @param fallbackValueMap variable names to fallback values.
     * @param variableTypeMap variable names to expected types.
     * @param adminId identifier of the editing admin.
     * @param timestamp timestamp of the edition.
     * @return a new template instance with the resulting version and state.
     */
    public NotificationTemplate createVersion(final String titleText, final String bodyText,
                                              final List<String> requiredVariableNames,
                                              final Map<String, String> fallbackValueMap,
                                              final Map<String, VariableType> variableTypeMap,
                                              final String adminId, final Instant timestamp) {
        if (this.status == TemplateStatus.DEPRECADA) {
            throw new IllegalStateException("Deprecated templates cannot be edited");
        }
        boolean approved = this.status == TemplateStatus.APROBADA;
        int nextVersion = approved ? this.version + 1 : this.version;
        TemplateStatus nextStatus = approved ? TemplateStatus.BORRADOR : this.status;
        return this.toBuilder()
                .titleTemplate(titleText)
                .bodyTemplate(bodyText)
                .requiredVariables(requiredVariableNames)
                .fallbackValues(fallbackValueMap)
                .variableTypes(variableTypeMap)
                .version(nextVersion)
                .status(nextStatus)
                .updatedByAdminId(TemplateInvariants.requireNotBlank(adminId, "updatedByAdminId"))
                .updatedAt(Objects.requireNonNull(timestamp, "updatedAt must not be null"))
                .build();
    }

    /**
     * Performs a status transition generating a new template instance.
     *
     * @param targetStatus status to reach.
     * @param adminId identifier of the editing admin.
     * @param timestamp timestamp of the transition.
     * @return a new template instance in the target status.
     */
    private NotificationTemplate changeStatus(final TemplateStatus targetStatus, final String adminId,
                                              final Instant timestamp) {
        if (!this.status.canTransitionTo(targetStatus)) {
            throw new IllegalStateException(
                    "Cannot transition template from " + this.status + " to " + targetStatus);
        }
        return this.toBuilder()
                .status(targetStatus)
                .updatedByAdminId(TemplateInvariants.requireNotBlank(adminId, "updatedByAdminId"))
                .updatedAt(Objects.requireNonNull(timestamp, "updatedAt must not be null"))
                .build();
    }

    /**
     * Fluent builder for {@link NotificationTemplate}. Validation happens in {@link #build()}.
     */
    public static final class Builder {

        /** Candidate template identifier. */
        private String templateIdValue;

        /** Candidate event type. */
        private String eventTypeValue;

        /** Candidate title template. */
        private String titleTemplateValue;

        /** Candidate body template. */
        private String bodyTemplateValue;

        /** Candidate required variables. */
        private List<String> requiredVariablesValue;

        /** Candidate fallback values. */
        private Map<String, String> fallbackValuesValue;

        /** Candidate variable types. */
        private Map<String, VariableType> variableTypesValue;

        /** Candidate version. */
        private int versionValue;

        /** Candidate status. */
        private TemplateStatus statusValue;

        /** Candidate editing admin. */
        private String updatedByAdminIdValue;

        /** Candidate edition timestamp. */
        private Instant updatedAtValue;

        /** Builders are created through {@link NotificationTemplate#builder()}. */
        private Builder() {
        }

        /**
         * Sets the template identifier.
         *
         * @param value unique template identifier.
         * @return this builder.
         */
        public Builder templateId(final String value) {
            this.templateIdValue = value;
            return this;
        }

        /**
         * Sets the event type.
         *
         * @param value identifier of the associated event type.
         * @return this builder.
         */
        public Builder eventType(final String value) {
            this.eventTypeValue = value;
            return this;
        }

        /**
         * Sets the title template.
         *
         * @param value title text with placeholders.
         * @return this builder.
         */
        public Builder titleTemplate(final String value) {
            this.titleTemplateValue = value;
            return this;
        }

        /**
         * Sets the body template.
         *
         * @param value body text with placeholders.
         * @return this builder.
         */
        public Builder bodyTemplate(final String value) {
            this.bodyTemplateValue = value;
            return this;
        }

        /**
         * Sets the required variables.
         *
         * @param value names of the mandatory variables.
         * @return this builder.
         */
        public Builder requiredVariables(final List<String> value) {
            this.requiredVariablesValue = value;
            return this;
        }

        /**
         * Sets the fallback values.
         *
         * @param value map of variable names to fallback values.
         * @return this builder.
         */
        public Builder fallbackValues(final Map<String, String> value) {
            this.fallbackValuesValue = value;
            return this;
        }

        /**
         * Sets the variable types.
         *
         * @param value map of variable names to expected types; null means all STRING.
         * @return this builder.
         */
        public Builder variableTypes(final Map<String, VariableType> value) {
            this.variableTypesValue = value;
            return this;
        }

        /**
         * Sets the version number.
         *
         * @param value incremental version number.
         * @return this builder.
         */
        public Builder version(final int value) {
            this.versionValue = value;
            return this;
        }

        /**
         * Sets the lifecycle status.
         *
         * @param value lifecycle status.
         * @return this builder.
         */
        public Builder status(final TemplateStatus value) {
            this.statusValue = value;
            return this;
        }

        /**
         * Sets the editing admin.
         *
         * @param value identifier of the editing admin.
         * @return this builder.
         */
        public Builder updatedByAdminId(final String value) {
            this.updatedByAdminIdValue = value;
            return this;
        }

        /**
         * Sets the edition timestamp.
         *
         * @param value timestamp of the last edition.
         * @return this builder.
         */
        public Builder updatedAt(final Instant value) {
            this.updatedAtValue = value;
            return this;
        }

        /**
         * Builds the template validating every invariant.
         *
         * @return a new immutable template.
         * @throws IllegalArgumentException when a business rule is violated.
         */
        public NotificationTemplate build() {
            return new NotificationTemplate(this);
        }
    }
}
