import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericCheckbox,
  GenericEmptyState,
  GenericSkeleton,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { valueOr } from '../../../../../../core/http';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import { GLOBAL_SCOPE } from '../../../09-llm-providers/data-access/llm-provider.models';
import { LlmProvidersService } from '../../../09-llm-providers/data-access/llm-providers.service';
import {
  PracticalGraderModel,
  practicalGraderKey,
  practicalGraderListOf,
} from '../../data-access/practical-grader-models.models';
import { PracticalGraderModelsService } from '../../data-access/practical-grader-models.service';

/** Local ONNX embeddings only run inside llm-service: they never grade. */
const LOCAL_EMBEDDINGS = 'onnx-local';

/** One model of the platform that can be marked as admitted for grading. */
interface GraderCandidate extends PracticalGraderModel {
  readonly key: string;
  readonly providerName: string;
}

/**
 * "Apto para corregir": which chat models of the platform teachers may use with their own key to
 * grade practical challenges. An empty list admits any chat model. Same pattern as the BYOK
 * section: the list is a draft that is saved whole.
 */
@Component({
  selector: 'app-practical-grader-models-section',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericCheckbox,
    GenericEmptyState,
    GenericSkeleton,
    GenericTitle,
    RouterLink,
    TPipe,
  ],
  templateUrl: './practical-grader-models-section.component.html',
  styleUrl: './practical-grader-models-section.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PracticalGraderModelsSectionComponent {
  private readonly api = inject(PracticalGraderModelsService);
  private readonly providers = inject(LlmProvidersService);
  private readonly permissions = inject(PermissionsService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  readonly saved = this.api.resource(() => true);
  private readonly cards = this.providers.cardsResource(() => GLOBAL_SCOPE);

  /** Whether the person may change the list (`llm.catalog.write`); else they only read it. */
  readonly canWrite = computed(() => this.permissions.can('manageAiModels'));
  readonly busy = signal(false);
  readonly failed = computed(() => !!this.saved.error() || !!this.cards.error());
  readonly loading = computed(
    () =>
      !this.failed() &&
      ((this.saved.isLoading() && this.saved.value() === undefined) ||
        (this.cards.isLoading() && this.cards.value().length === 0)),
  );

  private readonly savedList = computed(() => practicalGraderListOf(valueOr(this.saved, null)));
  /** The keys the administration left marked; reset whenever the saved list changes. */
  readonly selected = linkedSignal<ReadonlySet<string>>(
    () => new Set(this.savedList().map(practicalGraderKey)),
  );

  /** Registered chat models of the platform, plus any saved one the catalog no longer has. */
  readonly candidates = computed<readonly GraderCandidate[]>(() => {
    const byKey = new Map<string, GraderCandidate>();
    for (const card of valueOr(this.cards, [])) {
      if (card.providerKey === LOCAL_EMBEDDINGS) continue;
      for (const model of card.models) {
        if (model.kind !== 'chat') continue;
        const candidate = {
          providerKey: card.providerKey,
          modelId: model.modelId,
          providerName: card.displayName,
        };
        const key = practicalGraderKey(candidate);
        byKey.set(key, { ...candidate, key });
      }
    }
    for (const model of this.savedList()) {
      const key = practicalGraderKey(model);
      if (!byKey.has(key)) {
        byKey.set(key, { ...model, key, providerName: model.providerKey });
      }
    }
    return [...byKey.values()];
  });

  readonly dirty = computed(() => {
    const saved = new Set(this.savedList().map(practicalGraderKey));
    const current = this.selected();
    return saved.size !== current.size || [...current].some(key => !saved.has(key));
  });

  /** Whether the list is empty, which admits any chat model. */
  readonly admitsAny = computed(() => this.selected().size === 0);

  /**
   * @param key the model to mark or unmark
   * @param checked whether it is admitted for grading
   */
  toggle(key: string, checked: boolean): void {
    this.selected.update(current => {
      const next = new Set(current);
      if (checked) next.add(key);
      else next.delete(key);
      return next;
    });
  }

  retry(): void {
    this.saved.reload();
    this.cards.reload();
  }

  /** The functions panel registered a model: it is a candidate for grading from now on. */
  reloadCards(): void {
    this.cards.reload();
  }

  save(): void {
    if (this.busy() || !this.canWrite() || !this.dirty()) {
      return;
    }
    const chosen = this.selected();
    const models: PracticalGraderModel[] = this.candidates()
      .filter(candidate => chosen.has(candidate.key))
      .map(({ providerKey, modelId }) => ({ providerKey, modelId }));
    this.busy.set(true);
    this.api.save(models).subscribe({
      next: () => {
        this.busy.set(false);
        this.saved.reload();
        this.toast.success(this.i18n.t('admin.llm.functions.practicalGrader.saved'));
      },
      error: () => {
        this.busy.set(false);
        this.toast.error(this.i18n.t('admin.llm.functions.practicalGrader.saveFailed'));
      },
    });
  }
}
