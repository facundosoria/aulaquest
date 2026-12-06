import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { PermissionsService } from '../../../../../core/services/permissions.service';

import { CourseCohortDetail } from '../../../../courses/data-access/cohort-detail.models';
import { SourceIngestionStats } from '../../06-ingestion-monitor/data-access/ingestion-event.model';
import {
  MANUAL_ALERTS_ENDPOINT,
  ManualAlert,
  ManualAlertRequest,
} from '../../14-alerts/data-access/alerts.models';
import {
  MANUAL_NOTICE_TITLE,
  ManualNoticeResult,
  PLATFORM_TEACHER_PANEL_ENDPOINT,
  SOURCES_FRESHNESS_ENDPOINT,
  TeacherPanel,
  teacherPanelEndpoint,
} from './teacher-panel.models';

/** One cohort of T02; the id is encoded, so one typed by hand cannot change the path. */
export function courseCohortEndpoint(courseId: string): string {
  return `/course/course-cohorts/${encodeURIComponent(courseId)}`;
}

/**
 * Data access of the teacher panel (HU12). The backend scopes the answer to the caller: an ADMIN
 * reads any course, and a PROFESSOR only their own (everything else is a 403 with no data). The
 * panel carries ids and no names: the page resolves them one id at a time with `UserLookupService`.
 */
@Injectable({ providedIn: 'root' })
export class TeacherPanelService {
  private readonly httpService = inject(HttpGenericService);
  private readonly permissions = inject(PermissionsService);

  /**
   * One cohort (T02 `GET /course/course-cohorts/{id}`), to show the course on screen by its name
   * when the course catalog does not list it. It is only asked for by a role T02 serves it to
   * (`readCohortById`): an ADMIN would get a 403 until tpi-course#139 adds the role, so no request
   * that is bound to fail is sent. A blank or missing id keeps the resource idle: the page passes
   * none when the catalog already names the course, so nothing more is asked for.
   *
   * The name is optional: when it cannot be read the page says the course has no name, so the
   * failure raises no global toast (`SKIP_ERROR_TOAST`).
   *
   * @param courseId reactive source of the cohort id, the same course the panel is read for
   */
  courseResource(
    courseId: () => string | undefined,
  ): HttpResourceRef<CourseCohortDetail | undefined> {
    return this.httpService.resource<CourseCohortDetail>(() => {
      const id = courseId()?.trim();
      return id && this.permissions.can('readCohortById')
        ? { url: courseCohortEndpoint(id), context: new HttpContext().set(SKIP_ERROR_TOAST, true) }
        : undefined;
    });
  }

  /**
   * Freshness of every source of ingestion, read on its own because the badge of the panel follows
   * the sources every few seconds and the panel is too heavy for that. It is idle until `enabled`
   * says there is a panel on screen with a freshness to follow.
   *
   * The read is optional (it is ADMIN only on the backend): when it cannot be made the badge keeps
   * the freshness the panel came with, so the failure raises no global toast (`SKIP_ERROR_TOAST`).
   *
   * @param enabled reactive switch: true while the panel on screen carries a freshness
   */
  freshnessResource(enabled: () => boolean): HttpResourceRef<SourceIngestionStats[] | undefined> {
    return this.httpService.resource<SourceIngestionStats[]>(() =>
      enabled()
        ? {
            url: SOURCES_FRESHNESS_ENDPOINT,
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          }
        : undefined,
    );
  }

  /**
   * Panel of the course returned by `courseId`, re-read whenever it changes. A blank or missing
   * id keeps the resource idle, so nothing is requested until there is a course to ask for, unless
   * `platform` asks for the panel of every course together (ADMIN only).
   * Resources must be created from an injection context (e.g. a component field initializer).
   *
   * Every screen that reads it shows a failure itself (the teacher panel, the risk block of the
   * Backoffice overview and of a student's progress) and reads it again every minute, so it raises
   * no global toast.
   *
   * @param courseId reactive source of the course id, usually a route param signal
   * @param platform reactive switch: true reads the panel of the whole platform instead
   */
  panelResource(
    courseId: () => string | undefined,
    platform: () => boolean = () => false,
  ): HttpResourceRef<TeacherPanel | undefined> {
    return this.httpService.resource<TeacherPanel>(() => {
      if (platform()) {
        return PLATFORM_TEACHER_PANEL_ENDPOINT;
      }
      const id = courseId()?.trim();
      return id ? { url: teacherPanelEndpoint(id), context: skipErrorToast() } : undefined;
    });
  }

  /**
   * Sends a manual pedagogical notice to one student. The Backoffice has no notice endpoint of its
   * own: the notice is a manual alert of the course addressed to that one student
   * (`POST /reports/alerts/manual`, `backoffice.alerts.write` plus teaching the course). The
   * idempotency key makes the call safe to retry: the backend returns the stored alert instead of
   * a duplicate. The teacher panel words a failure in its own toast, so neither the global toast
   * nor the Backoffice banner repeats it.
   *
   * @param courseId course the student belongs to
   * @param studentId student who receives the notice
   * @param reason reason typed by the teacher
   * @param idempotencyKey client key (one per attempt, reused on retry)
   */
  sendManualNotice(
    courseId: string,
    studentId: string,
    reason: string,
    idempotencyKey: string,
  ): Observable<ManualNoticeResult> {
    return this.sendManualNotices(courseId, [studentId], reason, idempotencyKey);
  }

  /**
   * Sends one manual notice to several students of a course in a single call
   * (`POST /reports/alerts/manual`, `backoffice.alerts.write` plus teaching the course). The
   * backend keeps one alert for the whole send, so it shows in the history once, and the
   * idempotency key makes the call safe to retry: it returns the stored alert, not a duplicate.
   *
   * @param courseId course the students belong to
   * @param studentIds students who receive the notice (500 at most)
   * @param reason text typed by the teacher
   * @param idempotencyKey client key (one per attempt, reused on retry)
   */
  sendManualNotices(
    courseId: string,
    studentIds: readonly string[],
    reason: string,
    idempotencyKey: string,
  ): Observable<ManualNoticeResult> {
    return this.httpService
      .post<ManualAlert, ManualAlertRequest>(
        MANUAL_ALERTS_ENDPOINT,
        {
          courseId,
          title: MANUAL_NOTICE_TITLE,
          message: reason,
          recipients: 'SELECTED',
          studentIds: [...studentIds],
        },
        { headers: { 'Idempotency-Key': idempotencyKey }, context: skipErrorToast() },
      )
      .pipe(
        map(alert => ({
          noticeId: alert.id,
          createdAt: alert.createdAt,
          replayed: alert.replayed,
        })),
      );
  }
}
