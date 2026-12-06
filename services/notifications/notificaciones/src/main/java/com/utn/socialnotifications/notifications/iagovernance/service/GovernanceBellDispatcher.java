package com.utn.socialnotifications.notifications.iagovernance.service;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceEventType;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.NotificationContent;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Puts an AI-governance alert in the recipient's bell (G02 HU2/6, CA1 and CA3).
 *
 * <p>Governance alerts are not born from a consumed event: the preventive scan is driven by a
 * schedule and the deviation processor by a threshold, so neither passes through the notification
 * pipeline. This dispatcher hands them to {@link InAppChannel}, the same component the pipeline
 * uses, so they land in the bell through exactly one path instead of a parallel one.
 *
 * <p>The deep link travels in the notification metadata as {@code target_url}, which is where
 * InAppChannel looks for it before storing the in-app copy. That is what satisfies CA3 — the alert
 * carries a direct access to the calibration console of the affected cohort.
 *
 * <p>A failure here never breaks the alert: the row in {@code ia_governance_alerts} is the source
 * of truth and the governance console reads it regardless, so a bell that could not be written is
 * logged and swallowed rather than rolling back the incident.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class GovernanceBellDispatcher {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GovernanceBellDispatcher.class);

    /** In-app delivery, shared with the notification pipeline. */
    private final InAppChannel inAppChannel;

    /** Catalog event type rendered for a recalibration breach. The generic trigger for it is inactive. */
    private static final String RECALIBRATION_TEMPLATE = "EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE";

    /** JSON mapper for the notification metadata. */
    private final ObjectMapper objectMapper;

    /** Approved catalog templates. Null only in tests that do not render copy. */
    private final NotificationTemplateEngine templateEngine;

    /**
     * Creates the dispatcher.
     *
     * @param channel in-app delivery.
     * @param mapper JSON mapper.
     * @param engine catalog renderer for the recalibration copy. May be null when the caller only
     *               needs the fallback sentences.
     */
    public GovernanceBellDispatcher(final InAppChannel channel, final ObjectMapper mapper,
                                    final NotificationTemplateEngine engine) {
        this.inAppChannel = channel;
        this.objectMapper = mapper;
        this.templateEngine = engine;
    }

    /**
     * Delivers one alert to its recipient's bell.
     *
     * @param alert the raised alert.
     */
    public void dispatch(final IaGovernanceAlert alert) {
        try {
            inAppChannel.send(Notification.forOwner(
                    alert.getId(),
                    alert.getSourceEventId() == null ? alert.getId() : alert.getSourceEventId(),
                    alert.getEventType().name(),
                    new NotificationOwner(alert.getRecipientId(), alert.getOrganizationId()),
                    new NotificationContent(title(alert), body(alert), metadata(alert)),
                    alert.getCreatedAt()));
        } catch (RuntimeException exception) {
            LOGGER.warn("Could not deliver governance alert {} to the bell; the alert itself stands",
                    alert.getId(), exception);
        }
    }

    /**
     * Builds the headline of the alert.
     *
     * @param alert the raised alert.
     * @return the title.
     */
    private String title(final IaGovernanceAlert alert) {
        RenderedNotification rendered = renderRecalibration(alert);
        if (rendered != null) {
            return rendered.title();
        }
        if (alert.getEventType() == GovernanceEventType.DESVIO_RECALIBRACION) {
            return "Desvío en la calibración de IA";
        }
        if (alert.getSeverity() == GovernanceSeverity.CRITICA) {
            return "Urgente: curso sin calibración de IA aprobada";
        }
        return "Curso próximo a iniciar sin calibración de IA";
    }

    /**
     * Builds the text of the alert, stating the severity and what has to be done, as the story's
     * accessibility rule asks.
     *
     * @param alert the raised alert.
     * @return the body.
     */
    private String body(final IaGovernanceAlert alert) {
        RenderedNotification rendered = renderRecalibration(alert);
        if (rendered != null) {
            return rendered.body();
        }
        if (alert.getEventType() == GovernanceEventType.DESVIO_RECALIBRACION) {
            return String.format(
                    "La re-calibración periódica detectó un desvío de %s puntos en el modelo, por encima de la "
                            + "tolerancia configurada. Revisá la calibración antes de que impacte en las "
                            + "evaluaciones.",
                    alert.getDeviationMetric());
        }
        if (alert.getSeverity() == GovernanceSeverity.CRITICA) {
            return "El curso inicia en menos de 48 horas y todavía no tiene la calibración de IA aprobada. "
                    + "Entrá a la consola de calibración para aprobarla.";
        }
        return "El curso inicia en los próximos días y todavía no tiene la calibración de IA aprobada. "
                + "Entrá a la consola de calibración para aprobarla.";
    }

    /**
     * Renders the catalog copy of a recalibration breach.
     *
     * @param alert the raised alert.
     * @return the rendered copy, or null when this alert is not a deviation or no template is approved.
     */
    private RenderedNotification renderRecalibration(final IaGovernanceAlert alert) {
        if (templateEngine == null || alert.getEventType() != GovernanceEventType.DESVIO_RECALIBRACION) {
            return null;
        }
        String metric = alert.getDeviationMetric() == null ? "" : alert.getDeviationMetric().toString();
        RenderedNotification rendered = templateEngine.render(
                RECALIBRATION_TEMPLATE, Map.of("deviation_metric", metric));
        if (!rendered.templateFound() || rendered.title() == null || rendered.body() == null) {
            return null;
        }
        return rendered;
    }

    /**
     * Builds the metadata, carrying the deep link InAppChannel copies into the bell.
     *
     * @param alert the raised alert.
     * @return the metadata as JSON text.
     */
    private String metadata(final IaGovernanceAlert alert) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("target_url", alert.getTargetUrl());
        node.put("course_id", String.valueOf(alert.getCourseId()));
        node.put("severity", alert.getSeverity().name());
        if (alert.getDeviationMetric() != null) {
            node.put("deviation_metric", alert.getDeviationMetric());
        }
        try {
            return objectMapper.writeValueAsString(node);
        } catch (JacksonException exception) {
            LOGGER.warn("Could not serialise metadata for governance alert {}", alert.getId(), exception);
            return null;
        }
    }

    /**
     * Delivers several alerts, so callers do not repeat the loop.
     *
     * @param alerts the raised alerts.
     */
    public void dispatchAll(final Iterable<IaGovernanceAlert> alerts) {
        for (IaGovernanceAlert alert : alerts) {
            dispatch(alert);
        }
    }
}
