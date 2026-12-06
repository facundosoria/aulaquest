import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericIcon,
  GenericIconButton,
  type GenericIconName,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import type { PrerequisiteOption, PrerequisiteSection } from '../../domain/prerequisite-options';

/** One line of the picker: a section (unit or subsection) or a node it holds. */
export interface PrerequisiteRow {
  readonly kind: 'section' | 'node';
  /** Nesting of the row: 0 for a unit, 1 for its nodes and subsections, and so on. */
  readonly depth: number;
  readonly id: string;
  readonly name: string;
  /** Parent path of a section, empty on a node. */
  readonly path: string;
  /** Requiring it would close a cycle: shown, never pickable. */
  readonly blocked: boolean;
  readonly reason?: string;
  /** The section that holds the edited node: never picked nor expanded. */
  readonly self: boolean;
  /** Elements already in the rule inside a section, nested ones included; 0 on a node. */
  readonly inside: number;
  /** Ids of the rows a header discloses: its nodes and its subsections; empty on a node. */
  readonly childIds: readonly string[];
}

/**
 * The elements a node rule can require, listed by unit and subsection and picked the way the map's
 * graph is picked. Sections and subsections are elements of their own: the rule may require a whole
 * section instead of its nodes.
 *
 * Units and subsections fold in both modes, and the state of a fold survives a change of mode:
 * everything starts open.
 *
 * While the caller is selecting (`selecting`):
 *
 * - the arrow of a section is a control of its own: it only folds or unfolds the section, and it is
 *   never part of the pick;
 * - a click on the rest of a section, or on a node, adds the element to the rule or takes it out;
 *   Ctrl / Cmd + click and Enter / Space on the focused row do the same;
 * - the arrows walk the rows, Left / Right fold a section and Esc leaves the pick.
 *
 * Outside that mode the list is read-only: every header still folds on a click, the chosen elements
 * keep their place in the rule and nothing is picked. What is picked always carries the accent
 * outline, its 1-based place and `aria-pressed`, so the pick never depends on colour. The list only
 * paints and reports: the rule belongs to the caller.
 */
@Component({
  selector: 'app-prerequisite-picker',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericBadge,
    GenericButtonStyle,
    GenericIcon,
    GenericIconButton,
    NgTemplateOutlet,
    TPipe,
  ],
  template: `
    <div
      class="tree"
      [class.cards]="cards()"
      role="group"
      [attr.aria-label]="label()"
      (keydown)="onKeydown($event)"
    >
      @if (selecting()) {
        <p class="mode-hint" role="status">
          {{
            (cards()
              ? 'requirementsPicker.tree.cardsHint'
              : 'requirementsPicker.tree.selectingHint'
            ) | t
          }}
        </p>
      }
      @for (row of rows(); track row.id) {
        @if (row.kind === 'section') {
          <div
            class="row section-row"
            [class.subsection-row]="row.depth > 0"
            [class.nested]="row.depth > 0"
            [class.picked]="isPicked(row.id)"
            [class.blocked]="row.blocked || row.self"
            [style.--row-depth]="row.depth"
            [attr.data-depth]="row.depth"
            [attr.data-prerequisite-id]="row.id"
            [attr.id]="rowId(row.id)"
          >
            @if (selecting()) {
              <!--
                The arrow is a control of its own: folding a section never picks it, and picking it
                never folds it.
              -->
              @if (!cards()) {
                <ng-container *ngTemplateOutlet="foldButton; context: { $implicit: row }" />
              }
              <button
                type="button"
                genericButton
                variant="quiet"
                size="sm"
                class="row-body"
                data-prerequisite-row
                [attr.data-prerequisite-id]="row.id"
                [attr.aria-pressed]="isPicked(row.id)"
                [attr.aria-label]="rowLabel(row)"
                [disabled]="row.blocked || row.self"
                (click)="pick(row)"
              >
                <ng-container *ngTemplateOutlet="rowBody; context: { $implicit: row }" />
              </button>
              @if (cards()) {
                <ng-container *ngTemplateOutlet="foldButton; context: { $implicit: row }" />
              }
            } @else {
              <!-- Reading, nothing is picked: the whole header folds, and its text names it. -->
              <button
                type="button"
                genericButton
                variant="quiet"
                size="sm"
                class="row-body fold-body"
                data-prerequisite-fold
                [attr.data-prerequisite-id]="row.id"
                [attr.aria-expanded]="isOpen(row.id)"
                [attr.aria-controls]="controlsOf(row)"
                [disabled]="row.self"
                (click)="toggleOpen(row.id)"
              >
                <span class="fold-icon" aria-hidden="true">
                  <generic-icon [name]="foldIcon(row)" [size]="16" />
                </span>
                <ng-container *ngTemplateOutlet="rowBody; context: { $implicit: row }" />
              </button>
            }
            @if (!cards() && !isOpen(row.id) && row.childIds.length > 0) {
              <!-- How much a fold hides, so a closed section never looks empty. -->
              <generic-badge size="sm" class="row-count">
                {{
                  (row.childIds.length === 1
                    ? 'requirementsPicker.tree.collapsedCountOne'
                    : 'requirementsPicker.tree.collapsedCount'
                  ) | t: { n: row.childIds.length }
                }}
              </generic-badge>
            }
          </div>
        } @else {
          @if (selecting()) {
            <button
              type="button"
              genericButton
              variant="quiet"
              size="sm"
              class="row node-row"
              [class.nested]="row.depth > 0"
              [class.picked]="isPicked(row.id)"
              [class.blocked]="row.blocked || row.self"
              [style.--row-depth]="row.depth"
              [attr.data-depth]="row.depth"
              data-prerequisite-row
              [attr.data-prerequisite-id]="row.id"
              [attr.id]="rowId(row.id)"
              [attr.aria-pressed]="isPicked(row.id)"
              [attr.aria-label]="rowLabel(row)"
              [disabled]="row.blocked || row.self"
              (click)="pick(row)"
            >
              <ng-container *ngTemplateOutlet="rowBody; context: { $implicit: row }" />
            </button>
          } @else {
            <!-- Read-only: the rule is read, not picked, until the mode starts. -->
            <span
              class="row static"
              [class.nested]="row.depth > 0"
              [class.picked]="isPicked(row.id)"
              [class.blocked]="row.blocked || row.self"
              [style.--row-depth]="row.depth"
              [attr.data-depth]="row.depth"
              [attr.id]="rowId(row.id)"
            >
              <ng-container *ngTemplateOutlet="rowBody; context: { $implicit: row }" />
            </span>
          }
        }
      }
    </div>

    <ng-template #foldButton let-row>
      <button
        type="button"
        genericIconButton
        class="fold"
        data-prerequisite-fold
        [attr.data-prerequisite-id]="row.id"
        [attr.aria-expanded]="isOpen(row.id)"
        [attr.aria-controls]="controlsOf(row)"
        [attr.aria-label]="foldLabel(row)"
        [disabled]="row.self"
        (click)="toggleOpen(row.id)"
      >
        <generic-icon [name]="foldIcon(row)" [size]="16" />
      </button>
    </ng-template>

    <ng-template #rowBody let-row>
      @if (cards()) {
        <!-- Figma 2.7b: a check box, the name and what it is; the pick is the tick, not colour. -->
        <span class="check" [class.on]="isPicked(row.id)" aria-hidden="true">
          @if (isPicked(row.id)) {
            <generic-icon name="check" [size]="12" />
          }
        </span>
        <span class="row-text">
          <span class="row-name">{{ row.name }}</span>
          @if (row.blocked) {
            <span class="row-sub row-blocked">
              {{ row.reason || ('requirementsPicker.tree.blocked' | t) }}
            </span>
          } @else {
            <span class="row-sub">{{ cardMeta(row) }}</span>
          }
        </span>
      } @else {
        <span class="row-text">
          <span class="row-head">
            @if (isPicked(row.id)) {
              <!-- The place in the rule and a tick: the pick is never colour only. -->
              <span class="order" aria-hidden="true">{{ orderOf(row.id) }}</span>
              <generic-icon name="check" [size]="14" />
            }
            <span class="row-name">{{ row.name }}</span>
            @if (row.kind === 'section') {
              <generic-badge size="sm" tone="neutral" class="row-tag">
                {{
                  (row.depth === 0
                    ? 'requirementsPicker.tree.unitTag'
                    : 'requirementsPicker.tree.subsectionTag'
                  ) | t
                }}
              </generic-badge>
              @if (row.inside > 0) {
                <generic-badge size="sm" tone="gold">
                  {{ 'requirementsPicker.tree.unitPicked' | t: { n: row.inside } }}
                </generic-badge>
              }
            }
          </span>
          @if (row.kind === 'section' && row.path) {
            <span class="row-note row-path">
              <generic-icon name="folder" [size]="12" />
              <span>{{ row.path }}</span>
            </span>
          }
          @if (row.blocked) {
            <span class="row-note row-reason">
              <generic-icon name="lock" [size]="12" />
              <span>{{ row.reason || ('requirementsPicker.tree.blocked' | t) }}</span>
            </span>
          }
        </span>
      }
    </ng-template>
  `,
  styles: `
    :host {
      display: block;
      /* Height of one line, so a header and the nodes under it line up and every row is a
         comfortable target. */
      --picker-row-height: calc(var(--space-6) + var(--space-1));
      --tree-row-gap: var(--space-1);
      --guide-level-1: color-mix(in srgb, var(--tpi-primary) 75%, var(--tpi-text-secondary));
      --guide-level-2: color-mix(in srgb, var(--tpi-secondary) 75%, var(--tpi-text-secondary));
      --guide-level-3: color-mix(in srgb, var(--tpi-primary) 60%, var(--tpi-text-secondary));
      --guide-level-4: color-mix(in srgb, var(--tpi-secondary) 60%, var(--tpi-text-secondary));
    }
    .tree {
      display: grid;
      gap: var(--tree-row-gap);
      min-width: 0;
      padding: var(--space-2);
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-card);
      background: var(--tpi-surface);
    }
    .mode-hint {
      margin: 0 0 var(--space-1);
      color: var(--tpi-text-secondary);
      font-size: var(--fs-micro);
    }
    /* One line of the tree, indented by its nesting: a node or a subsection hangs from its unit. */
    .row {
      --row-indent: calc(var(--space-2) + var(--space-4) * var(--row-depth, 0));
      --mark-start: 0px;
      --mark-underline: transparent;
      --mark-bar: transparent;
      --mark-tint: transparent;
      --depth-hue: var(--tpi-primary);
      --depth-strength: 4%;
      --row-bg: color-mix(
        in srgb,
        var(--depth-hue) calc(var(--depth-strength) + var(--row-depth, 0) * 2%),
        var(--tpi-surface)
      );
      position: relative;
      display: flex;
      align-items: flex-start;
      justify-content: flex-start;
      gap: var(--space-1);
      width: 100%;
      min-width: 0;
      padding-inline-start: var(--row-indent);
      border: 0;
      border-radius: 0;
      background:
        linear-gradient(var(--mark-underline), var(--mark-underline)) no-repeat left
          var(--mark-start) bottom / calc(100% - var(--mark-start)) 2px,
        linear-gradient(var(--mark-bar), var(--mark-bar)) no-repeat left var(--mark-start) top / 3px
          100%,
        linear-gradient(var(--mark-tint), var(--mark-tint)) no-repeat left var(--mark-start) top /
          calc(100% - var(--mark-start)) 100%,
        var(--row-bg);
      text-align: start;
      white-space: normal;
    }
    .row.nested {
      --mark-start: calc(
        var(--space-2) + var(--space-1) + var(--space-4) * (var(--row-depth, 1) - 1)
      );
    }
    .row[data-depth='1'],
    .row[data-depth='3'] {
      --depth-hue: var(--tpi-secondary);
    }
    /* Continuous guides for every ancestor level (1..depth): each level has its own column and
       colour matching the parent depth, spanning across the row gap without dangling below the
       last descendant. */
    .row.nested::before {
      content: '';
      position: absolute;
      z-index: 1;
      inset-block-start: calc(-1 * var(--tree-row-gap));
      inset-block-end: 0;
      inset-inline-start: calc(var(--space-2) + var(--space-1));
      width: calc(var(--space-4) * var(--row-depth, 1));
      background-image:
        linear-gradient(var(--mark-bar), var(--mark-bar)),
        linear-gradient(var(--guide-level-1), var(--guide-level-1)),
        linear-gradient(var(--guide-level-2), var(--guide-level-2)),
        linear-gradient(var(--guide-level-3), var(--guide-level-3)),
        linear-gradient(var(--guide-level-4), var(--guide-level-4));
      background-repeat: no-repeat;
      background-position:
        calc(var(--space-4) * (var(--row-depth, 1) - 1)) var(--tree-row-gap),
        0 0,
        var(--space-4) 0,
        calc(var(--space-4) * 2) 0,
        calc(var(--space-4) * 3) 0;
      background-size:
        3px calc(100% - var(--tree-row-gap)),
        2px 100%,
        2px 100%,
        2px 100%,
        2px 100%;
      pointer-events: none;
    }
    /* A unit or a subsection reads as a header: heavier text, a slightly stronger depth tint and
       the line that closes it, so it never looks like one more node. */
    .section-row {
      --depth-strength: 9%;
      --mark-underline: var(--tpi-border);
      font-weight: 700;
    }
    .section-row:not(.nested):not(:first-child) {
      margin-block-start: var(--space-1);
    }
    .subsection-row {
      font-size: var(--fs-small);
    }
    /* The fold control of a header while selecting: a square target of its own, next to the row
       that picks. */
    .fold {
      flex: 0 0 auto;
      margin-block-start: var(--space-1);
      border-color: transparent;
      background: transparent;
      color: var(--tpi-text-secondary);
    }
    .fold:hover {
      border-color: transparent;
      background: transparent;
      color: var(--border-highlight);
    }
    /* The text of a row: all of it is one control, either the pick or the fold, and its ring is
       drawn with the border so the kit keeps the outline it uses for focus. */
    .row-body {
      flex: 1 1 auto;
      align-items: flex-start;
      justify-content: flex-start;
      gap: var(--space-2);
      min-width: 0;
      height: auto;
      min-height: var(--picker-row-height);
      padding: var(--space-2);
      border: 0;
      border-radius: 0;
      background: transparent;
      font-weight: inherit;
      font-size: inherit;
      text-align: start;
      white-space: normal;
    }
    .tree:not(.cards) .row-body:hover {
      background: transparent;
    }
    /* Reading, the whole header folds, so its arrow is part of the same control. The slot keeps it
       where the arrow of the same section sits while selecting, when it is a control of its own. */
    .fold-body {
      padding-inline-start: 0;
    }
    .fold-icon {
      display: inline-grid;
      place-items: center;
      flex: 0 0 auto;
      width: var(--picker-row-height);
      height: var(--space-5);
      color: var(--tpi-text-secondary);
    }
    /* A node picks on the whole row, and reading it is plain text. */
    .node-row,
    .row.static {
      min-height: var(--picker-row-height);
      padding-inline-start: calc(var(--row-indent) + var(--space-2));
      padding-inline-end: var(--space-2);
      padding-block: var(--space-2);
      font-weight: 500;
    }
    .node-row {
      height: auto;
    }
    /* Hover and picked marks start at --mark-start (the row's own deepest indent guide, or 0 at
       depth 0), so they never cross or cover outer ancestor guide lines. */
    .tree:not(.cards) .row:not(.blocked):not(.static):hover,
    .tree:not(.cards) .row:not(.blocked):has(.row-body:not(:disabled):hover) {
      --mark-underline: var(--border-highlight);
      --mark-bar: var(--border-highlight);
      --mark-tint: color-mix(in srgb, var(--border-highlight) 8%, transparent);
    }
    .tree:not(.cards) .row-body:focus-visible,
    .tree:not(.cards) .node-row:focus-visible,
    .tree:not(.cards) .fold:focus-visible {
      outline: var(--focus-ring-width, 2px) solid var(--focus-ring-color, var(--tpi-primary));
      outline-offset: -2px;
    }
    /* Blocked and self rows look visibly muted without losing AA contrast from button opacity,
       keep their depth tint, and never show a hover state. */
    .tree:not(.cards) .row-body:disabled,
    .tree:not(.cards) .node-row:disabled {
      opacity: 1;
    }
    .tree:not(.cards) .row.blocked,
    .tree:not(.cards) .row.blocked:hover {
      --row-bg: color-mix(
        in srgb,
        var(--depth-hue) calc(var(--depth-strength) + var(--row-depth, 0) * 2%),
        var(--tpi-surface-subtle)
      );
      color: var(--tpi-text-secondary);
    }
    .tree:not(.cards) .row.blocked .row-name {
      color: var(--tpi-text-secondary);
      font-weight: 500;
    }
    /* The pick reads like the graph's: the accent bar/underline, the number and the tick, never
       colour only. */
    .row.picked {
      --mark-underline: var(--tpi-warning);
      --mark-bar: var(--tpi-warning);
      --mark-tint: color-mix(in srgb, var(--tpi-warning) 14%, transparent);
    }
    .tree:not(.cards) .row.picked:not(.blocked):not(.static):hover,
    .tree:not(.cards) .row.picked:not(.blocked):has(.row-body:not(:disabled):hover) {
      --mark-underline: var(--border-highlight);
      --mark-bar: var(--border-highlight);
      --mark-tint: color-mix(
        in srgb,
        var(--border-highlight) 8%,
        color-mix(in srgb, var(--tpi-warning) 14%, transparent)
      );
    }
    .order {
      display: inline-grid;
      place-items: center;
      flex: 0 0 auto;
      min-width: 1.5em;
      padding: 0 var(--space-1);
      border: 1px solid var(--tpi-warning);
      border-radius: var(--radius-pill);
      background: var(--bg-surface-alt);
      color: var(--tpi-text);
      font-size: var(--fs-micro);
      font-weight: 700;
    }
    .tree:not(.cards) .row-text {
      flex: 1 1 auto;
      gap: var(--space-1);
    }
    .row-head {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-1) var(--space-2);
      min-height: var(--space-5);
      min-width: 0;
    }
    .row-name {
      min-width: 0;
      overflow-wrap: anywhere;
    }
    /* The tag and the notes say what a row is, where it lives and why it cannot be picked. */
    .row-tag {
      flex: 0 0 auto;
    }
    .row-note {
      display: inline-flex;
      align-items: flex-start;
      gap: var(--space-1);
      min-width: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-micro);
      font-weight: 400;
      overflow-wrap: anywhere;
    }
    .row-note generic-icon {
      flex: 0 0 auto;
      margin-block-start: calc(var(--space-1) / 2);
    }
    .row-reason {
      color: var(--tpi-danger);
    }
    .row-count {
      flex: 0 0 auto;
      margin-block-start: var(--space-2);
      margin-inline-end: var(--space-2);
    }
    /* Figma 2.7b–d: every element is a card of its own, nested ones indented under their section,
       the check box first and the arrow at the far end. */
    .tree.cards {
      gap: var(--space-2);
      padding: 0;
      border: 0;
      background: none;
    }
    .tree.cards .mode-hint {
      margin: 0;
      font-size: var(--fs-small);
    }
    .tree.cards .row {
      align-items: center;
      width: auto;
      margin: 0 0 0 calc(var(--space-6) * var(--row-depth, 0));
      padding: 0;
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-card);
      background: var(--tpi-surface-subtle);
      font-weight: 500;
    }
    .tree.cards .row.nested::before {
      display: none;
    }
    .tree.cards .row.picked {
      border-color: var(--tpi-primary);
      background: var(--tpi-surface-subtle);
      box-shadow: inset 0 0 0 1px var(--tpi-primary);
    }
    .tree.cards .row-body,
    .tree.cards .node-row {
      align-items: center;
      gap: var(--space-3);
      padding: var(--space-2) var(--space-3);
    }
    .tree.cards .fold {
      margin-block-start: 0;
      margin-inline-end: var(--space-2);
    }
    .tree.cards .fold-icon {
      height: auto;
    }
    .check {
      display: inline-grid;
      place-items: center;
      flex: 0 0 auto;
      width: 1.125rem;
      height: 1.125rem;
      border: 1.5px solid var(--tpi-text-secondary);
      border-radius: var(--space-1);
      background: var(--tpi-surface);
    }
    .check.on {
      border-color: var(--tpi-primary);
      background: var(--tpi-primary);
      color: var(--on-accent-primary);
    }
    .row-text {
      display: grid;
      min-width: 0;
      text-align: start;
    }
    .row-sub {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-micro);
      font-weight: 400;
    }
    .row-blocked {
      color: var(--tpi-danger);
    }
  `,
})
export class PrerequisitePickerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Sections to draw, in course order, with their nodes and their own subsections. */
  readonly sections = input.required<readonly PrerequisiteSection[]>();
  /** Ids of the elements the rule already requires, in the order they will be saved. */
  readonly selected = input<readonly string[]>([]);
  /** Whether the teacher is choosing: outside it nothing is picked, but every header still folds. */
  readonly selecting = input(false);
  /** Start with every section folded; the node rule starts compact and expands on demand. */
  readonly startCollapsed = input(false);
  /** Accessible name of the whole list. */
  readonly label = input('');
  /** `cards`: the new challenge wizard draws each element as a card with a check box (Figma 2.7b). */
  readonly layout = input<'tree' | 'cards'>('tree');
  protected readonly cards = computed(() => this.layout() === 'cards');

  /** A click, Enter or Space on a row while selecting: the element joins or leaves. */
  readonly toggled = output<string>();
  /** Esc while selecting: the caller drops the pick it owns. */
  readonly cleared = output<void>();

  /**
   * Sections the teacher folded or unfolded by hand, away from the start state (`startCollapsed`).
   * It does not read `sections`: the host rebuilds the tree on every search keystroke and on every
   * store update, and the folds the teacher opened must survive those new arrays.
   */
  private readonly flipped = signal<ReadonlySet<string>>(new Set<string>());

  private readonly orders = computed(
    () => new Map(this.selected().map((id, index) => [id, index + 1])),
  );

  /** Every visible line, flattened depth first: a section, its nodes and then its subsections. */
  readonly rows = computed<readonly PrerequisiteRow[]>(() => {
    const rows: PrerequisiteRow[] = [];
    const visit = (sections: readonly PrerequisiteSection[], depth: number): void => {
      for (const section of sections) {
        const childIds = [
          ...section.nodes.map(node => node.id),
          ...section.sections.map(child => child.element.id),
        ];
        rows.push({
          ...this.rowOf(section.element, 'section', depth),
          inside: this.insideCount(section),
          childIds,
        });
        // The section that holds the edited node is neither required nor expanded.
        if (section.element.self || !this.isOpen(section.element.id)) continue;
        for (const node of section.nodes) rows.push(this.rowOf(node, 'node', depth + 1));
        visit(section.sections, depth + 1);
      }
    };
    visit(this.sections(), 0);
    return rows;
  });

  /** A section starts folded when the host asks for it (nested ones too) and flips on each toggle. */
  isOpen(sectionId: string): boolean {
    const startsOpen = !this.startCollapsed();
    return this.flipped().has(sectionId) ? !startsOpen : startsOpen;
  }

  isPicked(id: string): boolean {
    return this.orders().has(id);
  }

  /** 1-based place of the element in the rule, 0 when it is not part of it. */
  orderOf(id: string): number {
    return this.orders().get(id) ?? 0;
  }

  /** Id of a row, so a header can point at the rows it discloses. */
  rowId(id: string): string {
    return `prerequisite-row-${id}`;
  }

  /** Rows a header discloses right now, or nothing when there is no rendered row to point at. */
  controlsOf(row: PrerequisiteRow): string | null {
    if (!this.isOpen(row.id) || row.childIds.length === 0) return null;
    return row.childIds.map(id => this.rowId(id)).join(' ');
  }

  /** Arrow of the fold: it points at the state the click gives the section. */
  protected foldIcon(row: PrerequisiteRow): GenericIconName {
    if (this.cards()) return this.isOpen(row.id) ? 'arrow-up' : 'arrow-down';
    return this.isOpen(row.id) ? 'arrow-down' : 'arrow-right';
  }

  /** The line under a card: what it is and, on a section, how many elements it holds. */
  protected cardMeta(row: PrerequisiteRow): string {
    const tag = this.i18n.t(
      row.kind === 'node'
        ? 'requirementsPicker.tree.nodeTag'
        : row.depth === 0
          ? 'requirementsPicker.tree.unitTag'
          : 'requirementsPicker.tree.subsectionTag',
    );
    if (row.kind === 'node') return tag;
    const n = row.childIds.length;
    return this.i18n.t(
      n === 1 ? 'requirementsPicker.tree.elementsOne' : 'requirementsPicker.tree.elementsMany',
      { tag, n },
    );
  }

  /**
   * Accessible name of the arrow while selecting, when it is a control of its own and carries no
   * visible text.
   */
  protected foldLabel(row: PrerequisiteRow): string {
    return this.i18n.t(
      this.isOpen(row.id)
        ? 'requirementsPicker.tree.collapseAria'
        : 'requirementsPicker.tree.expandAria',
      { name: row.name },
    );
  }

  /**
   * Accessible name of a node or a section as a pickable element: what it is, where it lives, its
   * place in the rule, whether it can be picked and what a click does with it.
   */
  rowLabel(row: PrerequisiteRow): string {
    const parts = [row.name];
    if (row.path) parts.push(row.path);
    parts.push(
      this.i18n.t(
        row.kind === 'section'
          ? row.depth === 0
            ? 'requirementsPicker.tree.unitTag'
            : 'requirementsPicker.tree.subsectionTag'
          : 'requirementsPicker.tree.nodeTag',
      ),
    );
    const order = this.orderOf(row.id);
    if (order) parts.push(this.i18n.t('requirementsPicker.tree.leafOrder', { n: order }));
    if (row.blocked) parts.push(row.reason ?? this.i18n.t('requirementsPicker.tree.blocked'));
    else parts.push(this.i18n.t('requirementsPicker.tree.pickHint'));
    return parts.join(' · ');
  }

  /** A click on the text of a row, or Enter / Space on it: the element joins or leaves the rule. */
  pick(row: PrerequisiteRow): void {
    if (row.blocked || row.self) return;
    this.toggled.emit(row.id);
  }

  /** Arrows walk the rows, Left / Right fold a section, Home / End go to the ends and Esc leaves. */
  onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      if (!this.selecting()) return;
      event.preventDefault();
      this.cleared.emit();
      return;
    }
    const rows = this.focusables();
    if (rows.length === 0) return;
    const current = rows.indexOf(document.activeElement as HTMLElement);
    let next: number;
    switch (event.key) {
      case 'ArrowDown':
        next = current + 1;
        break;
      case 'ArrowUp':
        next = current < 0 ? rows.length - 1 : current - 1;
        break;
      case 'Home':
        next = 0;
        break;
      case 'End':
        next = rows.length - 1;
        break;
      case 'ArrowLeft':
      case 'ArrowRight':
        this.foldFromKey(event, rows[current]);
        return;
      default:
        return;
    }
    event.preventDefault();
    rows[Math.min(Math.max(next, 0), rows.length - 1)].focus();
  }

  private rowOf(
    option: PrerequisiteOption,
    kind: 'section' | 'node',
    depth: number,
  ): PrerequisiteRow {
    return {
      kind,
      depth,
      id: option.id,
      name: option.name,
      path: option.path,
      blocked: option.blocked,
      reason: option.reason,
      self: option.self ?? false,
      inside: 0,
      childIds: [],
    };
  }

  /** Elements of the rule inside a section, its subsections included, whether they are open or not. */
  private insideCount(section: PrerequisiteSection): number {
    const own =
      (this.isPicked(section.element.id) ? 1 : 0) +
      section.nodes.filter(node => this.isPicked(node.id)).length;
    return own + section.sections.reduce((total, child) => total + this.insideCount(child), 0);
  }

  /** Every control the arrows walk, in the order they are drawn: the folds and the pickable rows. */
  private focusables(): HTMLElement[] {
    return Array.from(
      this.host.nativeElement.querySelectorAll<HTMLElement>(
        '[data-prerequisite-row]:not([disabled]), [data-prerequisite-fold]',
      ),
    );
  }

  /** Left folds what is open, Right unfolds what is closed; on a node it only walks. */
  private foldFromKey(event: KeyboardEvent, focused: HTMLElement | undefined): void {
    const id = focused
      ?.closest<HTMLElement>('[data-prerequisite-id]')
      ?.getAttribute('data-prerequisite-id');
    if (!id) return;
    const row = this.rows().find(candidate => candidate.id === id);
    if (row?.kind !== 'section') return;
    const open = this.isOpen(id);
    if (event.key === 'ArrowLeft' ? !open : open) return;
    event.preventDefault();
    this.toggleOpen(id);
  }

  /** Folding is the same in both modes, so a section keeps its state when the mode changes. */
  toggleOpen(sectionId: string): void {
    const section = this.rows().find(row => row.id === sectionId && row.kind === 'section');
    if (section?.self) return;
    const flipped = new Set(this.flipped());
    if (flipped.has(sectionId)) flipped.delete(sectionId);
    else flipped.add(sectionId);
    this.flipped.set(flipped);
  }
}
