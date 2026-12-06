import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  model,
  output,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericDrawer,
  GenericIconPicker,
  type GenericIconPickerOption,
  GenericIconPickerPreview,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import { ICON_KEYS } from '../../data-access/roadmap/roadmap.models';
import { Icon3dComponent } from '../icon-3d/icon-3d.component';
import type { RoadmapIconKey } from '../icon-3d/icon-3d-geometries';

/**
 * Side panel («Elegí un ícono») for step 1 of the challenge-node wizard. Each icon the teacher
 * tries shows on the page at once (`previewed`) and stays when the panel closes (X, Escape, the
 * backdrop or «Usar este ícono»); only «Cancelar» puts back the icon the panel opened with.
 */
@Component({
  selector: 'app-challenge-icon-drawer',
  imports: [
    GenericButton,
    GenericDrawer,
    GenericIconPicker,
    GenericIconPickerPreview,
    Icon3dComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './challenge-icon-drawer.component.html',
  styleUrl: './challenge-icon-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengeIconDrawerComponent {
  /** Whether the drawer is open; two-way bound by the host. */
  readonly open = model(false);
  /** Catalog icon choices, with `value` as the `IconKey` and an already-translated `label`. */
  readonly options = input.required<GenericIconPickerOption[]>();
  /** Icon key currently saved on the form. */
  readonly value = input.required<string>();

  /** Emits the chosen icon key only when the user confirms with «Usar este ícono». */
  readonly chosen = output<string>();
  /** Emits each icon tried, so the page shows it at once; on a cancel, the one it opened with. */
  readonly previewed = output<string>();

  /** The icon the drawer opened with, put back when it closes without confirming. */
  private readonly original = linkedSignal(() => {
    this.open();
    return untracked(this.value);
  });

  /** Draft selection inside the drawer; resets to `value()` whenever the drawer opens. */
  protected readonly pending = linkedSignal(() => {
    this.open();
    return this.value();
  });

  /** Translated label of the icon currently shown in the preview row. */
  protected readonly pendingLabel = computed(() => {
    const current = this.pending();
    return this.options().find(option => option.value === current)?.label ?? current;
  });

  /** Narrows a generic option value string to a catalog `RoadmapIconKey` for `app-icon-3d`. */
  protected iconKeyOf(value: string): RoadmapIconKey | undefined {
    if (value === 'recovery-heart' || (ICON_KEYS as readonly string[]).includes(value)) {
      return value as RoadmapIconKey;
    }
    return undefined;
  }

  /** Shows the icon tried in the drawer and on the page. */
  protected pick(value: string): void {
    if (!value) return;
    // Read before the page changes `value`: the snapshot is lazy and would take the new icon.
    this.original();
    this.pending.set(value);
    this.previewed.emit(value);
  }

  /** «Cancelar»: closes the drawer and puts back the icon it opened with. */
  protected cancel(): void {
    if (this.pending() !== this.original()) this.previewed.emit(this.original());
    this.open.set(false);
  }

  /** Emits the pending icon key and closes the drawer. */
  protected confirm(): void {
    const selected = this.pending();
    this.chosen.emit(selected);
    this.open.set(false);
  }
}
