import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDisclosure,
  GenericSelect,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PersonalKeyTerms } from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { CalibrationModelOption } from '../../data-access/calibration-models';
import { PersonalKeyFunding } from '../../data-access/calibration.models';

/**
 * "Calibrar con mi key": pays the calibration run with a model of one of the teacher's own keys.
 * It asks which model, shows the data terms in force and needs them accepted before it emits the
 * funding; it never calls the backend (its page does and tells back a refusal over the terms).
 * Without models of the teacher's keys it renders nothing.
 */
@Component({
  selector: 'app-calibrate-with-key',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericDisclosure,
    GenericSelect,
    TPipe,
  ],
  templateUrl: './calibrate-with-key.component.html',
  styleUrl: './calibrate-with-key.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalibrateWithKeyComponent {
  private readonly i18n = inject(I18nPort);

  /** Models of the teacher's own keys; none hides the whole option. */
  readonly options = input<readonly CalibrationModelOption[]>([]);
  /** Data terms in force, or null while they are not known. */
  readonly terms = input<PersonalKeyTerms | null>(null);
  readonly termsFailed = input(false);
  /** The server refused the terms of the last attempt: they have to be accepted again. */
  readonly termsRefused = input(false);
  /** Rubric, test cases and permission are in place: only then can the run start. */
  readonly ready = input(false);
  /** A start is in flight (this one or the platform's). */
  readonly launching = input(false);
  /** The start in flight is this one (paid with the key), not the platform's. */
  readonly running = input(false);

  readonly launchWithKey = output<PersonalKeyFunding>();
  readonly retryTerms = output<void>();

  protected readonly selectOptions = computed<GenericSelectOption[]>(() =>
    this.options().map(item => ({ value: item.id, label: item.label })),
  );
  /** The model picked; the first one until the teacher chooses another. */
  protected readonly picked = linkedSignal(() => this.options()[0]?.id ?? '');
  /** A new version of the terms, or a refusal over them, asks to accept again. */
  protected readonly accepted = linkedSignal<{ version?: string; refused: boolean }, boolean>({
    source: computed(() => ({ version: this.terms()?.version, refused: this.termsRefused() })),
    computation: (source, previous) =>
      !source.refused && !!previous && previous.source.version === source.version && previous.value,
  });

  protected readonly canLaunch = computed(
    () =>
      this.ready() &&
      !this.launching() &&
      !!this.terms() &&
      this.accepted() &&
      this.options().some(item => item.id === this.picked()),
  );

  protected start(): void {
    const terms = this.terms();
    if (!this.canLaunch() || !terms) {
      return;
    }
    this.launchWithKey.emit({
      personalDeploymentId: this.picked(),
      acceptTermsVersion: terms.version,
    });
  }

  protected readonly acceptLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('courses.aiSettings.personal.terms.accept', {
      version: this.terms()?.version ?? '',
    });
  });
}
