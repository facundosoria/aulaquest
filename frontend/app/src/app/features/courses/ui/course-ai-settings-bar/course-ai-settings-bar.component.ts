import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
} from '@angular/core';

import { GenericBadge, GenericButton, GenericCallout, GenericSegmented } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

const YES = 'yes';
const NO = 'no';

/**
 * The course AI choices as one line of the calibration hub: "Crear prácticos con IA" and
 * "Habilitar IA en el curso", each a Sí | No. Changing them does not save: while they differ from
 * what is saved, a bar fixed at the bottom offers Descartar and Guardar cambios.
 */
@Component({
  selector: 'app-course-ai-settings-bar',
  imports: [GenericBadge, GenericButton, GenericCallout, GenericSegmented, TPipe],
  templateUrl: './course-ai-settings-bar.component.html',
  styleUrl: './course-ai-settings-bar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseAiSettingsBarComponent {
  private readonly i18n = inject(I18nPort);

  readonly aiEnabled = model.required<boolean>();
  readonly authoringEnabled = model.required<boolean>();
  readonly aiChanged = input(false);
  readonly authoringChanged = input(false);
  readonly locked = input.required<boolean>();
  readonly saving = input(false);
  readonly saved = input(false);
  readonly error = input('');
  /** Why the course cannot be edited; empty when it can. */
  readonly readOnlyReason = input('');
  /** AI is asked for but the course has no active calibration yet. */
  readonly pending = input(false);
  readonly discard = output();
  readonly save = output();

  protected readonly dirty = computed(() => this.aiChanged() || this.authoringChanged());

  protected readonly aiOptions = computed(() => this.options(this.locked()));
  protected readonly authoringOptions = computed(() =>
    this.options(this.locked() || !this.aiEnabled()),
  );

  /** "Cambiaste «Habilitar IA en el curso» y «Crear prácticos con IA»." */
  protected readonly dirtyText = computed(() => {
    this.i18n.lang();
    const names = [
      this.aiChanged() ? this.i18n.t('courses.settings.aiBar.aiLabel') : '',
      this.authoringChanged() ? this.i18n.t('courses.settings.authoringSwitch') : '',
    ].filter(Boolean);
    return this.i18n.t('courses.settings.aiBar.dirty', {
      names: names.join(this.i18n.t('courses.settings.aiBar.and')),
    });
  });

  protected setAi(value: string): void {
    this.aiEnabled.set(value === YES);
    if (value !== YES) this.authoringEnabled.set(false);
  }

  protected setAuthoring(value: string): void {
    if (this.aiEnabled()) this.authoringEnabled.set(value === YES);
  }

  private options(disabled: boolean): { value: string; label: string; disabled: boolean }[] {
    this.i18n.lang();
    return [
      { value: YES, label: this.i18n.t('courses.settings.aiBar.yes'), disabled },
      { value: NO, label: this.i18n.t('courses.settings.aiBar.no'), disabled },
    ];
  }
}
