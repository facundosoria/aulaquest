import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericEmptyState,
  GenericIcon,
  GenericSearchField,
  GenericSelect,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  countPrerequisiteElements,
  filterPrerequisiteSections,
  type PrerequisiteKindFilter,
} from '../../domain/prerequisite-filter';
import type { PrerequisiteSection } from '../../domain/prerequisite-options';
import { PrerequisitePickerComponent } from '../prerequisite-picker/prerequisite-picker.component';

/**
 * What a rule can require, to pick from: a search by name, a filter by section and another by kind
 * (section, subsection or node), and the tree of sections with their nodes. It is the picker of the
 * «Prerrequisitos» step of the node editor, so the pages that ask for a rule look the same.
 *
 * It does not own the choice: the host passes what is picked and hears each click.
 */
@Component({
  selector: 'app-prerequisite-finder',
  imports: [
    GenericButton,
    GenericEmptyState,
    GenericIcon,
    GenericSearchField,
    GenericSelect,
    PrerequisitePickerComponent,
    TPipe,
  ],
  template: `
    <div class="finder" [class.cards]="cards()">
      <generic-search-field
        [label]="'entityEditor.prerequisites.search' | t"
        [placeholder]="'entityEditor.prerequisites.searchPlaceholder' | t"
        [clearLabel]="'common.actions.clearFilters' | t"
        [value]="search()"
        (valueChange)="search.set($event)"
      />

      <div class="filters">
        <generic-select
          [label]="'entityEditor.prerequisites.unitFilter' | t"
          [labelHidden]="cards()"
          [options]="unitOptions()"
          [value]="unit()"
          (valueChange)="unit.set($event || 'all')"
        />
        <generic-select
          [label]="'entityEditor.prerequisites.kindFilter' | t"
          [labelHidden]="cards()"
          [options]="kindOptions()"
          [value]="kind()"
          (valueChange)="setKind($event)"
        />
      </div>

      @if (visibleCount() === 0) {
        @if (cards()) {
          <!-- Figma 2.7c: what was searched, and the way back to the whole list. -->
          <generic-empty-state
            class="empty-box"
            [title]="
              search().trim()
                ? ('entityEditor.prerequisites.emptySearch' | t: { query: search().trim() })
                : ('entityEditor.prerequisites.noMatches' | t)
            "
            [description]="'entityEditor.prerequisites.emptyHint' | t"
          >
            <generic-icon icon name="search" [size]="24" />
            <generic-button action variant="secondary" size="sm" (click)="clearFilters()">
              {{ 'entityEditor.prerequisites.clearSearch' | t }}
            </generic-button>
          </generic-empty-state>
        } @else {
          <p class="empty">{{ 'entityEditor.prerequisites.noMatches' | t }}</p>
          <generic-button variant="ghost" size="sm" (click)="clearFilters()">
            {{ 'entityEditor.prerequisites.clearFilters' | t }}
          </generic-button>
        }
      }
      <!--
        Sections and subsections are picked as elements of their own, besides the nodes. The
        picker stays mounted while a search matches nothing, so the sections the teacher opened
        are still open when the filter is cleared.
      -->
      <div class="tree" [hidden]="visibleCount() === 0">
        <app-prerequisite-picker
          [label]="'entityEditor.rulesPicker.unitsLabel' | t"
          [layout]="layout()"
          [sections]="filtered()"
          [selected]="selected()"
          [selecting]="!readOnly()"
          [startCollapsed]="true"
          (toggled)="!readOnly() && toggled.emit($event)"
        />
      </div>
    </div>
  `,
  styleUrl: './prerequisite-finder.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PrerequisiteFinderComponent {
  private readonly i18n = inject(I18nPort);

  /** The tree of everything the rule can require. */
  readonly sections = input.required<readonly PrerequisiteSection[]>();
  /** Ids of what is picked, nodes and sections together. */
  readonly selected = input<readonly string[]>([]);
  /** A click on an element of the tree: the host adds or drops it. */
  readonly toggled = output<string>();
  /** `cards`: the new challenge wizard (Figma 2.7b–d); search and filters in one row. */
  readonly layout = input<'tree' | 'cards'>('tree');
  /** Read-only inspection: search, filters and expand/collapse work while selection cannot change. */
  readonly readOnly = input(false, { transform: booleanAttribute });
  protected readonly cards = computed(() => this.layout() === 'cards');

  protected readonly search = signal('');
  protected readonly unit = signal('all');
  protected readonly kind = signal<PrerequisiteKindFilter>('all');

  protected readonly unitOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'all', label: this.i18n.t('entityEditor.prerequisites.allUnits') },
      ...this.sections().map(section => ({
        value: section.element.id,
        label: section.element.name,
      })),
    ];
  });

  protected readonly kindOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'all', label: this.i18n.t('entityEditor.prerequisites.allKinds') },
      { value: 'unit', label: this.i18n.t('entityEditor.prerequisites.kinds.unit') },
      { value: 'subsection', label: this.i18n.t('entityEditor.prerequisites.kinds.subsection') },
      { value: 'node', label: this.i18n.t('entityEditor.prerequisites.kinds.node') },
    ];
  });

  protected readonly filtered = computed(() =>
    filterPrerequisiteSections(this.sections(), this.search(), this.unit(), this.kind()),
  );
  protected readonly visibleCount = computed(() => countPrerequisiteElements(this.filtered()));

  protected setKind(value: string): void {
    if (value === 'all' || value === 'unit' || value === 'subsection' || value === 'node') {
      this.kind.set(value);
    }
  }

  protected clearFilters(): void {
    this.search.set('');
    this.unit.set('all');
    this.kind.set('all');
  }
}
