import { computed, inject, Injectable, signal } from '@angular/core';

import { Observable, tap } from 'rxjs';

import { splitAttendanceStatuses } from './attendance-marks';
import { AttendanceService } from './attendance.service';
import {
  AttendanceSettings,
  AttendanceStatus,
  CreateAttendanceStatusRequest,
  UpdateAttendanceSettingsRequest,
  UpdateAttendanceStatusRequest,
} from './attendance.models';

/**
 * Settings and statuses of the cohort being worked on. It is provided by the attendance layout, so
 * every attendance screen of one visit shares the same copy and a change made in one is seen by
 * the others.
 */
@Injectable()
export class AttendanceSettingsStore {
  private readonly service = inject(AttendanceService);

  /** Cohort the settings belong to; the layout sets it. */
  readonly cohortId = signal<string | undefined>(undefined);

  private readonly resource = this.service.settings(() => this.cohortId());

  /** `value()` throws while the resource is in error; `hasError` tells that case apart. */
  readonly settings = computed<AttendanceSettings | undefined>(() =>
    this.resource.hasValue() ? this.resource.value() : undefined,
  );
  readonly isLoading = computed(() => this.resource.isLoading());
  readonly hasError = computed(() => this.resource.error() !== undefined);

  /** Every status of the cohort, active or not, in legend order. */
  readonly statuses = computed<AttendanceStatus[]>(() => this.settings()?.statuses ?? []);

  /** Statuses offered for new marks. */
  readonly activeStatuses = computed<AttendanceStatus[]>(() =>
    this.statuses().filter(status => status.active),
  );

  /** The present status, the absent one and the complementary tags. */
  readonly groups = computed(() => splitAttendanceStatuses(this.statuses()));

  /** Reloads the settings from the backend. */
  reload(): void {
    this.resource.reload();
  }

  /** Replaces the settings of the cohort and keeps the statuses as they are. */
  saveSettings(request: UpdateAttendanceSettingsRequest): Observable<AttendanceSettings> {
    return this.service
      .updateSettings(this.requireCohortId(), request)
      .pipe(tap(saved => this.resource.set(saved)));
  }

  createStatus(request: CreateAttendanceStatusRequest): Observable<AttendanceStatus> {
    return this.service
      .createStatus(this.requireCohortId(), request)
      .pipe(tap(created => this.replaceStatuses([...this.statuses(), created])));
  }

  updateStatus(
    statusId: string,
    request: UpdateAttendanceStatusRequest,
  ): Observable<AttendanceStatus> {
    return this.service
      .updateStatus(this.requireCohortId(), statusId, request)
      .pipe(
        tap(updated =>
          this.replaceStatuses(
            this.statuses().map(status => (status.id === updated.id ? updated : status)),
          ),
        ),
      );
  }

  deleteStatus(statusId: string, force = false): Observable<void> {
    return this.service
      .deleteStatus(this.requireCohortId(), statusId, force)
      .pipe(
        tap(() => this.replaceStatuses(this.statuses().filter(status => status.id !== statusId))),
      );
  }

  private replaceStatuses(statuses: AttendanceStatus[]): void {
    const current = this.settings();
    if (current) {
      this.resource.set({ ...current, statuses });
    }
  }

  private requireCohortId(): string {
    const id = this.cohortId();
    if (!id) throw new Error('The attendance settings have no cohort yet');
    return id;
  }
}
