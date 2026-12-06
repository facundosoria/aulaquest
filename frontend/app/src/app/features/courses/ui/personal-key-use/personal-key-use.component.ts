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
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericDisclosure,
  GenericInput,
  GenericSelect,
  GenericSkeleton,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import {
  FALLBACK_CAP_PERIODS,
  FallbackCapPeriod,
  FunctionMode,
  PERSONAL_KEY_DEACTIVATION_FORBIDDEN,
  PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED,
  PERSONAL_KEY_TERMS_REQUIRED,
  PERSONAL_KEY_USES_WITHOUT_STUDENT_CAP,
  PersonalKeyActivationOptions,
  PersonalKeyStudentCap,
  PersonalKeyTerms,
  EmbeddingReindexEstimate,
} from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { PersonalKeyRow } from '../../data-access/personal-key-row.models';

/** Literal keys, so the i18n checks find every text the period selector and the cap line show. */
const PERIOD_TEXT: Record<FallbackCapPeriod, string> = {
  MONTH: 'courses.aiSettings.personal.studentCap.period_MONTH',
  WEEK: 'courses.aiSettings.personal.studentCap.period_WEEK',
  COURSE: 'courses.aiSettings.personal.studentCap.period_COURSE',
};

/** The contract bounds the cap to `[0, 100000000)`; the screen asks for more than zero. */
const MAX_CAP_USD = 100_000_000;

/**
 * One use of a teacher's personal key in a course (the tutor, or the theory generator): what it
 * runs with now, the model of one of their keys to turn on, and how to go back to the platform.
 * It lives in the drawer of the function's card. Turning a key on asks to accept the data terms
 * and, where a student is behind the use, takes an optional per-student cap; it never calls the
 * backend: its page does, and tells back the code of a refusal in `errorCode`.
 */
@Component({
  selector: 'app-personal-key-use',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericDisclosure,
    GenericInput,
    GenericSelect,
    GenericSkeleton,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './personal-key-use.component.html',
  styleUrl: './personal-key-use.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PersonalKeyUseComponent {
  readonly row = input.required<PersonalKeyRow>();
  /** Chat models of the teacher's keys, the ones recommended for this use first. */
  readonly options = input<GenericSelectOption[]>([]);
  /** The model picked in the selector (a selector value), or empty. */
  readonly picked = input('');
  /** The model of my key the use runs with today (a selector value), or empty. */
  readonly current = input('');
  /** The teacher has at least one personal key. */
  readonly hasKeys = input(false);
  /** True when the personal keys could not be loaded. */
  readonly keysFailed = input(false);
  /** Names of the teacher's keys the provider refused: their models are missing from the list. */
  readonly rejectedKeys = input<readonly string[]>([]);
  readonly busy = input(false);
  /** Translation key of what to say when none of the teacher's models can be turned on. */
  readonly noModelsKey = input('courses.aiSettings.personal.noModels');
  /** The model the platform runs for this use, readable; empty when it is not known here. */
  readonly platformModel = input('');
  readonly effectiveMode = input<FunctionMode | null>(null);
  readonly policySummary = input('');
  readonly policyFallback = input('');
  readonly policyPending = input('');
  /** Models the course runs when this key fails, in order (principal first); empty hides it. */
  readonly fallback = input<readonly string[]>([]);

  /** The models of this use are still being worked out: do not say there are none yet. */
  readonly modelsPending = input(false);

  /** Data terms in force (`GET /personal-keys/terms`), or null while they are not known. */
  readonly terms = input<PersonalKeyTerms | null>(null);
  /** True when the terms could not be loaded: nothing can be turned on without them. */
  readonly termsFailed = input(false);
  /** The teacher manages the course (GESTOR), so they may turn off a key somebody else turned on. */
  readonly isManager = input(false);
  /** Contract code of the last refusal of this use (`LLM_PERSONAL_KEY_*`), or empty. */
  readonly errorCode = input<string | null>(null);

  /** Embedding use: what turning the key on reindexes, or null while it is not known. */
  readonly estimate = input<EmbeddingReindexEstimate | null>(null);
  readonly estimateLoading = input(false);
  /** True when the estimate could not be read: the key is not turned on without it. */
  readonly estimateFailed = input(false);
  /** Embedding use: the dimensions the refused model gave and the ones the index needs. */
  readonly dimensionError = input<{ expected: number; actual: number } | null>(null);

  readonly pick = output<string>();
  /** The model is the picked one; this carries the terms accepted, the cap and the replace OK. */
  readonly activate = output<PersonalKeyActivationOptions>();
  readonly updateCap = output<PersonalKeyStudentCap>();
  readonly retryTerms = output<void>();
  readonly retryEstimate = output<void>();
  readonly deactivate = output<void>();
  readonly probe = output<void>();
  readonly retryKeys = output<void>();

  /** My key is cut by the platform: "Probar" tries it for real and reopens it. */
  readonly suspended = computed(
    () => this.row().state === 'mine' && this.row().activation?.status === 'SUSPENDED',
  );
  /** My key is the one answering right now (not cut or missing its model). */
  readonly mineLive = computed(
    () =>
      this.row().state === 'mine' &&
      (!this.row().activation || this.row().activation?.status === 'ACTIVE'),
  );
  /** The embedding use shows the cost of the reindexing before the key is turned on. */
  readonly isEmbedding = computed(() => this.row().use === 'embedding');
  readonly estimateText = computed(() => {
    const estimate = this.estimate();
    if (!estimate) {
      return '';
    }
    const chunks = this.regionalFormat.number(estimate.chunksToReindex, '1.0-0');
    return estimate.currentModel
      ? this.i18n.t('courses.aiSettings.personal.embeddingEstimate', {
          chunks,
          model: estimate.currentModel,
        })
      : this.i18n.t('courses.aiSettings.personal.embeddingEstimateNoModel', { chunks });
  });
  readonly hasModels = computed(() => this.options().length > 0);

  /** The button that turns my key on, or changes its model, is on screen. */
  readonly showApply = computed(() => this.hasKeys() && this.hasModels() && !this.unchanged());

  /** My key already runs with the picked model: turning it on again would only reload it. */
  readonly unchanged = computed(
    () => this.mineLive() && this.picked() !== '' && this.picked() === this.current(),
  );

  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);

  readonly periodOptions = computed<GenericSelectOption[]>(() =>
    FALLBACK_CAP_PERIODS.map(value => ({ value, label: this.i18n.t(PERIOD_TEXT[value]) })),
  );

  /** Where the refusal of the last attempt asks for something. */
  readonly termsRequired = computed(() => this.errorCode() === PERSONAL_KEY_TERMS_REQUIRED);
  readonly deactivationForbidden = computed(
    () => this.errorCode() === PERSONAL_KEY_DEACTIVATION_FORBIDDEN,
  );

  /** A new version of the terms, or a refusal over them, asks to accept again. */
  readonly accepted = linkedSignal<{ code: string | null; version: string | undefined }, boolean>({
    source: computed(() => ({ code: this.errorCode(), version: this.terms()?.version })),
    computation: (source, previous) =>
      source.code !== PERSONAL_KEY_TERMS_REQUIRED &&
      previous !== undefined &&
      previous.source.version === source.version &&
      previous.value,
  });

  /** The owner already accepted the version in force: changing the model needs no new OK. */
  readonly alreadyAccepted = computed(() => {
    const accepted = this.row().state === 'mine' ? this.row().activation?.termsVersion : null;
    return !!accepted && accepted === this.terms()?.version;
  });
  /** The owner accepted an older version; their activation keeps it, a new one needs the new OK. */
  readonly olderAccepted = computed(() => {
    const accepted = this.row().state === 'mine' ? this.row().activation?.termsVersion : null;
    const current = this.terms()?.version;
    return !!accepted && !!current && accepted !== current;
  });
  readonly acceptedOn = computed(() => {
    const at = this.row().activation?.termsAcceptedAt;
    return at && !Number.isNaN(Date.parse(at)) ? this.regionalFormat.dateTime(at) : '';
  });
  readonly publishedOn = computed(() => {
    const at = this.terms()?.publishedAt;
    return at && !Number.isNaN(Date.parse(at)) ? this.regionalFormat.date(at) : '';
  });
  readonly termsAccepted = computed(() => this.alreadyAccepted() || this.accepted());

  /** The use serves students, so the owner may cap what each of them spends with the key. */
  readonly capApplies = computed(
    () => !PERSONAL_KEY_USES_WITHOUT_STUDENT_CAP.includes(this.row().use),
  );
  /** The owner of the activation edits its cap: nobody else may. */
  readonly ownsActivation = computed(
    () => this.row().state === 'mine' && this.row().activation !== null,
  );
  readonly showCap = computed(
    () => this.capApplies() && this.hasKeys() && (this.showApply() || this.ownsActivation()),
  );
  /** The cap of the activation as the owner sees it today. */
  readonly savedCap = computed<PersonalKeyStudentCap>(
    () => {
      const activation = this.ownsActivation() ? this.row().activation : null;
      const usd = activation?.studentCapUsd ?? null;
      return {
        studentCapUsd: usd,
        studentCapPeriod: usd === null ? null : (activation?.studentCapPeriod ?? 'MONTH'),
      };
    },
    // Every reload of the activations builds the rows again: only a cap that really changed
    // resets the amount and the period the teacher is typing.
    {
      equal: (a, b) =>
        a.studentCapUsd === b.studentCapUsd && a.studentCapPeriod === b.studentCapPeriod,
    },
  );
  /** "Tope actual: USD 5 por mes", or "Sin tope propio". */
  readonly savedCapText = computed(() => {
    const { studentCapUsd, studentCapPeriod } = this.savedCap();
    return studentCapUsd === null || studentCapPeriod === null
      ? this.i18n.t('courses.aiSettings.personal.studentCap.none')
      : this.i18n.t('courses.aiSettings.personal.studentCap.current', {
          amount: this.regionalFormat.number(studentCapUsd, '1.0-2'),
          period: this.i18n.t(PERIOD_TEXT[studentCapPeriod]),
        });
  });
  readonly capAmount = linkedSignal(() => {
    const usd = this.savedCap().studentCapUsd;
    return usd === null ? '' : String(usd);
  });
  readonly capPeriod = linkedSignal<FallbackCapPeriod>(
    () => this.savedCap().studentCapPeriod ?? 'MONTH',
  );
  /** The amount typed: null when empty, NaN when it is not an amount above zero. */
  private readonly capValue = computed<number | null>(() => {
    const text = this.capAmount().trim().replace(',', '.');
    if (text === '') {
      return null;
    }
    const value = Number(text);
    return Number.isFinite(value) && value > 0 && value < MAX_CAP_USD ? value : Number.NaN;
  });
  readonly capInvalid = computed(() => Number.isNaN(this.capValue()));
  /** The cap that goes out: an empty amount is "no cap of my own". */
  private readonly capToSend = computed<PersonalKeyStudentCap>(() => {
    const value = this.capValue();
    return value === null || Number.isNaN(value)
      ? { studentCapUsd: null, studentCapPeriod: null }
      : { studentCapUsd: value, studentCapPeriod: this.capPeriod() };
  });
  readonly capDirty = computed(() => {
    const next = this.capToSend();
    const saved = this.savedCap();
    return (
      next.studentCapUsd !== saved.studentCapUsd || next.studentCapPeriod !== saved.studentCapPeriod
    );
  });
  readonly canSaveCap = computed(
    () => this.ownsActivation() && !this.capInvalid() && this.capDirty() && !this.busy(),
  );

  /** The terms are on screen and accepted, so the key can be turned on. */
  readonly canApply = computed(
    () =>
      !!this.terms() &&
      this.termsAccepted() &&
      !this.capInvalid() &&
      this.picked() !== '' &&
      (!this.isEmbedding() || !!this.estimate()),
  );

  /** Somebody else's key is active in the course: replacing it is asked once, after the refusal. */
  private readonly replaceDismissed = linkedSignal<string | null, boolean>({
    source: this.errorCode,
    computation: () => false,
  });
  readonly confirmingReplace = computed(
    () =>
      this.errorCode() === PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED && !this.replaceDismissed(),
  );

  /** Only a teacher's key answers the function: without one it is unavailable, not the organization's. */
  readonly teacherKeyOnly = computed(() => this.effectiveMode() === 'TEACHER_KEY_ONLY');
  /** What the turn-off button says: under "Solo key del docente" nothing takes over. */
  readonly stopKey = computed(() => {
    if (!this.teacherKeyOnly()) {
      return 'courses.aiSettings.personal.stopOther';
    }
    return this.row().state === 'mine'
      ? 'courses.aiSettings.personal.stopTeacherOnly'
      : 'courses.aiSettings.personal.stopTeacherOnlyOther';
  });

  /** Turning it off: its owner, or whoever manages the course (never the generator of another). */
  readonly canDeactivate = computed(() => {
    const row = this.row();
    return (
      row.state === 'mine' || (row.state === 'other' && this.isManager() && row.use !== 'generator')
    );
  });

  /** "Usar mi key" / "Cambiar modelo": sends the terms version and, if filled, the student cap. */
  applyKey(replace = false): void {
    const terms = this.terms();
    if (!terms) {
      return;
    }
    this.activate.emit({
      acceptTermsVersion: terms.version,
      ...(this.capApplies() ? this.capToSend() : {}),
      ...(replace ? { replace: true } : {}),
    });
  }

  confirmReplace(): void {
    this.applyKey(true);
  }

  dismissReplace(): void {
    this.replaceDismissed.set(true);
  }

  saveCap(): void {
    if (this.canSaveCap()) {
      this.updateCap.emit(this.capToSend());
    }
  }
}
