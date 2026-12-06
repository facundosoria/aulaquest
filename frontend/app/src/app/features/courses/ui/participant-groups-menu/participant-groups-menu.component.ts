import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';

import { GenericCheckbox, GenericIcon, GenericPopover } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { CohortGroup } from '../../data-access/cohort-groups.models';

/**
 * Groups of a student in an edited row of the participants table: a `GenericPopover` whose trigger
 * sums up the current groups and whose panel lists every cohort group as a `GenericCheckbox`.
 * Each box applies at once; the page saves the change and the boxes follow its result.
 */
@Component({
  selector: 'app-participant-groups-menu',
  standalone: true,
  imports: [GenericCheckbox, GenericIcon, GenericPopover, TPipe],
  templateUrl: './participant-groups-menu.component.html',
  styleUrl: './participant-groups-menu.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParticipantGroupsMenuComponent {
  /** Every group of the cohort. */
  readonly groups = input.required<readonly CohortGroup[]>();
  /** Groups the student is in now. */
  readonly memberOf = input.required<readonly CohortGroup[]>();
  /** Display name of the student, for the accessible name of the trigger. */
  readonly participantName = input<string>('');

  /** A group was checked or unchecked. */
  readonly groupToggle = output<CohortGroup>();

  /** Whether the panel is open. */
  readonly open = signal(false);

  /** Legacy rows only carry the group name, so it matches by id or by name. */
  protected isMember(group: CohortGroup): boolean {
    return this.memberOf().some(g => g.id === group.id || g.name === group.name);
  }
}
