import { ChangeDetectionStrategy, Component, computed, inject, input, model } from '@angular/core';

import { GenericCheckbox, GenericMascot, GenericSelect } from '@2026-p4-fe/ui';
import type { GenericMascotKind, GenericSelectOption } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { mascotLabel } from '../../../../core/mascot/mascot-label';
import {
  MASCOT_OPTIONS,
  MASCOT_SETTINGS_OFF,
  MascotSettings,
} from '../../../../core/mascot/mascot.models';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';

/**
 * Mascot selector and the three places where it shows. Only the organization admin edits them,
 * in `/admin/settings`; the superadmin does not manage mascots and a new organization starts
 * without one. The selector starts on "no mascot" with every place unchecked; picking a mascot
 * checks every place, and going back to "no mascot" unchecks them. A small box next to the
 * selector shows how the picked mascot looks.
 */
@Component({
  selector: 'app-mascot-settings-fields',
  standalone: true,
  imports: [GenericCheckbox, GenericMascot, GenericSelect, HelpHintComponent, TPipe],
  templateUrl: './mascot-settings-fields.component.html',
  styleUrl: './mascot-settings-fields.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MascotSettingsFieldsComponent {
  private readonly i18n = inject(I18nPort);

  readonly value = model.required<MascotSettings>();
  readonly disabled = input(false);
  /** Off where the surrounding group already carries the help. */
  readonly showHint = input(true);

  protected readonly enabled = computed(() => this.value().mascot !== 'NONE');
  /** The drawing to preview next to the selector, or `null` while there is no mascot. */
  protected readonly preview = computed<GenericMascotKind | null>(() => {
    const mascot = this.value().mascot;
    return mascot === 'NONE' ? null : mascot;
  });
  protected readonly options = computed<GenericSelectOption[]>(() => [
    { value: 'NONE', label: this.i18n.t('mascot.settings.none') },
    ...MASCOT_OPTIONS.map(option => ({
      value: option.kind,
      label: mascotLabel(this.i18n, option),
    })),
  ]);

  protected pick(kind: string): void {
    if (kind === 'NONE') {
      this.value.set(MASCOT_SETTINGS_OFF);
      return;
    }
    const option = MASCOT_OPTIONS.find(candidate => candidate.kind === kind);
    if (!option) return;
    this.value.update(current =>
      current.mascot === 'NONE'
        ? { mascot: option.kind, onSignIn: true, forStudents: true, forStaff: true }
        : { ...current, mascot: option.kind },
    );
  }

  protected setPlace(place: 'onSignIn' | 'forStudents' | 'forStaff', checked: boolean): void {
    this.value.update(current => ({ ...current, [place]: checked }));
  }
}
