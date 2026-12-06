import { DOCUMENT } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericQrCode } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { attendanceExitPassPath } from '../../../data-access/attendance/attendance-exit.models';

/**
 * What goes on the classroom projector in an exit class: only the code students scan to open
 * their own pass, and the counters. It never shows names, and never the code that enables a
 * phone to scan passes: that one stays on the screen of the professor.
 */
@Component({
  selector: 'app-attendance-exit-projector',
  standalone: true,
  imports: [GenericQrCode, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="projector">
      <div class="code-box">
        @if (passUrl(); as url) {
          <generic-qr-code
            size="fill"
            [value]="url"
            [label]="'courses.attendance.exit.projector.codeAlt' | t"
          />
        }
      </div>
      <div class="side">
        <h3>{{ 'courses.attendance.exit.projector.title' | t }}</h3>
        <p>{{ 'courses.attendance.exit.projector.body' | t }}</p>
        <div class="counter" aria-live="polite">
          <span class="number">{{ issued() }}</span>
          <span class="caption">{{ 'courses.attendance.exit.projector.issued' | t }}</span>
          <span class="number">{{ redeemed() }}</span>
          <span class="caption">{{ 'courses.attendance.exit.projector.redeemed' | t }}</span>
        </div>
      </div>
    </div>
  `,
  styles: `
    .projector {
      display: grid;
      grid-template-columns: minmax(0, 3fr) minmax(0, 2fr);
      gap: 2rem;
      align-items: center;
    }

    .code-box {
      width: min(100%, 32rem);
      margin-inline: auto;
    }

    .side {
      display: flex;
      flex-direction: column;
      gap: 1rem;
    }

    h3 {
      margin: 0;
      font-size: var(--fs-h3);
      color: var(--text-primary);
    }

    p {
      margin: 0;
      color: var(--text-secondary);
    }

    .counter {
      display: grid;
      grid-template-columns: auto 1fr;
      align-items: baseline;
      gap: 0.25rem 0.75rem;
    }

    .number {
      font-size: var(--fs-h2);
      font-weight: 700;
      color: var(--text-primary);
      font-variant-numeric: tabular-nums;
    }

    .caption {
      color: var(--text-secondary);
    }

    @media (max-width: 48rem) {
      .projector {
        grid-template-columns: minmax(0, 1fr);
      }
    }
  `,
})
export class AttendanceExitProjectorComponent {
  private readonly document = inject(DOCUMENT);

  readonly classId = input.required<string>();
  /** Organization of the class; without it there is no link to show. */
  readonly organizationSlug = input<string | null>(null);
  readonly issued = input<number>(0);
  readonly redeemed = input<number>(0);

  /** Link of the page where each student opens their own pass, with their own session. */
  protected readonly passUrl = computed(() => {
    const slug = this.organizationSlug();
    if (!slug) return '';
    return `${this.document.location.origin}${attendanceExitPassPath(slug, this.classId())}`;
  });
}
