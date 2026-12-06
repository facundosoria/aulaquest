import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { TPipe } from '../../../../core/i18n';

/** Name, email and student number of a participant, framed, for confirmation dialogs. */
@Component({
  selector: 'app-participant-summary',
  standalone: true,
  imports: [TPipe],
  template: `
    <div class="status-participant-summary">
      <div class="participant-name-row">
        <strong class="participant-full-name">{{ name() }}</strong>
        <span class="participant-email">({{ email() }})</span>
      </div>
      @if (studentNumber()) {
        <div class="participant-legajo">
          {{ 'courses.participants.studentNumber' | t: { value: studentNumber() ?? '' } }}
        </div>
      }
    </div>
  `,
  styleUrl: './participant-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParticipantSummaryComponent {
  readonly name = input.required<string>();
  readonly email = input.required<string>();
  readonly studentNumber = input<string | null | undefined>(null);
}
