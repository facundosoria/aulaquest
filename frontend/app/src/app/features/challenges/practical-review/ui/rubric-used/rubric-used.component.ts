import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import { RubricView } from '../../data-access/attempt-feedback.rules';

/**
 * How the attempt was graded: the rubric snapshot saved with the correction (preset or custom),
 * its weights, the correctness threshold and the active style criteria. `null` is the normal
 * answer for corrections made before the snapshot existed.
 */
@Component({
  selector: 'app-rubric-used',
  imports: [GenericBadge, TPipe],
  templateUrl: './rubric-used.component.html',
  styleUrl: './rubric-used.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RubricUsedComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);

  readonly rubric = input.required<RubricView>();

  /** Name shown as the source of the rubric: the preset, or the base preset of a custom one. */
  readonly baseName = computed(() => {
    const rubric = this.rubric();
    return rubric.presetName
      ? this.version(rubric.presetName, rubric.presetVersion)
      : rubric.profileName
        ? this.version(rubric.profileName, rubric.profileVersion)
        : null;
  });

  readonly profileName = computed(() => {
    const rubric = this.rubric();
    return rubric.mode === 'custom' && rubric.profileName
      ? this.version(rubric.profileName, rubric.profileVersion)
      : null;
  });

  readonly threshold = computed(() => {
    const value = this.rubric().correctnessThreshold;
    return value === null ? null : this.regional.number(value, '1.0-1');
  });

  /** Title of each active style criterion; an id the dictionary does not know shows as it came. */
  readonly styleCheckLabels = computed(() => {
    this.i18n.lang();
    return (this.rubric().styleChecks ?? []).map(check => {
      const key = `rubricAuthoring.style.criteria.${check}.title`;
      return { id: check, label: this.i18n.has(key) ? this.i18n.t(key) : check };
    });
  });

  private version(name: string, version: number | null): string {
    return version === null ? name : `${name} v${version}`;
  }
}
