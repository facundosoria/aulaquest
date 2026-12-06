import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { TechnologyIconComponent } from '../technology-icon/technology-icon.component';
import { TechnologyBlockCode } from '../../data-access/selection-compatibility';
import {
  TechnologyKind,
  TechnologyOption,
  isStandaloneLanguage,
} from '../../data-access/technology-selection.models';

export interface TechnologyToggle {
  readonly id: string;
  readonly checked: boolean;
}

@Component({
  selector: 'app-technology-selector',
  imports: [GenericButtonStyle, GenericIcon, NgTemplateOutlet, TechnologyIconComponent, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <fieldset class="selector" [disabled]="disabled()" [attr.aria-describedby]="hintId">
      <legend class="legend">{{ 'technologySelector.legend' | t }}</legend>
      <ng-content select="[technology-summary]" />
      <p class="hint" [id]="hintId">{{ 'technologySelector.hint' | t }}</p>
      <section class="group" [attr.aria-labelledby]="applicationTitleId">
        <h3 class="group-title" [id]="applicationTitleId">
          {{ 'technologySelector.group.application' | t }}
        </h3>
        <p class="group-hint">{{ 'technologySelector.group.applicationHint' | t }}</p>
        <ul class="options">
          @for (option of applicationOptions(); track option.id) {
            <li>
              <ng-container
                [ngTemplateOutlet]="entry"
                [ngTemplateOutletContext]="{ $implicit: option }"
              />
            </li>
          }
        </ul>
      </section>
      @if (databaseOptions().length) {
        <section class="group" [attr.aria-labelledby]="databaseTitleId">
          <h3 class="group-title" [id]="databaseTitleId">
            {{ 'technologySelector.group.database' | t }}
          </h3>
          <p class="group-hint">{{ 'technologySelector.group.databaseHint' | t }}</p>
          <ul class="options">
            @for (option of databaseOptions(); track option.id) {
              <li>
                <ng-container
                  [ngTemplateOutlet]="entry"
                  [ngTemplateOutletContext]="{ $implicit: option }"
                />
              </li>
            }
          </ul>
        </section>
      }
      <p class="feedback" [id]="feedbackId" aria-live="polite">{{ feedback() }}</p>
    </fieldset>
    <ng-template #entry let-option>
      <button
        genericButton
        variant="quiet"
        type="button"
        class="technology-card"
        [attr.data-kind]="option.kind"
        [class.selected]="isSelected(option)"
        [class.unavailable]="isBlocked(option)"
        [class.excluded]="isExcluded(option) || isSelectionBlocked(option)"
        [attr.aria-pressed]="isSelected(option)"
        [attr.aria-disabled]="isBlocked(option) || isExcluded(option) || isSelectionBlocked(option)"
        [attr.aria-describedby]="feedbackId"
        (focus)="focusedId.set(option.id)"
        (click)="pick(option)"
      >
        <app-technology-icon [technologyId]="option.id" />
        <span class="card-copy">
          <span class="card-name">{{ displayName(option) }}</span>
          <span class="card-role">
            {{ isBlocked(option) ? ('technologySelector.unavailable' | t) : roleName(option) }}
          </span>
        </span>
        <generic-icon
          class="card-state"
          [name]="isBlocked(option) ? 'lock' : 'check'"
          [size]="16"
          label=""
        />
      </button>
    </ng-template>
  `,
  styles: `
    :host {
      display: block;
      container-type: inline-size;
    }
    .selector,
    .group {
      display: grid;
      gap: var(--space-2);
      min-width: 0;
      margin: 0;
      padding: 0;
      border: 0;
    }
    .selector {
      gap: var(--space-3);
    }
    .legend,
    .group-title {
      margin: 0;
      padding: 0;
      color: var(--tpi-text);
      font-weight: 600;
    }
    .group-title {
      font-size: var(--fs-body);
    }
    .hint,
    .group-hint,
    .feedback {
      margin: 0;
      color: var(--tpi-text-secondary);
    }
    .options {
      display: grid;
      grid-template-columns: repeat(3, minmax(0, 1fr));
      gap: var(--space-2);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .options li {
      min-width: 0;
    }
    .technology-card {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      width: 100%;
      min-height: 60px;
      height: 100%;
      padding: var(--space-2) var(--space-3);
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-md);
      background: var(--tpi-surface);
      color: var(--tpi-text);
      text-align: start;
    }
    .technology-card:hover {
      border-color: var(--tpi-border-strong);
    }
    .technology-card[data-kind='backend'] {
      --card-accent: var(--tpi-danger);
    }
    .technology-card[data-kind='frontend'] {
      --card-accent: var(--tpi-primary);
    }
    .technology-card[data-kind='dual'] {
      --card-accent: color-mix(in srgb, var(--tpi-danger) 45%, var(--tpi-primary));
    }
    .technology-card:not(.unavailable):is(
        [data-kind='backend'],
        [data-kind='frontend'],
        [data-kind='dual']
      ) {
      border-color: color-mix(in srgb, var(--card-accent) 45%, var(--tpi-border));
      background: color-mix(in srgb, var(--card-accent) 8%, var(--tpi-surface));
    }
    .technology-card:focus-visible {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 2px;
    }
    .technology-card.selected {
      border-color: var(--card-accent, var(--tpi-primary));
      background: color-mix(
        in srgb,
        var(--card-accent, var(--tpi-primary)) 18%,
        var(--tpi-surface)
      );
    }
    .technology-card.unavailable {
      color: var(--tpi-text-secondary);
      opacity: 1;
      cursor: help;
    }
    .technology-card.excluded {
      color: var(--tpi-text-secondary);
      cursor: not-allowed;
    }
    .technology-card.excluded .card-name {
      color: var(--tpi-text-secondary);
    }
    .technology-card.unavailable app-technology-icon,
    .technology-card.excluded app-technology-icon {
      filter: grayscale(1);
    }
    .card-copy {
      display: grid;
      min-width: 0;
      flex: 1;
      line-height: 1.2;
      /* The kit button does not wrap; a long role (technologySelector.role.INLINE) must, at 320px. */
      white-space: normal;
      overflow-wrap: anywhere;
    }
    .card-name {
      font-weight: 600;
      overflow-wrap: anywhere;
    }
    .card-role {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    .card-state {
      visibility: hidden;
    }
    .selected .card-state,
    .unavailable .card-state {
      visibility: visible;
    }
    .feedback {
      min-height: 2.8em;
    }
    @container (width < 600px) {
      .options {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
    }
    @media (width <= 900px) {
      .options {
        grid-template-columns: minmax(0, 1fr);
      }
    }
  `,
})
export class TechnologySelectorComponent {
  readonly options = input.required<readonly TechnologyOption[]>();
  readonly selection = input<readonly string[]>([]);
  readonly reasons = input<Readonly<Record<string, string | null>>>({});
  readonly disabled = input(false);
  readonly single = input(false);
  readonly unavailable = input<readonly string[]>([]);
  /**
   * Why each technology contradicts the current pick (one that stands alone, a persistence the
   * chosen stack does not carry). The card stays visible, disabled, with that reason: the pick
   * made first wins instead of being replaced silently.
   */
  readonly blocked = input<Readonly<Record<string, TechnologyBlockCode | null>>>({});
  readonly toggled = output<TechnologyToggle>();
  private readonly i18n = inject(I18nPort);
  protected readonly focusedId = signal<string | null>(null);
  protected readonly hintId = 'technology-selector-hint';
  protected readonly feedbackId = 'technology-selector-feedback';
  protected readonly applicationTitleId = 'technology-selector-application';
  protected readonly databaseTitleId = 'technology-selector-database';
  protected readonly applicationOptions = computed(() =>
    this.options().filter(option => !isDatabaseKind(option.kind)),
  );
  private readonly sqlOption = computed(() =>
    this.options().find(option => option.kind === 'neutral'),
  );
  private readonly h2Option = computed(() =>
    this.options().find(option => option.kind === 'persistence'),
  );
  /** H2 has no card of its own while SQL exists: SQL next to Java is the project's database. */
  protected readonly databaseOptions = computed(() =>
    this.options().filter(
      option => isDatabaseKind(option.kind) && !(option.kind === 'persistence' && this.sqlOption()),
    ),
  );
  protected readonly feedback = computed(() => {
    const option = this.options().find(entry => entry.id === this.focusedId());
    if (!option) return '';
    if (this.sqlNeedsJava(option)) return this.i18n.t('technologySelector.sqlNeedsJava');
    if (option.kind === 'neutral' && this.javaProject() && !this.h2Option())
      return this.i18n.t('technologySelector.notOffered');
    if (this.isBlocked(option)) return this.reasonText(this.targetOf(option));
    if (this.isExcluded(option)) return this.i18n.t('technologySelector.sqlExclusive');
    if (this.isSelectionBlocked(option)) return this.blockText(option);
    if (option.kind === 'persistence' && !this.javaProject())
      return this.i18n.t('technologySelector.h2NeedsJava');
    if (option.kind === 'persistence' || this.withJavaProject(option))
      return this.i18n.t('technologySelector.h2Description');
    if (option.kind === 'neutral') {
      // Under a single-language type SQL is the language of the file, never a query on its own.
      return this.i18n.t(
        this.single()
          ? 'technologySelector.sqlInlineDescription'
          : 'technologySelector.sqlDescription',
      );
    }
    return '';
  });
  protected pick(option: TechnologyOption): void {
    this.focusedId.set(option.id);
    if (this.isBlocked(option) || this.isExcluded(option) || this.isSelectionBlocked(option))
      return;
    const checked = !this.isSelected(option);
    const id = checked ? this.targetOf(option).id : this.selectedIdOf(option);
    this.toggled.emit({ id, checked });
  }
  protected isSelected(option: TechnologyOption): boolean {
    return this.selection().includes(this.selectedIdOf(option));
  }
  /**
   * Standalone SQL is chosen alone: every application technology stays off while it is on. A type
   * that takes a single language never excludes one: picking another replaces SQL.
   */
  protected isExcluded(option: TechnologyOption): boolean {
    const sql = this.sqlOption();
    return (
      !this.single() && !!sql && !isDatabaseKind(option.kind) && this.selection().includes(sql.id)
    );
  }
  /** Whether the current pick leaves no room for this entry, whatever the modality: C#, H2. */
  protected isSelectionBlocked(option: TechnologyOption): boolean {
    return this.blocked()[this.targetOf(option).id] != null;
  }
  protected displayName(option: TechnologyOption): string {
    if (option.kind === 'neutral') return this.i18n.t('technologySelector.sqlName');
    if (option.kind === 'persistence') return this.i18n.t('technologySelector.h2Name');
    return option.name;
  }
  protected roleName(option: TechnologyOption): string {
    // A single-language challenge is solved in the browser and never run: what the language would
    // run as (backend, frontend or either) does not apply to it.
    if (this.single() && isStandaloneLanguage(option)) {
      return this.i18n.t('technologySelector.role.INLINE');
    }
    if (option.kind === 'neutral')
      return this.i18n.t(
        this.withJavaProject(option)
          ? 'technologySelector.sqlRoleWithJava'
          : 'technologySelector.sqlRole',
      );
    if (option.kind === 'persistence') return this.i18n.t('technologySelector.h2Role');
    return this.i18n.t(`technologySelector.kind.${option.kind}`);
  }
  protected isBlocked(option: TechnologyOption): boolean {
    if (this.sqlNeedsJava(option)) return true;
    if (option.kind === 'neutral' && this.javaProject() && !this.h2Option()) return true;
    const id = this.targetOf(option).id;
    return (
      (this.reasons()[id] != null || this.unavailable().includes(id)) && !this.isSelected(option)
    );
  }
  /** The catalog entry a click on the card toggles: next to Java, SQL is the H2 persistence. */
  private targetOf(option: TechnologyOption): TechnologyOption {
    const h2 = this.h2Option();
    return option.kind === 'neutral' && h2 && this.javaProject() ? h2 : option;
  }
  /** The entry of the card that is currently ticked, or the one a click would tick. */
  private selectedIdOf(option: TechnologyOption): string {
    const h2 = this.h2Option();
    if (option.kind === 'neutral' && h2 && this.selection().includes(h2.id)) return h2.id;
    return option.id;
  }
  /** Whether the SQL card currently stands for the database of a Java project. */
  private withJavaProject(option: TechnologyOption): boolean {
    return (
      option.kind === 'neutral' &&
      (this.javaProject() || (this.isSelected(option) && this.selectedIdOf(option) !== option.id))
    );
  }
  /**
   * Whether the pick is a Java project, where SQL stands for its H2 database. A single-language
   * type has no project: SQL there is the language of the file, whatever was picked before it.
   */
  private javaProject(): boolean {
    return !this.single() && this.hasJava();
  }
  private hasJava(): boolean {
    return this.options().some(
      option => option.language === 'JAVA' && this.selection().includes(option.id),
    );
  }
  private sqlNeedsJava(option: TechnologyOption): boolean {
    return (
      option.kind === 'neutral' &&
      !this.single() &&
      !this.selection().includes(option.id) &&
      this.selection().length > 0 &&
      !this.hasJava()
    );
  }
  private reasonText(option: TechnologyOption): string {
    const reason = this.reasons()[option.id];
    this.i18n.lang();
    if (reason == null) return this.i18n.t('technologySelector.unavailable');
    if (!reason) return this.i18n.t('technologySelector.notOffered');
    // A reason that is an i18n key (a client-side rule such as the VPCR base languages) is
    // translated here; the free text the backend publishes is shown as it arrived.
    return this.i18n.has(reason) ? this.i18n.t(reason) : reason;
  }
  /** Why the current pick leaves no room for the entry, in words. */
  private blockText(option: TechnologyOption): string {
    const code = this.blocked()[this.targetOf(option).id];
    if (!code) return '';
    const key = `technologySelector.blocks.${code}`;
    return this.i18n.has(key) ? this.i18n.t(key) : this.i18n.t('technologySelector.unavailable');
  }
}
function isDatabaseKind(kind: TechnologyKind): boolean {
  return kind === 'neutral' || kind === 'persistence';
}
