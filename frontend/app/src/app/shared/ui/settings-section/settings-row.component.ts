import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericBadge, GenericButton, GenericSwitch, Tone } from '@2026-p4-fe/ui';

import { TPipe } from '../../../core/i18n';
import { SettingsSectionComponent } from './settings-section.component';

let nextRowId = 0;

/**
 * One row of an `app-settings-section`: what it is and its state on the left, an action
 * or a switch on the right.
 *
 * - Action: `actionLabel` (`secondary` adds or changes, `ghost` removes). It emits `action`,
 *   or with `editable` it opens the row downwards and the projected `[editor]` appears
 *   with Cancelar and Guardar (`save` / `cancelled`). Call `close()` once saved.
 * - Switch: `switchable` saves on toggle (`switchChange`); if saving fails, set `error`
 *   and put `checked` back.
 * - State: `status` shows a short soft badge before the action.
 */
@Component({
  selector: 'app-settings-row',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge, GenericButton, GenericSwitch, TPipe],
  templateUrl: './settings-row.component.html',
  styleUrl: './settings-row.component.css',
})
export class SettingsRowComponent {
  private readonly section = inject(SettingsSectionComponent, { optional: true });
  private readonly id = `settings-row-${nextRowId++}`;
  private readonly ownOpen = signal(false);

  /** What the row is, e.g. "Correo de respaldo". */
  readonly label = input.required<string>();
  /** Current value or explanation, e.g. the address. */
  readonly description = input('');
  /** Short state shown as a soft badge, e.g. "Segura". */
  readonly status = input('');
  /** Tone of the state badge. */
  readonly statusTone = input<Tone>('neutral');
  /** Text of the action button; no button without it. */
  readonly actionLabel = input('');
  /** `secondary` adds or changes, `ghost` removes. */
  readonly actionVariant = input<'secondary' | 'ghost'>('secondary');
  /** Accessible name of the action when the label alone is ambiguous. */
  readonly actionAriaLabel = input('');
  /** Whether the action opens the row for editing instead of emitting `action`. */
  readonly editable = input(false);
  /** Shows a switch instead of the action. */
  readonly switchable = input(false);
  /** State of the switch. */
  readonly checked = input(false);
  /** Disables the switch or, while editing, the save button. */
  readonly busy = input(false);
  /** Error text shown in the row. */
  readonly error = input('');

  /** The action button was pressed (when not `editable`). */
  readonly action = output<void>();
  /** The switch was toggled. */
  readonly switchChange = output<boolean>();
  /** Guardar was pressed in the open editor. */
  readonly save = output<void>();
  /** The editor was cancelled and closed. */
  readonly cancelled = output<void>();

  /** Whether the editor is open; only one row of a section is open at a time. */
  readonly open = computed(() =>
    this.section ? this.section.openRow() === this.id : this.ownOpen(),
  );

  /** Press on the action: opens the editor or emits `action`. */
  onAction(): void {
    if (!this.editable()) {
      this.action.emit();
      return;
    }
    this.setOpen(!this.open());
  }

  /** Cancelar: closes the editor and tells the parent. */
  onCancel(): void {
    this.close();
    this.cancelled.emit();
  }

  /** Closes the editor, e.g. after a successful save. */
  close(): void {
    this.setOpen(false);
  }

  private setOpen(value: boolean): void {
    if (this.section) this.section.openRow.set(value ? this.id : null);
    else this.ownOpen.set(value);
  }
}
