import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { InjectionToken, Injectable, inject } from '@angular/core';

import { Observable, map, of } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { environment } from '../../../../../environments/environment';

import {
  AttendanceAlertLevel,
  AttendanceClaim,
  AttendanceClass,
  AttendanceClassDetail,
  AttendanceClassPageResponse,
  AttendanceHistory,
  AttendanceLive,
  AttendanceMyHistory,
  AttendanceRanking,
  AttendanceNetworkZone,
  AttendanceQrToken,
  AttendanceRecordInput,
  AttendanceResolveAction,
  AttendanceSettings,
  AttendanceStatus,
  CreateAttendanceClassRequest,
  CreateAttendanceStatusRequest,
  UpdateAttendanceSettingsRequest,
  UpdateAttendanceStatusRequest,
} from './attendance.models';

/**
 * Skips the global toast: every attendance screen explains the failure itself. A load or a form
 * shows it next to what failed; a one-off action (a mark, a note, closing or reopening a class,
 * resolving an alert) shows it in a toast of the page, because the global toast stays silent on
 * the validation and access errors these actions get. A new context per request: the
 * interceptor writes to it.
 */
function quiet(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}

/**
 * Whether the backend can keep the QR of a class fixed. TODO(attendance-static-qr): turn it on once
 * `setStaticQr` is connected to the tpi-course endpoint; until then «Dejar QR fijo» only says that
 * it is coming, so the screen never claims a fixed code that keeps rotating.
 */
export const STATIC_QR_AVAILABLE = new InjectionToken<boolean>('STATIC_QR_AVAILABLE', {
  providedIn: 'root',
  factory: (): boolean => false,
});

/** Data-access boundary of the attendance module. */
@Injectable({ providedIn: 'root' })
export class AttendanceService {
  private readonly http = inject(HttpGenericService);

  /** Settings and statuses of a cohort. The backend creates the defaults on first access. */
  settings(cohortId: () => string | undefined): HttpResourceRef<AttendanceSettings | undefined> {
    return this.http.resource<AttendanceSettings>(() => {
      const id = cohortId();
      return id ? { url: `${this.cohortUrl(id)}/settings`, context: quiet() } : undefined;
    });
  }

  updateSettings(
    cohortId: string,
    request: UpdateAttendanceSettingsRequest,
  ): Observable<AttendanceSettings> {
    return this.http.put<AttendanceSettings, UpdateAttendanceSettingsRequest>(
      `${this.cohortUrl(cohortId)}/settings`,
      request,
      { context: quiet() },
    );
  }

  createStatus(
    cohortId: string,
    request: CreateAttendanceStatusRequest,
  ): Observable<AttendanceStatus> {
    return this.http.post<AttendanceStatus, CreateAttendanceStatusRequest>(
      `${this.cohortUrl(cohortId)}/statuses`,
      request,
      { context: quiet() },
    );
  }

  updateStatus(
    cohortId: string,
    statusId: string,
    request: UpdateAttendanceStatusRequest,
  ): Observable<AttendanceStatus> {
    return this.http.patch<AttendanceStatus, UpdateAttendanceStatusRequest>(
      `${this.cohortUrl(cohortId)}/statuses/${encodeURIComponent(statusId)}`,
      request,
      { context: quiet() },
    );
  }

  /**
   * Deletes a status; `force` removes it even if records carry it. Without it the page asks the
   * professor first when records carry the status.
   */
  deleteStatus(cohortId: string, statusId: string, force = false): Observable<void> {
    return this.http.delete<void>(
      `${this.cohortUrl(cohortId)}/statuses/${encodeURIComponent(statusId)}${force ? '?force=true' : ''}`,
      { context: quiet() },
    );
  }

  /** Classes of a cohort on a given day (`YYYY-MM-DD`); used to detect an existing one. */
  classesOfDay(cohortId: string, date: string): Observable<AttendanceClass[]> {
    return this.http
      .get<AttendanceClassPageResponse | AttendanceClass[]>(
        `${this.cohortUrl(cohortId)}/classes?date=${encodeURIComponent(date)}&size=100`,
        { context: quiet() },
      )
      .pipe(
        map(response => {
          if (Array.isArray(response)) {
            return response;
          }
          return response?.content ?? [];
        }),
      );
  }

  /**
   * Classes of a cohort on a given day (`YYYY-MM-DD`), as a resource for the screens that show
   * them. Quiet: the caller shows its own failure.
   */
  classesOfDayResource(
    cohortId: () => string | undefined,
    date: () => string,
  ): HttpResourceRef<AttendanceClass[] | undefined> {
    return this.http.resource<AttendanceClass[]>(
      () => {
        const id = cohortId();
        return id
          ? {
              url: `${this.cohortUrl(id)}/classes?date=${encodeURIComponent(date())}&size=100`,
              context: quiet(),
            }
          : undefined;
      },
      {
        parse: (raw: unknown) => {
          const response = raw as AttendanceClassPageResponse | AttendanceClass[] | null;
          if (Array.isArray(response)) return response;
          return response?.content ?? [];
        },
      },
    );
  }

  /** Paginated classes of a cohort, optionally filtered by date (`YYYY-MM-DD`). */
  classes(
    cohortId: string,
    options?: { date?: string; page?: number; size?: number },
  ): Observable<AttendanceClassPageResponse> {
    const params: Record<string, string | number> = {};
    if (options?.date) params['date'] = options.date;
    if (options?.page !== undefined) params['page'] = options.page;
    if (options?.size !== undefined) params['size'] = options.size;
    return this.http.get<AttendanceClassPageResponse>(`${this.cohortUrl(cohortId)}/classes`, {
      params,
      context: quiet(),
    });
  }

  createClass(
    cohortId: string,
    request: CreateAttendanceClassRequest,
  ): Observable<AttendanceClass> {
    return this.http.post<AttendanceClass, CreateAttendanceClassRequest>(
      `${this.cohortUrl(cohortId)}/classes`,
      request,
      { context: quiet() },
    );
  }

  /** A class with its roster. */
  classDetail(
    classId: () => string | undefined,
  ): HttpResourceRef<AttendanceClassDetail | undefined> {
    return this.http.resource<AttendanceClassDetail>(() => {
      const id = classId();
      return id
        ? { url: `/course/attendance/classes/${encodeURIComponent(id)}`, context: quiet() }
        : undefined;
    });
  }

  /** Overwrites the given marks and returns the class as it stays. */
  saveRecords(
    classId: string,
    records: AttendanceRecordInput[],
  ): Observable<AttendanceClassDetail> {
    return this.http.put<AttendanceClassDetail, { records: AttendanceRecordInput[] }>(
      `/course/attendance/classes/${encodeURIComponent(classId)}/records`,
      { records },
      { context: quiet() },
    );
  }

  /**
   * Students by classes matrix with the metrics of the cohort. Its screens show the failure
   * themselves, so no global toast.
   */
  history(cohortId: () => string | undefined): HttpResourceRef<AttendanceHistory | undefined> {
    return this.http.resource<AttendanceHistory>(() => {
      const id = cohortId();
      return id ? { url: `${this.cohortUrl(id)}/history`, context: quiet() } : undefined;
    });
  }

  /** Classes of the cohort with the mark of the signed-in student; for students only. */
  myHistory(cohortId: () => string | undefined): HttpResourceRef<AttendanceMyHistory | undefined> {
    return this.http.resource<AttendanceMyHistory>(() => {
      const id = cohortId();
      return id ? this.myHistoryQuietRequest(id) : undefined;
    });
  }

  /** Same as {@link myHistory}, for a caller that reads several cohorts at once. */
  getMyHistory(cohortId: string): Observable<AttendanceMyHistory> {
    const { url, context } = this.myHistoryQuietRequest(cohortId);
    return this.http.get<AttendanceMyHistory>(url, { context });
  }

  private myHistoryQuietRequest(cohortId: string): { url: string; context: HttpContext } {
    return { url: `${this.cohortUrl(cohortId)}/me`, context: quiet() };
  }

  /** Students of the cohort ordered by attendance percent; for professors and students. */
  ranking(cohortId: () => string | undefined): HttpResourceRef<AttendanceRanking | undefined> {
    return this.http.resource<AttendanceRanking>(() => {
      const id = cohortId();
      return id ? { url: `${this.cohortUrl(id)}/ranking`, context: quiet() } : undefined;
    });
  }

  /** Saves the general note about the absences of a student; a blank note removes it. */
  saveStudentObservation(
    cohortId: string,
    studentId: string,
    observation: string,
  ): Observable<void> {
    return this.http.put<void, { observation: string }>(
      `${this.cohortUrl(cohortId)}/students/${encodeURIComponent(studentId)}/observation`,
      { observation },
      { context: quiet() },
    );
  }

  /** Closes a class. */
  closeClass(classId: string): Observable<AttendanceClass> {
    return this.http.post<AttendanceClass, Record<string, never>>(
      `${this.classUrl(classId)}/close`,
      {},
      { context: quiet() },
    );
  }

  /**
   * Closes a class while the page is being left. The usual request would be cancelled with the
   * page, so this one is sent with keepalive and the session cookie; nobody waits for its answer.
   */
  closeClassOnExit(classId: string): void {
    if (typeof fetch !== 'function') return;
    fetch(`${environment.apiUrl}${this.classUrl(classId)}/close`, {
      method: 'POST',
      keepalive: true,
      credentials: 'include',
      headers: { 'Content-Type': 'application/json' },
      body: '{}',
    }).catch(() => undefined);
  }

  /** Reopens a closed class. */
  reopenClass(classId: string): Observable<AttendanceClass> {
    return this.http.post<AttendanceClass, Record<string, never>>(
      `${this.classUrl(classId)}/reopen`,
      {},
      { context: quiet() },
    );
  }

  /**
   * Current QR token of an open QR class; ask again after `expiresInSeconds`. The projector
   * retries it and shows its own warning, so a failure is never a toast on every retry.
   */
  qrToken(classId: string): Observable<AttendanceQrToken> {
    return this.http.get<AttendanceQrToken>(`${this.classUrl(classId)}/qr`, { context: quiet() });
  }

  /**
   * Leaves the QR of an open class fixed (`true`) or makes it rotate again (`false`).
   *
   * TODO(attendance-static-qr): connect it to the backend once tpi-course defines the endpoint
   * (in progress). Until then nothing is sent: the choice only lives on the professor's screen, the
   * code keeps rotating and a reload forgets it. When the backend lands, also read the saved
   * choice from the class detail instead of starting every class with a rotating code.
   */
  setStaticQr(classId: string, enabled: boolean): Observable<void> {
    void classId;
    void enabled;
    return of(undefined);
  }

  /**
   * Live state of a QR class; the front polls it while the class is open. Quiet: the panel counts
   * the failed reads and shows its own warning, so a dropped connection is not also a toast.
   */
  live(
    classId: string,
    level?: AttendanceAlertLevel,
    network?: AttendanceNetworkZone,
  ): Observable<AttendanceLive> {
    const params = new URLSearchParams();
    if (level) params.set('level', level);
    if (network) params.set('network', network);
    const query = params.toString();
    return this.http.get<AttendanceLive>(
      `${this.classUrl(classId)}/live${query ? `?${query}` : ''}`,
      { context: quiet() },
    );
  }

  /** Resolves an alert of a QR class. */
  resolveAlert(
    classId: string,
    alertId: string,
    action: AttendanceResolveAction,
    studentId?: string,
  ): Observable<void> {
    return this.http.post<void, { action: AttendanceResolveAction; studentId?: string }>(
      `${this.classUrl(classId)}/alerts/${encodeURIComponent(alertId)}/resolve`,
      { action, ...(studentId ? { studentId } : {}) },
      { context: quiet() },
    );
  }

  /** Anonymous: validates the scanned code and makes the server set the ticket cookie. */
  claim(classId: string, token: string): Observable<void> {
    return this.http.post<void, { classId: string; token: string }>(
      '/course/public/attendance/claims',
      { classId, token },
      { context: quiet() },
    );
  }

  /** Class of the ticket cookie, for the confirmation screen. It registers nothing. */
  currentClaim(): Observable<AttendanceClaim> {
    return this.http.get<AttendanceClaim>('/course/attendance/claim', { context: quiet() });
  }

  /** Registers the attendance of the signed-in student. */
  confirm(): Observable<AttendanceClaim> {
    return this.http.post<AttendanceClaim, Record<string, never>>(
      '/course/attendance/confirm',
      {},
      { context: quiet() },
    );
  }

  private classUrl(classId: string): string {
    return `/course/attendance/classes/${encodeURIComponent(classId)}`;
  }

  private cohortUrl(cohortId: string): string {
    return `/course/course-cohorts/${encodeURIComponent(cohortId)}/attendance`;
  }
}
