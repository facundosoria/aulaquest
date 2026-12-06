import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericCheckbox,
  GenericInput,
  GenericSkeleton,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  SKILL_INLINE_TOTAL_MAX,
  SKILL_MARKDOWN_MAX,
  SKILL_NAME_MAX,
} from '../../data-access/copilot/copilot.models';
import { CopilotItemEvent, CopilotSkillRow, CopilotSkillsView } from './copilot-items.models';

/**
 * The skills task of the guide: the skills the evaluator will follow. The teacher picks them from
 * the catalog, writes one of their own (name and Markdown), removes any of them, or says "none". In
 * a challenge the skills of the course rule by default (read only, "Heredadas del curso"); picking
 * others replaces them, and "Heredar las del curso" brings them back. It only emits: the page sends
 * each choice as an operation of `PATCH .../draft` and the server decides.
 */
@Component({
  selector: 'app-copilot-skills-task',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericCheckbox,
    GenericInput,
    GenericSkeleton,
    GenericTextarea,
    TPipe,
  ],
  templateUrl: './copilot-skills-task.component.html',
  styleUrl: './copilot-skills-task.component.scss',
})
export class CopilotSkillsTaskComponent {
  readonly view = input.required<CopilotSkillsView>();
  readonly itemEvent = output<CopilotItemEvent>();

  /** "Cambiar": while the course skills rule, shows the picker without deciding anything yet. */
  readonly changing = signal(false);
  /** The inline skill being written. */
  readonly inlineName = signal('');
  readonly inlineMarkdown = signal('');
  /** A translation key with the reason the inline skill cannot be sent; null when it can. */
  readonly inlineError = signal<string | null>(null);
  /** The skill sent and not yet confirmed: the form empties when the draft has it, unless it changed. */
  private readonly sent = signal<{ name: string; markdown: string } | null>(null);

  readonly nameMax = SKILL_NAME_MAX;
  readonly markdownMax = SKILL_MARKDOWN_MAX;
  readonly totalMax = SKILL_INLINE_TOTAL_MAX;

  readonly inheriting = computed(() => this.view().decision === 'INHERIT');
  readonly none = computed(() => this.view().decision === 'SKIP');
  /** The picker shows unless the course skills rule and the teacher has not asked to change them. */
  readonly picking = computed(() => !this.inheriting() || this.changing());
  readonly markdownChars = computed(() => this.inlineMarkdown().length);
  /** Characters of the inline skills with the one being written. */
  readonly totalChars = computed(() => this.view().inlineChars + this.markdownChars());
  readonly overMarkdown = computed(() => this.markdownChars() > SKILL_MARKDOWN_MAX);
  readonly overTotal = computed(() => this.totalChars() > SKILL_INLINE_TOTAL_MAX);
  readonly hasInline = computed(() => this.view().selected.some(row => row.kind === 'inline'));
  readonly selectedKeys = computed(
    () => new Set(this.view().selected.flatMap(row => (row.key === null ? [] : [row.key]))),
  );

  constructor() {
    // The picker only matters while the course skills rule: once the teacher chose others, it stays.
    effect(() => {
      if (!this.inheriting()) untracked(() => this.changing.set(false));
    });
    // The inline form empties when the server accepted the skill (it shows up in the list).
    effect(() => {
      const sent = this.sent();
      if (
        sent !== null &&
        this.view().selected.some(row => row.kind === 'inline' && row.id === sent.name)
      ) {
        untracked(() => {
          // Text typed after sending belongs to another skill: keep it.
          if (
            this.inlineName().trim() === sent.name &&
            this.inlineMarkdown().trim() === sent.markdown
          ) {
            this.inlineName.set('');
            this.inlineMarkdown.set('');
          }
          this.sent.set(null);
        });
      }
    });
  }

  isPicked(key: string): boolean {
    return this.selectedKeys().has(key);
  }

  /** Catalog tick: adds or removes by key. */
  toggle(key: string, checked: boolean): void {
    this.itemEvent.emit(checked ? { type: 'skillSelect', key } : this.removal(key, null));
  }

  remove(row: CopilotSkillRow): void {
    this.itemEvent.emit(
      row.kind === 'catalog' ? this.removal(row.id, null) : this.removal(null, row.id),
    );
  }

  /** Sends the inline skill; the form keeps its text until the draft shows the skill. */
  attach(): void {
    const name = this.inlineName().trim();
    const markdown = this.inlineMarkdown().trim();
    if (name === '') return this.inlineError.set('calibrationCopilot.edit.skillsEmptyName');
    if (name.length > SKILL_NAME_MAX) {
      return this.inlineError.set('calibrationCopilot.edit.skillsNameTooLong');
    }
    if (markdown === '') return this.inlineError.set('calibrationCopilot.edit.skillsEmptyText');
    if (markdown.length > SKILL_MARKDOWN_MAX) {
      return this.inlineError.set('calibrationCopilot.edit.skillsTextTooLong');
    }
    if (this.overTotal()) return this.inlineError.set('calibrationCopilot.edit.skillsTotalTooLong');
    this.inlineError.set(null);
    this.sent.set({ name, markdown });
    this.itemEvent.emit({ type: 'skillAttach', name, markdown });
  }

  setName(value: string): void {
    this.inlineName.set(value);
    this.inlineError.set(null);
  }

  setMarkdown(value: string): void {
    this.inlineMarkdown.set(value);
    this.inlineError.set(null);
  }

  chooseNone(): void {
    this.itemEvent.emit({ type: 'skillsNone' });
  }

  inherit(): void {
    this.itemEvent.emit({ type: 'skillsInherit' });
  }

  reload(): void {
    this.itemEvent.emit({ type: 'skillsReload' });
  }

  private removal(key: string | null, name: string | null): CopilotItemEvent {
    return { type: 'skillRemove', key, name };
  }
}
