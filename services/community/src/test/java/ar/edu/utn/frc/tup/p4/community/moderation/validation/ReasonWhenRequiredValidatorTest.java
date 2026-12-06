package ar.edu.utn.frc.tup.p4.community.moderation.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import jakarta.validation.ConstraintValidatorContext;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit test verifying conditional reason validation on moderation actions.
 */
class ReasonWhenRequiredValidatorTest {

    private ReasonWhenRequiredValidator validator;
    private ConstraintValidatorContext context;
    private ConstraintValidatorContext.ConstraintViolationBuilder builder;
    private ConstraintValidatorContext.ConstraintViolationBuilder.NodeBuilderCustomizableContext nodeBuilder;

    @BeforeEach
    void setUp() {
        validator = new ReasonWhenRequiredValidator();
        context = mock(ConstraintValidatorContext.class);
        builder = mock(ConstraintValidatorContext.ConstraintViolationBuilder.class);
        nodeBuilder = mock(ConstraintValidatorContext.ConstraintViolationBuilder.NodeBuilderCustomizableContext.class);

        when(context.getDefaultConstraintMessageTemplate()).thenReturn("default message template");
        when(context.buildConstraintViolationWithTemplate(anyString())).thenReturn(builder);
        when(builder.addPropertyNode(anyString())).thenReturn(nodeBuilder);
    }

    @Test
    @DisplayName("isValid accepts null request without raising violations")
    void acceptsNullRequest() {
        final boolean valid = validator.isValid(null, context);

        assertThat(valid).isTrue();
        verifyNoInteractions(context);
    }

    @Test
    @DisplayName("isValid accepts request with null action without raising violations")
    void acceptsNullAction() {
        final ModerationActionRequest request = new ModerationActionRequest(null, null, null, null);

        final boolean valid = validator.isValid(request, context);

        assertThat(valid).isTrue();
        verifyNoInteractions(context);
    }

    @ParameterizedTest
    @EnumSource(value = ModerationAction.class, names = {"RESTORE", "FEATURE", "REOPEN", "UNLOCK"})
    @DisplayName("isValid accepts reversible actions even when reason is null or blank")
    void acceptsReversibleActionsWithoutReason(final ModerationAction action) {
        final ModerationActionRequest request = new ModerationActionRequest(action, null, null, null);

        final boolean valid = validator.isValid(request, context);

        assertThat(valid).isTrue();
        verifyNoInteractions(context);
    }

    @ParameterizedTest
    @EnumSource(value = ModerationAction.class, names = {"HIDE", "DUPLICATE", "CLOSE", "LOCK"})
    @DisplayName("isValid accepts sanction actions when valid reason is supplied")
    void acceptsSanctionsWithValidReason(final ModerationAction action) {
        final ModerationActionRequest request = new ModerationActionRequest(
                action, "Contenido ofensivo o fuera de lugar", null, UUID.randomUUID()
        );

        final boolean valid = validator.isValid(request, context);

        assertThat(valid).isTrue();
        verifyNoInteractions(context);
    }

    @ParameterizedTest
    @EnumSource(value = ModerationAction.class, names = {"HIDE", "DUPLICATE", "CLOSE", "LOCK"})
    @DisplayName("isValid rejects sanction actions when reason is null")
    void rejectsSanctionsWithNullReason(final ModerationAction action) {
        final ModerationActionRequest request = new ModerationActionRequest(action, null, null, null);

        final boolean valid = validator.isValid(request, context);

        assertThat(valid).isFalse();
        verify(context).disableDefaultConstraintViolation();
        verify(context).buildConstraintViolationWithTemplate("default message template");
        verify(builder).addPropertyNode("reason");
        verify(nodeBuilder).addConstraintViolation();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t", "\n"})
    @DisplayName("isValid rejects HIDE action when reason is empty or only whitespace")
    void rejectsSanctionWithBlankReason(final String blankReason) {
        final ModerationActionRequest request = new ModerationActionRequest(
                ModerationAction.HIDE, blankReason, null, null
        );

        final boolean valid = validator.isValid(request, context);

        assertThat(valid).isFalse();
        verify(context).disableDefaultConstraintViolation();
        verify(builder).addPropertyNode("reason");
    }
}
