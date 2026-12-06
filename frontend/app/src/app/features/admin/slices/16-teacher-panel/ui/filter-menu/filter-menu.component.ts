import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericMenuItem, GenericSelect, GenericSelectOption } from '@2026-p4-fe/ui';

/** Id of the item that lifts the filter and shows everyone. */
const ALL = 'ALL';

/**
 * Filter of the teacher panel (HU12): it holds a value, so it is a `GenericSelect` with a visible
 * label (not an action menu). The panel uses one for the risk level and another for the evolution.
 */
@Component({
  selector: 'app-teacher-panel-filter-menu',
  imports: [GenericSelect],
  templateUrl: './filter-menu.component.html',
  styleUrl: './filter-menu.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherPanelFilterMenuComponent {
  /** What the select filters by, e.g. "Riesgo"; its visible label. */
  readonly label = input.required<string>();

  /** One item per choice: everyone first, with its student count. */
  readonly options = input.required<GenericMenuItem[]>();

  /** Id of the choice in force. */
  readonly selected = input(ALL);

  /** Emits the id of the choice the user made. */
  readonly chosen = output<string>();

  readonly selectOptions = computed<GenericSelectOption[]>(() =>
    this.options().map(option => ({ value: option.id, label: option.label })),
  );

  /** The choice in force, or the first option (everyone) when it is not among the options. */
  readonly value = computed(() => {
    const options = this.options();
    return options.some(option => option.id === this.selected())
      ? this.selected()
      : (options[0]?.id ?? ALL);
  });
}
