import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, Subject, catchError, forkJoin, of, takeUntil } from 'rxjs';

import { errorCode, userErrorMessage } from '../../../core/http';
import { I18nPort } from '../../../core/i18n';
import { retentionClassOf } from '../../../core/models/llm-retention.model';
import { ToastService } from '../../../core/services/toast.service';
import {
  catalogErrorMessage,
  type CatalogAddKind,
} from '../../../shared/student-keys/ui/student-keys-panel/student-keys-catalog-error';
import type {
  StudentKeysCatalogView,
  StudentKeysFallback,
  StudentKeysModelDraft,
  StudentKeysModelMove,
  StudentKeysModelToggle,
  StudentKeysModelView,
  StudentKeysPanelView,
  StudentKeysProviderDraft,
  StudentKeysProviderOffConfirm,
  StudentKeysProviderToggle,
  StudentKeysProviderView,
  StudentKeysStaleModelView,
} from '../../../shared/student-keys/ui/student-keys-panel/student-keys-panel.types';
import {
  StudentKeyAvailableModel,
  StudentKeyCatalog,
  StudentKeyPolicy,
  StudentKeyPolicyRequest,
} from './student-key-policy.models';
import { StudentKeyPolicyService } from './student-key-policy.service';

const TEACHERS_OFF = 'BYOK_CATALOG_TEACHERS_OFF';

export type StudentKeyPolicyStatus = 'loading' | 'ready' | 'error';

type PolicyModel = StudentKeyPolicyRequest['models'][number];

const EMPTY_VIEW: StudentKeysPanelView = {
  role: 'teacher',
  main: 'off',
  notice: 'off',
  fallback: null,
  providers: [],
  selectedProvider: null,
  models: [],
  busy: false,
  error: null,
  addError: null,
};

/**
 * Course policy for the students' own AI keys, as the teacher's tab needs it: the shared panel
 * view plus one action per control. Every action sends the full list of the course models; the
 * order of the list is the priority inside each provider. The course id is passed on `load` and
 * kept for the later actions, so the screen never guesses it.
 */
@Injectable()
export class StudentKeyPolicyFacade {
  private readonly service = inject(StudentKeyPolicyService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly reads$ = new Subject<void>();

  private courseId: string | null = null;

  readonly status = signal<StudentKeyPolicyStatus>('loading');
  readonly policy = signal<StudentKeyPolicy | null>(null);
  private readonly catalog = signal<StudentKeyCatalog | null>(null);
  private readonly addError = signal<string | null>(null);
  readonly busy = signal(false);
  readonly error = signal<string | null>(null);
  readonly selectedProvider = signal<string | null>(null);
  private readonly pendingOff = signal<StudentKeysProviderOffConfirm | null>(null);

  private readonly available = computed(() =>
    (this.policy()?.availableModels ?? []).filter(model => model.assistedAllowed !== false),
  );

  private readonly main = computed<'on' | 'off' | 'lockedByAgent' | 'lockedByOrg'>(() => {
    const policy = this.policy();
    if (!policy) return 'off';
    if (policy.organizationLockedReason === 'CODE_AGENT_OFF') return 'lockedByAgent';
    // A missing flag reads as on, like the profile model does.
    if (policy.organizationEnabled === false) return 'lockedByOrg';
    return policy.practiceMode !== 'SYSTEM_ONLY' ? 'on' : 'off';
  });

  readonly view = computed<StudentKeysPanelView>(() => {
    this.i18n.lang();
    const policy = this.policy();
    if (!policy) return { ...EMPTY_VIEW, error: this.error() };

    const main = this.main();
    const providers = this.providersOf(policy);
    const selected =
      providers.find(provider => provider.id === this.selectedProvider()) ??
      providers.find(provider => provider.enabled) ??
      providers[0];
    const courseOn = main === 'on';
    const catalogModels = new Set((this.catalog()?.models ?? []).map(model => model.deploymentId));
    const pinned = policy.models.filter(model => model.valid !== false);
    const onlyCourseModel = pinned.length === 1 ? pinned[0]?.deploymentId : undefined;
    const models = selected
      ? this.modelsOf(policy, selected.id, courseOn, onlyCourseModel, catalogModels)
      : [];

    return {
      role: 'teacher',
      main,
      notice: this.noticeOf(),
      fallback: courseOn ? (policy.practiceMode as StudentKeysFallback) : null,
      providers,
      selectedProvider: selected?.id ?? null,
      models,
      busy: this.busy(),
      error: this.error(),
      addError: this.addError(),
      catalog: this.catalogView(),
      providerOffConfirm: this.pendingOff(),
      staleModels: this.staleModelsOf(policy),
    };
  });

  load(courseId: string): void {
    this.courseId = courseId;
    this.reads$.next();
    this.status.set('loading');
    this.error.set(null);
    this.addError.set(null);
    this.read(courseId)
      .pipe(takeUntil(this.reads$), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ policy, catalog }) => this.apply(policy, catalog),
        error: (error: unknown) => {
          this.error.set(userErrorMessage(error, this.i18n));
          this.status.set('error');
        },
      });
  }

  /** The policy and the catalog travel together; a catalog that fails only hides its section. */
  private read(
    courseId: string,
  ): Observable<{ policy: StudentKeyPolicy; catalog: StudentKeyCatalog | null }> {
    return forkJoin({
      policy: this.service.policy(courseId),
      catalog: this.service.catalog(courseId).pipe(catchError(() => of(null))),
    });
  }

  catalogProviderAdded(draft: StudentKeysProviderDraft): void {
    this.catalogAction(courseId => this.service.addCatalogProvider(courseId, draft), 'provider');
  }

  catalogProviderRemoved(providerId: string): void {
    this.catalogAction(
      courseId => this.service.removeCatalogProvider(courseId, providerId),
      'error',
    );
  }

  catalogModelAdded(draft: StudentKeysModelDraft): void {
    this.catalogAction(courseId => this.service.addCatalogModel(courseId, draft), 'model');
  }

  catalogModelRemoved(deploymentId: string): void {
    this.catalogAction(
      courseId => this.service.removeCatalogModel(courseId, deploymentId),
      'error',
    );
  }

  /** Runs a catalog change and reloads policy and catalog, since both list its providers and models. */
  private catalogAction(
    call: (courseId: string) => Observable<unknown>,
    failure: CatalogAddKind | 'error',
  ): void {
    const courseId = this.courseId;
    if (!courseId || this.busy()) return;
    this.reads$.next();
    this.busy.set(true);
    this.error.set(null);
    this.addError.set(null);
    call(courseId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.reloadAfterCatalog(courseId),
        error: (error: unknown) => {
          this.busy.set(false);
          // A removal closes its modal and has no drawer open, so its failure shows in the panel.
          if (failure === 'error') {
            this.error.set(userErrorMessage(error, this.i18n));
            return;
          }
          this.addError.set(
            errorCode(error) === TEACHERS_OFF
              ? this.i18n.t('studentKeys.catalog.teachersOff')
              : (catalogErrorMessage(error, this.i18n, failure) ??
                  userErrorMessage(error, this.i18n)),
          );
        },
      });
  }

  private reloadAfterCatalog(courseId: string): void {
    this.read(courseId)
      .pipe(takeUntil(this.reads$), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ policy, catalog }) => {
          this.busy.set(false);
          this.apply(policy, catalog);
          this.toast.success(this.i18n.t('studentKeys.toast.saved'));
        },
        error: (error: unknown) => {
          this.busy.set(false);
          this.error.set(userErrorMessage(error, this.i18n));
        },
      });
  }

  private catalogView(): StudentKeysCatalogView | undefined {
    const catalog = this.catalog();
    if (!catalog) return undefined;
    return {
      canAdd: catalog.teachersCanAdd,
      known: catalog.known,
      providers: catalog.providers.map(provider => ({
        ...provider,
        models: catalog.models.filter(model => model.provider === provider.provider).length,
      })),
    };
  }

  retry(): void {
    if (this.courseId) this.load(this.courseId);
  }

  mainToggled(enabled: boolean): void {
    const policy = this.policy();
    if (!policy || this.busy() || (this.main() !== 'on' && this.main() !== 'off')) return;
    const current = this.courseModels();
    const models = enabled && current.length === 0 ? this.availableRequests() : current;
    if (enabled && models.length === 0) {
      this.error.set(this.i18n.t('studentKeys.errors.noModels'));
      return;
    }
    const mode = enabled ? 'STUDENT_THEN_SYSTEM' : 'SYSTEM_ONLY';
    this.mutate(mode, models, enabled ? 'studentKeys.toast.mainOn' : 'studentKeys.toast.mainOff');
  }

  fallbackChanged(fallback: StudentKeysFallback): void {
    if (!this.policy() || this.busy()) return;
    this.mutate(fallback, this.courseModels(), 'studentKeys.toast.saved');
  }

  selectProvider(provider: string): void {
    if (provider) this.selectedProvider.set(provider);
  }

  providerToggled(toggle: StudentKeysProviderToggle): void {
    const policy = this.policy();
    if (!policy || this.busy() || !toggle.provider) return;
    if (toggle.enabled) {
      // Turning on a provider with no model to pin would save the same policy and say "saved".
      if (!this.available().some(model => model.provider === toggle.provider)) {
        this.error.set(this.i18n.t('studentKeys.models.providerNeedsModel'));
        return;
      }
      this.saveProvider(toggle.provider, true);
      return;
    }
    const courseId = this.courseId;
    if (!courseId || !policy.models.some(model => model.provider === toggle.provider)) {
      this.saveProvider(toggle.provider, false);
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.service
      .providerImpact(courseId, toggle.provider)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: impact => {
          this.busy.set(false);
          if (impact.primaryCount + impact.backupCount === 0) {
            this.saveProvider(toggle.provider, false);
            return;
          }
          const label =
            this.providersOf(policy).find(provider => provider.id === toggle.provider)?.label ??
            toggle.provider;
          this.pendingOff.set({
            provider: toggle.provider,
            label,
            primary: impact.primaryCount,
            backup: impact.backupCount,
          });
        },
        error: (error: unknown) => {
          this.busy.set(false);
          this.error.set(userErrorMessage(error, this.i18n));
        },
      });
  }

  confirmProviderOff(): void {
    const pending = this.pendingOff();
    if (!pending || this.busy()) return;
    this.pendingOff.set(null);
    this.saveProvider(pending.provider, false);
  }

  cancelProviderOff(): void {
    this.pendingOff.set(null);
  }

  private saveProvider(provider: string, enabled: boolean): void {
    const policy = this.policy();
    if (!policy) return;
    const current = this.courseModels();
    const models = enabled
      ? this.withProvider(current, provider)
      : current.filter(model => model.provider !== provider);
    if (models.length === 0 && policy.practiceMode !== 'SYSTEM_ONLY') {
      this.error.set(this.i18n.t('studentKeys.errors.needOneModel'));
      return;
    }
    this.mutate(policy.practiceMode, models, 'studentKeys.toast.saved');
  }

  modelToggled(toggle: StudentKeysModelToggle): void {
    const policy = this.policy();
    if (!policy || this.busy()) return;
    const current = this.courseModels();
    const models = toggle.enabled
      ? this.withModel(current, toggle.deploymentId)
      : current.filter(model => model.deploymentId !== toggle.deploymentId);
    if (!models) {
      this.error.set(this.i18n.t('studentKeys.errors.modelGone'));
      return;
    }
    if (models.length === 0 && policy.practiceMode !== 'SYSTEM_ONLY') {
      this.error.set(this.i18n.t('studentKeys.errors.needOneModel'));
      return;
    }
    this.mutate(policy.practiceMode, models, 'studentKeys.toast.saved');
  }

  modelMoved(move: StudentKeysModelMove): void {
    const policy = this.policy();
    if (!policy || this.busy()) return;
    const models = [...this.courseModels()];
    const index = models.findIndex(model => model.deploymentId === move.deploymentId);
    if (index < 0) return;
    const provider = models[index].provider;
    let neighbour = index;
    do {
      neighbour += move.direction;
    } while (
      neighbour >= 0 &&
      neighbour < models.length &&
      models[neighbour].provider !== provider
    );
    if (neighbour < 0 || neighbour >= models.length) return;
    [models[index], models[neighbour]] = [models[neighbour], models[index]];
    this.mutate(policy.practiceMode, models, 'studentKeys.toast.saved');
  }

  /** Drops a pinned model the organization no longer enables; the other pinned ones stay. */
  staleModelRemoved(deploymentId: string): void {
    const policy = this.policy();
    if (!policy || this.busy()) return;
    const models = this.courseModels().filter(model => model.deploymentId !== deploymentId);
    if (models.length === 0 && policy.practiceMode !== 'SYSTEM_ONLY') {
      this.error.set(this.i18n.t('studentKeys.errors.needOneModel'));
      return;
    }
    this.mutate(policy.practiceMode, models, 'studentKeys.toast.saved');
  }

  private staleModelsOf(policy: StudentKeyPolicy): readonly StudentKeysStaleModelView[] {
    const labels = new Map<string, string>();
    for (const model of policy.availableModels) {
      if (model.providerLabel && !labels.has(model.provider)) {
        labels.set(model.provider, model.providerLabel);
      }
    }
    return policy.models
      .filter(model => model.valid === false)
      .map(model => ({
        deploymentId: model.deploymentId,
        modelId: model.modelId,
        provider: model.provider,
        providerLabel: labels.get(model.provider) ?? model.provider,
      }));
  }

  private apply(
    policy: StudentKeyPolicy,
    catalog: StudentKeyCatalog | null = this.catalog(),
  ): void {
    this.policy.set(policy);
    this.catalog.set(catalog);
    this.status.set('ready');
    this.error.set(null);
    const providers = this.providersOf(policy);
    const current = this.selectedProvider();
    if (!current || !providers.some(provider => provider.id === current)) {
      this.selectedProvider.set(
        providers.find(provider => provider.enabled)?.id ?? providers[0]?.id ?? null,
      );
    }
  }

  private mutate(
    practiceMode: StudentKeyPolicyRequest['practiceMode'],
    models: readonly PolicyModel[],
    successKey: string,
  ): void {
    const courseId = this.courseId;
    if (!courseId) return;
    // A read still in flight would answer with the policy from before this save.
    this.reads$.next();
    this.busy.set(true);
    this.error.set(null);
    const request: StudentKeyPolicyRequest = { practiceMode, models };
    this.service
      .save(courseId, request)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: policy => {
          this.busy.set(false);
          this.apply(policy);
          this.toast.success(this.i18n.t(successKey));
        },
        error: (error: unknown) => {
          this.busy.set(false);
          this.error.set(userErrorMessage(error, this.i18n));
        },
      });
  }

  private noticeOf(): StudentKeysPanelView['notice'] {
    const main = this.main();
    if (main === 'lockedByAgent') return 'agentOff';
    if (main === 'lockedByOrg') return 'orgOff';
    if (main === 'off') return 'off';
    return null;
  }

  private providersOf(policy: StudentKeyPolicy): readonly StudentKeysProviderView[] {
    const available = this.available();
    const pinned = policy.models.filter(model => model.valid !== false);
    const pinnedIds = new Set(pinned.map(model => model.deploymentId));
    const ids: string[] = [];
    for (const model of available) {
      if (!ids.includes(model.provider)) ids.push(model.provider);
    }
    // A catalog provider with no model yet still lists, so the teacher can add its first one.
    const catalogLabels = new Map<string, string>();
    for (const provider of this.catalog()?.providers ?? []) {
      if (!catalogLabels.has(provider.provider))
        catalogLabels.set(provider.provider, provider.label);
      if (!ids.includes(provider.provider)) ids.push(provider.provider);
    }
    return ids.map(id => {
      const providerModels = available.filter(model => model.provider === id);
      return {
        id,
        label:
          providerModels.find(model => model.providerLabel)?.providerLabel ??
          catalogLabels.get(id) ??
          id,
        auth: id === 'chatgpt-codex' ? 'chatgptAccount' : 'apiKey',
        enabled: pinned.some(model => model.provider === id),
        modelsTotal: providerModels.length,
        // Only pinned models the course can still offer, so N never exceeds M.
        modelsEnabled: providerModels.filter(model => pinnedIds.has(model.deploymentId)).length,
      } satisfies StudentKeysProviderView;
    });
  }

  private modelsOf(
    policy: StudentKeyPolicy,
    provider: string,
    courseOn: boolean,
    onlyCourseModel: string | undefined,
    catalogModels: ReadonlySet<string>,
  ): readonly StudentKeysModelView[] {
    const available = this.available().filter(model => model.provider === provider);
    const byDeployment = new Map(available.map(model => [model.deploymentId, model]));
    // A pinned model marked invalid is not offered: the stale list below is where it is removed.
    const course = policy.models.filter(
      model => model.provider === provider && model.valid !== false,
    );
    const courseIds = new Set(course.map(model => model.deploymentId));

    const views: StudentKeysModelView[] = course.map((model, index) => {
      const match = byDeployment.get(model.deploymentId);
      return {
        deploymentId: model.deploymentId,
        modelId: match?.modelId ?? model.modelId,
        enabled: true,
        retentionClass: retentionClassOf(match?.retentionClass),
        accepted: match?.acceptedForAssistedLevels === true,
        needsAcceptance: false,
        probeMode: null,
        position: index + 1,
        removable: catalogModels.has(model.deploymentId),
        lastEnabled: courseOn && onlyCourseModel === model.deploymentId,
      };
    });
    const rest = available
      .filter(model => !courseIds.has(model.deploymentId))
      .map(model => ({
        deploymentId: model.deploymentId,
        modelId: model.modelId,
        enabled: false,
        retentionClass: retentionClassOf(model.retentionClass),
        accepted: model.acceptedForAssistedLevels === true,
        needsAcceptance: false,
        probeMode: null,
        position: null,
        removable: catalogModels.has(model.deploymentId),
        lastEnabled: false,
      }));
    return [...views, ...rest];
  }

  private courseModels(): PolicyModel[] {
    return (this.policy()?.models ?? []).map(model => ({
      provider: model.provider,
      function: model.function,
      deploymentId: model.deploymentId,
    }));
  }

  private availableRequests(): PolicyModel[] {
    return this.available().map(model => this.requestOf(model));
  }

  private requestOf(model: StudentKeyAvailableModel): PolicyModel {
    return {
      provider: model.provider,
      function: model.function,
      deploymentId: model.deploymentId,
    };
  }

  private withProvider(current: readonly PolicyModel[], provider: string): PolicyModel[] {
    const present = new Set(current.map(model => model.deploymentId));
    const additions = this.available()
      .filter(model => model.provider === provider && !present.has(model.deploymentId))
      .map(model => this.requestOf(model));
    return [...current, ...additions];
  }

  /** Adds a model after the last one of its provider; `null` when it is no longer available. */
  private withModel(current: readonly PolicyModel[], deploymentId: string): PolicyModel[] | null {
    if (current.some(model => model.deploymentId === deploymentId)) return [...current];
    const available = this.available().find(model => model.deploymentId === deploymentId);
    if (!available) return null;
    const added = this.requestOf(available);
    const last = current.map(model => model.provider).lastIndexOf(available.provider);
    if (last < 0) return [...current, added];
    return [...current.slice(0, last + 1), added, ...current.slice(last + 1)];
  }
}
