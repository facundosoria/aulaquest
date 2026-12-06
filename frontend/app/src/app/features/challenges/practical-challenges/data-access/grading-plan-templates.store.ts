import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';

import { Subscription } from 'rxjs';

import { I18nPort } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';

import { GradingPlanDocument } from './grading-plan.models';
import {
  GradingPlanTemplate,
  PLAN_TEMPLATE_MAX_COUNT,
  normalizedTemplateName,
  sameTemplateName,
} from './grading-plan-templates.models';
import {
  GradingPlanTemplateError,
  GradingPlanTemplatesService,
} from './grading-plan-templates.service';

/** i18n key of the sentence that explains why a template could not be saved. */
export type TemplateSaveFailure =
  | 'rubricAuthoring.gradingPlan.templates.errors.rejected'
  | 'rubricAuthoring.gradingPlan.templates.errors.notFound'
  | 'rubricAuthoring.gradingPlan.templates.errors.unsupportedLanguage'
  | 'rubricAuthoring.gradingPlan.templates.errors.unexpected';

/**
 * State and requests of the professor's templates for the plan tab. One instance per tab (it is
 * provided by the component), so its requests end with the tab. It only lists the templates of
 * the challenge language; saving with a name the professor already uses replaces that template.
 *
 * Every request is guarded against a second click while it runs, and its flag goes back to
 * `false` on success and on failure.
 */
@Injectable()
export class GradingPlanTemplatesStore {
  private readonly service = inject(GradingPlanTemplatesService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  /** Language of the challenge; nothing is read until it is set. */
  readonly language = signal<string | undefined>(undefined);

  private readonly resource = this.service.list(() => this.language() !== undefined);

  /** The first read is in flight. */
  readonly loading = computed(() => this.resource.isLoading() && !this.resource.hasValue());
  /** The read failed and there is nothing to show. */
  readonly loadFailed = computed(() => !!this.resource.error() && !this.resource.hasValue());
  /** Every template of the professor, in every language: names and the cap count over all. */
  readonly allTemplates = computed<readonly GradingPlanTemplate[]>(() =>
    this.resource.hasValue() ? this.resource.value() : [],
  );
  /** The professor already has the most templates there can be. */
  readonly atCapacity = computed(() => this.allTemplates().length >= PLAN_TEMPLATE_MAX_COUNT);
  /** Templates of the challenge language, by name. A template of another language never shows. */
  readonly templates = computed<readonly GradingPlanTemplate[]>(() => {
    const language = this.language()?.toUpperCase();
    return [...this.allTemplates()]
      .filter(template => template.language.toUpperCase() === language)
      .sort((first, second) => first.name.localeCompare(second.name));
  });

  /** A save or a replace is in flight. */
  readonly saving = signal(false);
  /** Why the last save failed; null while there is nothing to explain. */
  readonly saveFailure = signal<TemplateSaveFailure | null>(null);
  /** Id of the template being deleted. */
  readonly removingId = signal<string | null>(null);

  private saveRequest: Subscription | null = null;
  private removeRequest: Subscription | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.saveRequest?.unsubscribe();
      this.removeRequest?.unsubscribe();
    });
  }

  reload(): void {
    this.resource.reload();
  }

  find(templateId: string): GradingPlanTemplate | undefined {
    return this.templates().find(template => template.templateId === templateId);
  }

  /** The template the professor already has under this name, ignoring case. */
  findByName(name: string): GradingPlanTemplate | undefined {
    return this.templates().find(template => sameTemplateName(template.name, name));
  }

  /**
   * The language of a template in ANOTHER language that already uses this name (names are unique
   * per professor across languages), or null when no such template exists.
   */
  languageOfClash(name: string): string | null {
    const language = this.language()?.toUpperCase();
    const clash = this.allTemplates().find(
      template =>
        sameTemplateName(template.name, name) && template.language.toUpperCase() !== language,
    );
    return clash?.language ?? null;
  }

  clearSaveFailure(): void {
    this.saveFailure.set(null);
  }

  /**
   * Saves `document` under `name`: a new template, or the one the professor already has under
   * that name (the screen has said so before). Does nothing while another save is in flight.
   * @param saved called with the stored template once the backend has answered
   */
  save(
    name: string,
    document: GradingPlanDocument,
    saved: (template: GradingPlanTemplate) => void,
  ): void {
    if (this.saving()) return;
    const clean = normalizedTemplateName(name);
    const existing = this.findByName(clean);
    // A name used in another language, or no room for one more: the screen says so, nothing is sent.
    if (this.languageOfClash(clean) !== null || (!existing && this.atCapacity())) return;
    this.saving.set(true);
    this.saveFailure.set(null);
    const request = existing
      ? this.service.replace(existing.templateId, clean, document)
      : this.service.create(clean, document);
    this.saveRequest = request.subscribe({
      next: template => {
        this.upsert(template);
        this.saving.set(false);
        this.toast.success(
          this.i18n.t('rubricAuthoring.gradingPlan.templates.saved', { name: clean }),
        );
        saved(template);
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.saveFailure.set(this.failureOf(error));
        if (!(error instanceof GradingPlanTemplateError)) return;
        // The list may be stale (another tab, or a name taken in another language): read it again.
        // A template that is gone is forgotten too, so trying again creates it.
        if (error.isRejected) this.resource.reload();
        if (existing && error.isNotFound) this.drop(existing.templateId);
      },
    });
  }

  /**
   * Deletes a template. Does nothing while another delete is in flight.
   * @param settled called with whether the template is gone (a 404 counts: it already was)
   */
  remove(template: GradingPlanTemplate, settled: (gone: boolean) => void): void {
    if (this.removingId() !== null) return;
    this.removingId.set(template.templateId);
    this.removeRequest = this.service.remove(template.templateId).subscribe({
      next: () => {
        this.drop(template.templateId);
        this.removingId.set(null);
        this.toast.success(
          this.i18n.t('rubricAuthoring.gradingPlan.templates.deleted', { name: template.name }),
        );
        settled(true);
      },
      error: (error: unknown) => {
        this.removingId.set(null);
        const gone = error instanceof GradingPlanTemplateError && error.isNotFound;
        if (gone) this.drop(template.templateId);
        this.toast.error(
          this.i18n.t(
            gone
              ? 'rubricAuthoring.gradingPlan.templates.errors.deleteNotFound'
              : 'rubricAuthoring.gradingPlan.templates.errors.deleteFailed',
          ),
        );
        settled(gone);
      },
    });
  }

  /** Never the backend text: each status has the screen's own sentence. */
  private failureOf(error: unknown): TemplateSaveFailure {
    if (error instanceof GradingPlanTemplateError && error.isRejected) {
      return 'rubricAuthoring.gradingPlan.templates.errors.rejected';
    }
    if (error instanceof GradingPlanTemplateError && error.isNotFound) {
      return 'rubricAuthoring.gradingPlan.templates.errors.notFound';
    }
    if (error instanceof GradingPlanTemplateError && error.isUnsupported) {
      return 'rubricAuthoring.gradingPlan.templates.errors.unsupportedLanguage';
    }
    return 'rubricAuthoring.gradingPlan.templates.errors.unexpected';
  }

  /**
   * Edits the list in place only when it is loaded. Writing into a list that failed or is still
   * loading would replace the other templates with this one alone, so it is read again instead.
   */
  private upsert(template: GradingPlanTemplate): void {
    if (!this.resource.hasValue()) {
      this.resource.reload();
      return;
    }
    const rest = this.resource.value().filter(entry => entry.templateId !== template.templateId);
    this.resource.set([...rest, template]);
  }

  private drop(templateId: string): void {
    if (!this.resource.hasValue()) {
      this.resource.reload();
      return;
    }
    this.resource.set(this.resource.value().filter(entry => entry.templateId !== templateId));
  }
}
