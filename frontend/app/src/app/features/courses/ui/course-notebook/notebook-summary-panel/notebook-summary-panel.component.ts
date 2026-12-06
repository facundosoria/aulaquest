import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDisclosure,
  GenericInput,
  GenericMarkupView,
  GenericReorderItem,
  GenericReorderItemActions,
  GenericReorderList,
  GenericSegmented,
  GenericSegmentedOption,
  GenericTagInput,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  PlanLevel,
  PlanSection,
  SummaryPlan,
  SummaryPlanInput,
} from '../../../data-access/notebook.models';

/** Most sections a plan holds (SDD 22, §5.2). */
export const SUMMARY_PLAN_MAX_SECTIONS = 10;

/** Longest section title the backend keeps (SDD 22, §5.2). */
export const SUMMARY_SECTION_TITLE_MAX = 120;

/** Most items of "Enfocarse en" and "Dejar afuera", and their longest text (SDD 22, §5.2). */
export const SUMMARY_PLAN_MAX_TAGS = 5;
export const SUMMARY_PLAN_TAG_MAX = 120;

/** Why "Crear PDF" cannot be used now; `null` when it can. */
export type SummaryPdfBlocker = 'noPlan' | 'disabled' | 'noSources' | 'busy';

const LEVELS: readonly PlanLevel[] = ['basic', 'intermediate', 'advanced'];

function isPlanLevel(value: string): value is PlanLevel {
  return (LEVELS as readonly string[]).includes(value);
}

/** The body of `PUT .../summary-plan` for a plan with some fields changed. */
export function planInput(plan: SummaryPlan, changes: Partial<SummaryPlanInput>): SummaryPlanInput {
  return {
    title: plan.title,
    goal: plan.goal,
    level: plan.level,
    sections: plan.sections,
    emphasis: plan.emphasis,
    exclude: plan.exclude,
    version: plan.version,
    ...changes,
  };
}

/**
 * The "Resumen" tab of the widened sources panel (SDD 22, D1–D4): the draft of the latest summary
 * and its plan. The student reorders, renames and removes sections here at no cost; content
 * changes go through the chat. "Crear PDF" lives only here (and in `/pdf`): it opens the modal.
 */
@Component({
  selector: 'app-notebook-summary-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDisclosure,
    GenericInput,
    GenericMarkupView,
    GenericReorderItemActions,
    GenericReorderList,
    GenericSegmented,
    GenericTagInput,
    TPipe,
  ],
  templateUrl: './notebook-summary-panel.component.html',
  styleUrl: './notebook-summary-panel.component.css',
})
export class NotebookSummaryPanelComponent {
  private readonly i18n = inject(I18nPort);

  readonly plan = input<SummaryPlan | null>(null);
  readonly summaryVersion = input<number>(1);
  readonly summaryText = input<string>('');
  readonly selectedSourcesCount = input<number>(0);
  readonly pdfEnabled = input<boolean>(true);
  /** A retouch of the plan is on its way: the list waits. */
  readonly saving = input<boolean>(false);
  /** Translation key of why the last retouch did not go through; `null` when none failed. */
  readonly planError = input<string | null>(null);
  /** Chosen sources that are PDFs made from summaries: the panel warns of summing them up again. */
  readonly generatedSelected = input<number>(0);

  readonly planChange = output<SummaryPlanInput>();
  readonly createPdf = output<void>();

  protected readonly maxSections = SUMMARY_PLAN_MAX_SECTIONS;
  protected readonly titleMax = SUMMARY_SECTION_TITLE_MAX;
  protected readonly maxTags = SUMMARY_PLAN_MAX_TAGS;

  protected readonly levelOptions = computed<GenericSegmentedOption[]>(() =>
    LEVELS.map(level => ({
      value: level,
      label: this.i18n.t(`courses.notebook.summary.levels.${level}`),
    })),
  );

  /** The section being renamed and the title typed so far. */
  protected readonly renamingId = signal<string | null>(null);
  protected readonly renameTitle = signal('');

  protected readonly reorderItems = computed<GenericReorderItem<PlanSection>[]>(() =>
    (this.plan()?.sections ?? []).map(section => ({
      id: section.id,
      label: section.title,
      description: this.sectionDescription(section),
      data: section,
    })),
  );

  /** The kit edits plain arrays: copies, so it never touches the plan it was given. */
  protected readonly emphasisTags = computed(() => [...(this.plan()?.emphasis ?? [])]);
  protected readonly excludeTags = computed(() => [...(this.plan()?.exclude ?? [])]);

  protected readonly uncovered = computed(() =>
    (this.plan()?.sections ?? []).filter(section => section.uncovered),
  );

  protected readonly renaming = computed(
    () => this.plan()?.sections.find(section => section.id === this.renamingId()) ?? null,
  );

  protected readonly blocker = computed<SummaryPdfBlocker | null>(() => {
    const plan = this.plan();
    if (plan === null || plan.sections.length === 0) return 'noPlan';
    if (!this.pdfEnabled()) return 'disabled';
    if (this.selectedSourcesCount() === 0) return 'noSources';
    if (this.saving()) return 'busy';
    return null;
  });

  /** The section of a row of the list: the kit types its data as unknown. */
  protected sectionOf(id: string): PlanSection | null {
    return this.plan()?.sections.find(section => section.id === id) ?? null;
  }

  private sectionDescription(section: PlanSection): string {
    const depth = this.i18n.t(`courses.notebook.summary.depth.${section.depth}`);
    const parts = [section.focus, depth];
    if (section.uncovered) parts.push(this.i18n.t('courses.notebook.summary.uncovered'));
    return parts.filter(part => part).join(' · ');
  }

  protected onReorder(items: readonly GenericReorderItem<PlanSection>[]): void {
    const current = this.plan();
    if (!current) return;
    const sections = items
      .map(item => item.data)
      .filter((section): section is PlanSection => section !== undefined);
    this.planChange.emit(planInput(current, { sections }));
  }

  protected onLevelChange(level: string): void {
    const current = this.plan();
    if (!current || current.level === level || !isPlanLevel(level)) return;
    this.planChange.emit(planInput(current, { level }));
  }

  /**
   * "Enfocarse en" or "Dejar afuera" changed: at most five short texts, without repeating one.
   * They only steer the PDF; what the summary says is still asked in the chat.
   */
  protected onTagsChange(field: 'emphasis' | 'exclude', values: readonly string[]): void {
    const current = this.plan();
    if (!current) return;
    const cleaned = [
      ...new Set(values.map(value => value.trim().slice(0, SUMMARY_PLAN_TAG_MAX)).filter(Boolean)),
    ].slice(0, SUMMARY_PLAN_MAX_TAGS);
    if (JSON.stringify(cleaned) === JSON.stringify(current[field])) return;
    this.planChange.emit(planInput(current, { [field]: cleaned }));
  }

  protected startRename(section: PlanSection): void {
    this.renamingId.set(section.id);
    this.renameTitle.set(section.title);
  }

  protected cancelRename(): void {
    this.renamingId.set(null);
  }

  protected saveRename(): void {
    const current = this.plan();
    const id = this.renamingId();
    const title = this.renameTitle().trim();
    if (!current || id === null || title === '') return;
    this.renamingId.set(null);
    const sections = current.sections.map(section =>
      section.id === id ? { ...section, title } : section,
    );
    this.planChange.emit(planInput(current, { sections }));
  }

  /** A plan keeps at least one section: the last one cannot be removed. */
  protected removeSection(section: PlanSection): void {
    const current = this.plan();
    if (!current || current.sections.length <= 1) return;
    if (this.renamingId() === section.id) this.renamingId.set(null);
    const sections = current.sections.filter(item => item.id !== section.id);
    this.planChange.emit(planInput(current, { sections }));
  }
}
