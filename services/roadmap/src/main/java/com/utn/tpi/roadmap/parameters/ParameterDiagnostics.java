package com.utn.tpi.roadmap.parameters;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.util.Locale;

/** Localized diagnostics without raw values, credentials or response bodies. */
@Component
@RequiredArgsConstructor
@Slf4j
public class ParameterDiagnostics {

    /** Application message bundle. */
    private final MessageSource messages;

    /** Reports a recoverable integration problem.
     * @param code message suffix
     * @param arguments safe key/version context
     */
    public void warn(String code, Object... arguments) {
        log.warn(messages.getMessage("parameters." + code, arguments, Locale.getDefault()));
    }
}
