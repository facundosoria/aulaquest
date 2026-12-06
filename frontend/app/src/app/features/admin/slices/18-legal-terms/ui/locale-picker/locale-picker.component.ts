import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericSelect, GenericSelectOption } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';

/**
 * Language picker of the terms screens: the label sits to the left of the select, like one
 * line of a toolbar. The select carries its own accessible name, so the visible label is
 * hidden from assistive technology instead of being read twice.
 */
@Component({
  selector: 'app-locale-picker',
  standalone: true,
  imports: [GenericSelect, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './locale-picker.component.html',
  styleUrl: './locale-picker.component.css',
})
export class LocalePickerComponent {
  readonly options = input.required<GenericSelectOption[]>();
  readonly value = input.required<string>();
  readonly valueChange = output<string>();
}
