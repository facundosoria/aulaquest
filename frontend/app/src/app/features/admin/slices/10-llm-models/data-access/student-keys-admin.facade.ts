import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, forkJoin } from 'rxjs';

import { errorCode } from '../../../../../core/http';
import { I18nPort } from '../../../../../core/i18n';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';

import { catalogErrorMessage } from '../../../../../shared/student-keys/ui/student-keys-panel/student-keys-catalog-error';
import type {
  StudentKeysAcceptance,
  StudentKeysModelMove,
  StudentKeysModelDraft,
  StudentKeysModelToggle,
  StudentKeysPanelView,
  StudentKeysProviderDraft,
  StudentKeysProbeChange,
  StudentKeysProviderToggle,
} from '../../../../../shared/student-keys/ui/student-keys-panel/student-keys-panel.types';
import {
  StudentKeysAdminModel,
  StudentKeysByokProvidersResponse,
  StudentKeysProviderEntry,
  StudentKeysSettings,
} from './student-keys-admin.models';
import { StudentKeysAdminService } from './student-keys-admin.service';

/** The 409 the backend answers when the organization's code agent is off. */
const LOCKED_CODE = 'STUDENT_KEYS_LOCKED_BY_CODE_AGENT';
const CODEX_PROVIDER = 'chatgpt-codex';

/**
 * State of the organization's student keys. It joins the three reads of the Backoffice into the
 * view of the shared panel and sends every change back to llm-service, reloading what the change
 * touched. Failures are shown by the panel, so the requests skip the global toast.
 *
 * A switch or a checkbox of the panel flips itself on the click, before the facade hears of it.
 * So every change shows the requested value at once and puts the saved one back if the save
 * fails: the binding then changes, and the control goes back with it. Writing the same old value
 * again would not move it, because Angular only passes a binding on when its value changes.
 */
@Injectable()
export class StudentKeysAdminFacade {
  private readonly service = inject(StudentKeysAdminService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  private readonly settings = signal<StudentKeysSettings | null>(null);
  private readonly providers = signal<readonly StudentKeysProviderEntry[]>([]);
  private readonly models = signal<readonly StudentKeysAdminModel[]>([]);
  private readonly byok = signal<StudentKeysByokProvidersResponse>({ known: [], providers: [] });
  private readonly selected = signal<string | null>(null);

  readonly busy = signal(false);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly addError = signal<string | null>(null);

  readonly view = computed<StudentKeysPanelView | null>(() => {
    const settings = this.settings();
    if (!settings) return null;
    const selected = this.selected();
    return {
      role: 'admin',
      main: settings.locked ? 'lockedByAgent' : settings.enabled ? 'on' : 'off',
      notice: settings.locked ? 'agentOff' : settings.enabled ? null : 'off',
      fallback: null,
      providers: this.providerViews(),
      selectedProvider: selected,
      models: this.modelViews(selected),
      busy: this.busy(),
      error: this.error(),
      addError: this.addError(),
      catalog: {
        canAdd: true,
        known: this.byok().known,
        providers: this.byok().providers.map(provider => ({
          id: provider.id,
          provider: provider.provider,
          label: provider.label,
          baseUrl: provider.baseUrl,
          knownId: provider.knownId,
          models: provider.models,
          scope: 'ORGANIZATION' as const,
          removable: true,
        })),
      },
      teachersCanAdd: settings.teachersCanAdd,
    };
  });

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    forkJoin({
      settings: this.service.settings(),
      providers: this.service.providers(),
      models: this.service.models(),
      byok: this.service.byokProviders(),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ settings, providers, models, byok }) => {
          this.loading.set(false);
          this.settings.set(settings);
          this.providers.set(providers);
          this.models.set(models);
          this.byok.set(byok);
          this.selectInitialProvider(providers);
        },
        error: (error: unknown) => {
          this.loading.set(false);
          this.error.set(this.messageOf(error));
        },
      });
  }

  retry(): void {
    this.load();
  }

  selectProvider(provider: string): void {
    this.selected.set(provider);
  }

  mainToggled(enabled: boolean): void {
    if (this.busy()) return;
    this.error.set(null);
    this.busy.set(true);
    const saved = this.settings();
    this.settings.set(saved && { ...saved, enabled });
    this.service
      .saveSettings(enabled)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: settings => {
          this.settings.set(settings);
          this.refreshAfterSave(enabled ? 'studentKeys.toast.mainOn' : 'studentKeys.toast.mainOff');
        },
        error: (error: unknown) => {
          this.settings.set(saved);
          this.busy.set(false);
          this.fail(error, true);
        },
      });
  }

  providerToggled(toggle: StudentKeysProviderToggle): void {
    if (this.busy()) return;
    this.error.set(null);
    this.busy.set(true);
    const saved = this.providers();
    this.providers.set(
      saved.map(provider =>
        provider.provider === toggle.provider ? { ...provider, enabled: toggle.enabled } : provider,
      ),
    );
    this.service
      .saveProvider(toggle.provider, toggle.enabled)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: entry => {
          this.providers.update(list =>
            list.map(provider => (provider.provider === entry.provider ? entry : provider)),
          );
          this.refreshAfterSave('studentKeys.toast.saved');
        },
        error: (error: unknown) => {
          this.providers.set(saved);
          this.busy.set(false);
          this.fail(error, true);
        },
      });
  }

  modelToggled(toggle: StudentKeysModelToggle): void {
    this.saveMarks(
      model =>
        model.deploymentId === toggle.deploymentId
          ? { ...model, codeAgentEnabled: toggle.enabled }
          : model,
      'studentKeys.toast.saved',
    );
  }

  acceptanceChanged(change: StudentKeysAcceptance): void {
    this.saveMarks(
      model =>
        model.deploymentId === change.deploymentId
          ? {
              ...model,
              acceptedForAssistedLevels: change.accepted,
              // The PUT drops an accepted model that is off, so accepting also enables it.
              codeAgentEnabled: change.accepted,
            }
          : model,
      'studentKeys.toast.saved',
    );
  }

  probeChanged(change: StudentKeysProbeChange): void {
    // A model that is off has no mark to carry the probe mode.
    if (!this.models().some(m => m.deploymentId === change.deploymentId && m.codeAgentEnabled)) {
      return;
    }
    this.saveMarks(
      model =>
        model.deploymentId === change.deploymentId
          ? { ...model, probeMode: change.probeMode }
          : model,
      'studentKeys.toast.saved',
    );
  }

  /** The admin role never offers the teacher's fallback. */
  fallbackChanged(): void {
    // Only the teacher's course chooses what happens when a student's key fails.
  }

  /** The admin role has no order to change. */
  modelMoved(_move: StudentKeysModelMove): void {
    // Only the teacher's course orders the models of a provider.
  }

  catalogAdd(modelId: string): void {
    if (this.busy()) return;
    this.error.set(null);
    this.addError.set(null);
    this.busy.set(true);
    this.service
      .addCatalogModel(modelId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.reloadAfterCatalog('studentKeys.toast.added', modelId),
        error: (error: unknown) => {
          this.busy.set(false);
          this.addError.set(this.messageOf(error));
          this.reloadSettingsWhenLocked(error);
        },
      });
  }

  providerAdded(draft: StudentKeysProviderDraft): void {
    this.addToCatalog(
      () => this.service.addByokProvider(draft),
      'studentKeys.toast.providerAdded',
      'provider',
    );
  }

  modelAdded(draft: StudentKeysModelDraft): void {
    this.addToCatalog(
      () => this.service.addProviderModel(draft),
      'studentKeys.toast.modelAdded',
      'model',
    );
  }

  providerRemoved(id: string): void {
    if (this.busy()) return;
    this.error.set(null);
    this.busy.set(true);
    this.service
      .removeByokProvider(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.reloadAfterCatalog('studentKeys.toast.providerRemoved', undefined),
        error: (error: unknown) => {
          this.busy.set(false);
          this.fail(error, true);
        },
      });
  }

  teachersCanAddChanged(value: boolean): void {
    const enabled = this.settings()?.enabled;
    if (this.busy() || enabled === undefined) return;
    this.error.set(null);
    this.busy.set(true);
    const saved = this.settings();
    this.settings.set(saved && { ...saved, teachersCanAdd: value });
    this.service
      .saveSettings(enabled, value)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: settings => {
          this.settings.set(settings);
          this.busy.set(false);
          this.toast.success(this.i18n.t('studentKeys.toast.saved'));
        },
        error: (error: unknown) => {
          this.settings.set(saved);
          this.busy.set(false);
          this.fail(error, true);
        },
      });
  }

  catalogRemove(deploymentId: string): void {
    if (this.busy()) return;
    const modelId = this.models().find(model => model.deploymentId === deploymentId)?.modelId;
    this.error.set(null);
    this.busy.set(true);
    this.service
      .removeCatalogModel(deploymentId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.reloadAfterCatalog('studentKeys.toast.removed', modelId),
        error: (error: unknown) => {
          this.busy.set(false);
          this.fail(error, true);
        },
      });
  }

  private addToCatalog(
    request: () => Observable<unknown>,
    toastKey: string,
    kind: 'provider' | 'model',
  ): void {
    if (this.busy()) return;
    this.error.set(null);
    this.addError.set(null);
    this.busy.set(true);
    request()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.reloadAfterCatalog(toastKey, undefined),
        error: (error: unknown) => {
          this.busy.set(false);
          this.addError.set(catalogErrorMessage(error, this.i18n, kind) ?? this.messageOf(error));
          this.reloadSettingsWhenLocked(error);
        },
      });
  }

  private saveMarks(
    change: (model: StudentKeysAdminModel) => StudentKeysAdminModel,
    toastKey: string,
  ): void {
    if (this.busy()) return;
    this.error.set(null);
    this.busy.set(true);
    const saved = this.models();
    const changed = saved.map(change);
    this.models.set(changed);
    const models = changed
      // The PUT replaces every mark and the backend drops the ones with no function on.
      .filter(model => model.codeAgentEnabled)
      .map(model => ({
        deploymentId: model.deploymentId,
        tutorEnabled: false as const,
        codeAgentEnabled: model.codeAgentEnabled,
        acceptedForAssistedLevels: model.acceptedForAssistedLevels,
        probeMode: model.probeMode,
      }));
    this.service
      .saveModels(models)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.refreshAfterSave(toastKey),
        error: (error: unknown) => {
          this.models.set(saved);
          this.busy.set(false);
          this.fail(error, true);
        },
      });
  }

  private refreshAfterSave(toastKey: string): void {
    forkJoin({ models: this.service.models(), providers: this.service.providers() })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ models, providers }) => {
          this.models.set(models);
          this.providers.set(providers);
          this.busy.set(false);
          this.toast.success(this.i18n.t(toastKey));
        },
        error: (error: unknown) => {
          this.busy.set(false);
          this.fail(error, false);
        },
      });
  }

  private reloadAfterCatalog(toastKey: string, model: string | undefined): void {
    forkJoin({
      models: this.service.models(),
      providers: this.service.providers(),
      byok: this.service.byokProviders(),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ models, providers, byok }) => {
          this.models.set(models);
          this.providers.set(providers);
          this.byok.set(byok);
          this.selectInitialProvider(providers);
          this.busy.set(false);
          this.addError.set(null);
          this.toast.success(this.i18n.t(toastKey, { model: model ?? '' }));
        },
        error: (error: unknown) => {
          this.busy.set(false);
          this.fail(error, false);
        },
      });
  }

  private fail(error: unknown, reloadSettings: boolean): void {
    this.error.set(this.messageOf(error));
    if (reloadSettings) this.reloadSettingsWhenLocked(error);
  }

  private reloadSettingsWhenLocked(error: unknown): void {
    if (errorCode(error) !== LOCKED_CODE) return;
    // error-toast-exempt: the 409 it follows is already on screen; a failed refresh keeps that text.
    this.service
      .settings()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ next: settings => this.settings.set(settings) });
  }

  private messageOf(error: unknown): string {
    return error instanceof ApiError ? error.message : this.i18n.t('errors.unexpected');
  }

  private selectInitialProvider(providers: readonly StudentKeysProviderEntry[]): void {
    const current = this.selected();
    if (current && providers.some(provider => provider.provider === current)) return;
    const first = providers.find(provider => provider.enabled) ?? providers[0];
    this.selected.set(first?.provider ?? null);
  }

  private providerViews(): StudentKeysPanelView['providers'] {
    return this.providers().map(provider => ({
      id: provider.provider,
      label: provider.providerLabel || provider.provider,
      auth: provider.provider === CODEX_PROVIDER ? 'chatgptAccount' : 'apiKey',
      enabled: provider.enabled,
      modelsTotal: provider.modelsTotal,
      modelsEnabled: provider.modelsEnabled,
    }));
  }

  private modelViews(provider: string | null): StudentKeysPanelView['models'] {
    if (!provider) return [];
    return this.models()
      .filter(model => model.provider === provider)
      .map(model => {
        const accepted = model.acceptedForAssistedLevels;
        return {
          deploymentId: model.deploymentId,
          modelId: model.modelId,
          enabled: model.codeAgentEnabled,
          retentionClass: model.retentionClass,
          accepted,
          needsAcceptance: model.retentionClass !== 'FORCED_NO_STORE' && !accepted,
          probeMode: provider === CODEX_PROVIDER ? null : model.probeMode,
          position: null,
          lastEnabled: false,
        };
      });
  }
}
