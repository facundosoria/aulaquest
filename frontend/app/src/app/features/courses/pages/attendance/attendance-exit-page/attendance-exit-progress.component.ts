import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericEmptyState, GenericStat } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { AttendanceExitProgress } from '../../../data-access/attendance/attendance-exit.models';
import { attendanceStudentName } from '../../../data-access/attendance/attendance.models';

/**
 * Exit of a `QR_EXIT` class on the professor panel: how many students got their pass, how many
 * were already scanned at the door and who is still inside with a pass.
 */
@Component({
  selector: 'app-attendance-exit-progress',
  standalone: true,
  imports: [GenericEmptyState, GenericStat, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="exit" aria-labelledby="exit-progress-title">
      <h3 id="exit-progress-title">{{ 'courses.attendance.exit.progress.title' | t }}</h3>
      <div class="stats" aria-live="polite">
        <generic-stat [label]="'courses.attendance.exit.progress.issued' | t" [value]="issued()" />
        <generic-stat
          [label]="'courses.attendance.exit.progress.redeemed' | t"
          [value]="redeemed()"
          [of]="'/ ' + issued()"
          [tone]="redeemed() > 0 && redeemed() === issued() ? 'success' : 'neutral'"
        />
      </div>
      @if (pending().length === 0) {
        <generic-empty-state
          [title]="'courses.attendance.exit.progress.noPendingTitle' | t"
          [description]="'courses.attendance.exit.progress.noPendingBody' | t"
        />
      } @else {
        <h4 id="exit-pending-title">
          {{ 'courses.attendance.exit.progress.pendingTitle' | t: { count: pending().length } }}
        </h4>
        <ul class="pending" aria-labelledby="exit-pending-title">
          @for (student of pending(); track student.studentId) {
            <li>{{ student.name }}</li>
          }
        </ul>
      }
    </section>
  `,
  styles: `
    .exit {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }

    h3,
    h4 {
      margin: 0;
      color: var(--text-primary);
      font-size: var(--fs-body);
    }

    .stats {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr));
      gap: 1rem;
    }

    .pending {
      display: flex;
      flex-wrap: wrap;
      gap: 0.5rem 1.5rem;
      margin: 0;
      padding-left: 1.25rem;
      color: var(--text-primary);
    }
  `,
})
export class AttendanceExitProgressComponent {
  readonly progress = input<AttendanceExitProgress | undefined>(undefined);

  protected readonly issued = computed(() => this.progress()?.issued ?? 0);
  protected readonly redeemed = computed(() => this.progress()?.redeemed ?? 0);
  protected readonly pending = computed(() =>
    (this.progress()?.pending ?? []).map(student => ({
      studentId: student.studentId,
      name: attendanceStudentName(student),
    })),
  );
}
