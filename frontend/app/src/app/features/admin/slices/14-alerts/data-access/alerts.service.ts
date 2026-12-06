import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, Signal, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { TeacherPanelResponse } from '../../../data-access/reports.models';
import { SKIP_ADMIN_ERROR_NOTIFICATION } from '../../08-resilience-error-api';
import {
  ALERT_THRESHOLDS_ENDPOINT,
  ALERTS_ENDPOINT,
  Alert,
  AlertPage,
  AlertPageQuery,
  AlertSummary,
  AlertNotificationRequest,
  AlertThreshold,
  AlertThresholdRequest,
  MANUAL_ALERTS_ENDPOINT,
  ManualAlert,
  ManualAlertRequest,
} from './alerts.models';

/**
 * Service managing alert thresholds configuration and internal reporting alerts (HU14 / 14-T3).
 * Reserved strictly to platform administrators (ADMIN).
 */
@Injectable({ providedIn: 'root' })
export class AlertsService {
  private readonly http = inject(HttpGenericService);

  /**
   * Reactive resource to list alert thresholds, optionally filtered by course identifier.
   *
   * @param courseId optional signal providing the course filter.
   * @param enabled optional signal or boolean controlling whether requests should be issued.
   */
  thresholdsResource(
    courseId?: Signal<string | null>,
    enabled: Signal<boolean> | boolean = true,
  ): HttpResourceRef<AlertThreshold[] | undefined> {
    return this.http.resource<AlertThreshold[]>(() => {
      const isEnabled = typeof enabled === 'function' ? enabled() : enabled;
      if (!isEnabled) return undefined;
      const course = courseId?.();
      return course
        ? `${ALERT_THRESHOLDS_ENDPOINT}?courseId=${encodeURIComponent(course)}`
        : ALERT_THRESHOLDS_ENDPOINT;
    });
  }

  /** Reads only the visible history window; hidden tabs do not issue requests. */
  alertsPage(
    query: Signal<AlertPageQuery>,
    enabled: Signal<boolean>,
  ): HttpResourceRef<AlertPage<Alert> | undefined> {
    return this.historyPage<Alert>(ALERTS_ENDPOINT, query, enabled);
  }

  /**
   * Reads a bounded manual history window. The page shows a failed read in its own callout, so it
   * raises no global toast.
   */
  manualAlertsPage(
    query: Signal<AlertPageQuery>,
    enabled: Signal<boolean>,
  ): HttpResourceRef<AlertPage<ManualAlert> | undefined> {
    return this.historyPage<ManualAlert>(MANUAL_ALERTS_ENDPOINT, query, enabled, true);
  }

  /**
   * Database counts, independent of the current page or filters. The page reads them every few
   * seconds for the counters of its tabs, which go blank on a failure: no global toast.
   */
  summaryResource(): HttpResourceRef<AlertSummary | undefined> {
    return this.http.resource<AlertSummary>(() => ({
      url: `${ALERTS_ENDPOINT}/summary`,
      context: skipErrorToast(),
    }));
  }

  /** @param explained whether the caller shows a failed read itself (then no global toast) */
  private historyPage<T>(
    endpoint: string,
    query: Signal<AlertPageQuery>,
    enabled: Signal<boolean>,
    explained = false,
  ): HttpResourceRef<AlertPage<T> | undefined> {
    return this.http.resource<AlertPage<T>>(() => {
      if (!enabled()) return undefined;
      const value = query();
      const params = new URLSearchParams({ page: String(value.page), size: String(value.size) });
      if (value.status) params.set('status', value.status);
      if (value.courseId) params.set('courseId', value.courseId);
      if (value.platform) params.set('platform', 'true');
      if (value.q) params.set('q', value.q);
      value.indicators?.forEach(indicator => params.append('indicators', indicator));
      value.courses?.forEach(course => params.append('courses', course));
      if (value.indicator) params.set('indicator', value.indicator);
      if (value.globalMatch) params.set('globalMatch', 'true');
      if (value.sort) params.set('sort', value.sort);
      const url = `${endpoint}/page?${params}`;
      return explained ? { url, context: skipErrorToast() } : url;
    });
  }

  /**
   * Creates a new alert threshold. The threshold drawer shows a failure itself, so neither the
   * global toast nor the Backoffice banner repeats it.
   *
   * @param request threshold payload.
   */
  createThreshold(request: AlertThresholdRequest): Observable<AlertThreshold> {
    return this.http.post<AlertThreshold, AlertThresholdRequest>(
      ALERT_THRESHOLDS_ENDPOINT,
      request,
      { context: skipErrorToast() },
    );
  }

  /**
   * Updates an existing alert threshold. The threshold drawer shows a failure itself, so neither
   * the global toast nor the Backoffice banner repeats it.
   *
   * @param id threshold unique identifier.
   * @param request updated threshold payload.
   */
  updateThreshold(id: string, request: AlertThresholdRequest): Observable<AlertThreshold> {
    return this.http.put<AlertThreshold, AlertThresholdRequest>(
      `${ALERT_THRESHOLDS_ENDPOINT}/${id}`,
      request,
      { context: skipErrorToast() },
    );
  }

  /**
   * Deletes an alert threshold by ID. The page shows a failure in its callout, so neither the
   * global toast nor the Backoffice banner repeats it.
   *
   * @param id threshold unique identifier.
   */
  deleteThreshold(id: string): Observable<void> {
    return this.http.delete<void>(`${ALERT_THRESHOLDS_ENDPOINT}/${id}`, {
      context: skipErrorToast(),
    });
  }

  /** Logically removes a monitoring alert, preserving its record on the server. */
  deleteAlert(id: string): Observable<void> {
    return this.http.delete<void>(`${ALERTS_ENDPOINT}/${encodeURIComponent(id)}`, {
      context: new HttpContext()
        .set(SKIP_ERROR_TOAST, true)
        .set(SKIP_ADMIN_ERROR_NOTIFICATION, true),
    });
  }

  /**
   * Logically removes a manual alert. The record stays on the server and the notices already sent
   * are not withdrawn. The page shows a failure in its callout, so no toast or banner repeats it.
   *
   * @param id manual alert unique identifier.
   */
  deleteManualAlert(id: string): Observable<void> {
    return this.http.delete<void>(`${MANUAL_ALERTS_ENDPOINT}/${encodeURIComponent(id)}`, {
      context: new HttpContext()
        .set(SKIP_ERROR_TOAST, true)
        .set(SKIP_ADMIN_ERROR_NOTIFICATION, true),
    });
  }

  /**
   * Dispatches manual notification to students affected by an active alert (HU23 / S3-28 / S3-30).
   *
   * @param id alert unique identifier.
   * @param request optional notification request with target student IDs and custom reason.
   */
  notifyAlert(id: string, request?: AlertNotificationRequest): Observable<Alert> {
    return this.http.post<Alert, AlertNotificationRequest>(
      `${ALERTS_ENDPOINT}/${id}/notify`,
      request ?? {},
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /**
   * Creates a manual alert and sends one notice per recipient (#11865). The same key on a retry
   * makes the backend return the stored alert instead of sending the notices again. The drawer
   * shows a failure itself, so neither the global toast nor the Backoffice banner repeats it.
   *
   * @param request course, title, message and recipients.
   * @param idempotencyKey one key per drawer session.
   */
  createManualAlert(request: ManualAlertRequest, idempotencyKey: string): Observable<ManualAlert> {
    return this.http.post<ManualAlert, ManualAlertRequest>(MANUAL_ALERTS_ENDPOINT, request, {
      headers: { 'Idempotency-Key': idempotencyKey },
      context: skipErrorToast(),
    });
  }

  /**
   * Students of the chosen course, from its teacher panel; nothing is read while no course is set.
   * The drawer shows a failed read itself, with a retry, so it raises no global toast.
   *
   * @param courseId signal with the course picked in the manual alert drawer.
   */
  courseStudentsResource(
    courseId: Signal<string>,
  ): HttpResourceRef<TeacherPanelResponse | undefined> {
    return this.http.resource<TeacherPanelResponse>(() => {
      const course = courseId();
      return course
        ? {
            url: `/backoffice/reports/courses/${encodeURIComponent(course)}/teacher`,
            context: skipErrorToast(),
          }
        : undefined;
    });
  }
}
