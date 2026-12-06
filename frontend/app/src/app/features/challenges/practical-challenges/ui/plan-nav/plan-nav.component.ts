import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  inject,
  input,
  model,
  output,
  signal,
  viewChildren,
} from '@angular/core';

import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../core/format';
import { PlanItem } from '../../data-access/plan-items';
import { MATCH_MEDIA } from '../../data-access/viewport.service';

/** Width at and below which the plan is a plain block and has no collapse toggle (see the CSS). */
const NARROW_QUERY = '(width <= 1000px)';

/**
 * Sidebar "Tu plan": the list of evaluations of the rubric with the share each one takes. The host
 * projects what goes above the list (starting point, who grades) and below it (the total). It
 * collapses to a rail of dots; below 1000px it is a plain block and the toggle is hidden.
 */
@Component({
  selector: 'app-plan-nav',
  imports: [GenericButtonStyle, GenericIcon, TPipe],
  template: `
    <nav
      class="nav"
      [class.nav-collapsed]="shut()"
      [class.nav-readonly]="readOnly()"
      [attr.aria-label]="'rubricAuthoring.plan.title' | t"
    >
      <div class="head">
        @if (!shut()) {
          <span class="title">{{ 'rubricAuthoring.plan.title' | t }}</span>
        }
        <button
          genericButton
          variant="quiet"
          size="sm"
          type="button"
          class="toggle"
          [attr.aria-label]="
            (shut() ? 'rubricAuthoring.plan.expand' : 'rubricAuthoring.plan.collapse') | t
          "
          [attr.aria-expanded]="!shut()"
          (click)="collapsed.set(!collapsed())"
        >
          <generic-icon [name]="shut() ? 'arrow-right' : 'arrow-left'" [size]="16" />
        </button>
      </div>
      @if (shut()) {
        <span class="dots" aria-hidden="true">
          @for (item of allItems(); track item.key) {
            <span
              class="dot"
              [attr.data-tone]="item.tone"
              [class.dot-current]="item.key === selected()"
            ></span>
          }
        </span>
      }
      <div class="body" [hidden]="shut()">
        <ng-content select="[planNavTop]" />
        @for (group of groups(); track $index) {
          <h3 class="group">
            <span class="group-name">{{ group.label }}</span>
            <span class="sr-only">{{ ' · ' }}</span>
            <span class="group-sum">{{ group.weighted }} · {{ format()(group.sum) }} %</span>
          </h3>
          <ul class="list">
            @for (item of group.items; track item.key) {
              <li>
                <button
                  genericButton
                  variant="quiet"
                  type="button"
                  #row
                  class="row"
                  [attr.data-key]="item.key"
                  [attr.data-tone]="item.tone"
                  [attr.aria-current]="item.key === selected() ? 'true' : null"
                  [attr.aria-disabled]="readOnly() ? 'true' : null"
                  [attr.tabindex]="readOnly() ? -1 : null"
                  [attr.data-applicable]="item.applicable"
                  (click)="!readOnly() && selectItem.emit(item.key)"
                >
                  @if (item.share === null) {
                    <span class="prompt-icon" aria-hidden="true">
                      <generic-icon name="bot" [size]="16" />
                    </span>
                  }
                  <span class="main">
                    <span class="line">
                      <span class="name" [attr.title]="nameOf(item)">{{ nameOf(item) }}</span>
                      @if (item.hasIssues) {
                        <span class="flag">
                          <generic-icon name="alert" [size]="12" />
                          {{ 'rubricAuthoring.plan.review' | t }}
                        </span>
                      }
                    </span>
                    @if (item.share !== null) {
                      <span class="weight">
                        <span class="pill">{{ format()(item.share) }} %</span>
                        <span class="track" aria-hidden="true">
                          <span class="fill" [style.width.%]="item.share"></span>
                        </span>
                      </span>
                    }
                    @if (!item.applicable) {
                      <span class="meta">{{ 'rubricAuthoring.plan.notApplicable' | t }}</span>
                    } @else if (item.minimum !== null && item.minimum !== undefined) {
                      <span class="meta">
                        {{
                          'rubricAuthoring.plan.minimumMeta' | t: { value: format()(item.minimum) }
                        }}
                      </span>
                    } @else if (item.count !== undefined) {
                      <span class="meta" [class.meta-missing]="item.count === 0">
                        {{
                          (item.count === 0
                            ? 'rubricAuthoring.plan.noSections'
                            : 'rubricAuthoring.plan.sections'
                          ) | t: { count: item.count }
                        }}
                      </span>
                    }
                  </span>
                </button>
              </li>
            }
          </ul>
        }
        <ng-content select="[planNavBottom]" />
      </div>
    </nav>
  `,
  styleUrl: './plan-nav.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlanNavComponent {
  /** Rows of the plan, in the order they are listed. */
  readonly items = input.required<readonly PlanItem[]>();
  /** Key of the row whose panel is open. */
  readonly selected = input.required<string>();
  /** Already translated name of the group, e.g. "Las corrige el sistema". */
  readonly groupLabel = input.required<string>();
  /** A second group listed under the first (the plan lists system and AI items together). */
  readonly extraItems = input<readonly PlanItem[]>([]);
  readonly extraGroupLabel = input('');
  /** Lists the second group even with no rows yet, e.g. the AI group of a challenge that uses AI. */
  readonly showEmptyExtra = input(false);
  /** Keeps the navigation informative but non-interactive outside the editing view. */
  readonly readOnly = input(false);
  /** Emits the key of the row the person chose. */
  readonly selectItem = output<string>();

  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  /** Writes a percentage with the separators of the active language ("63,64" in Spanish). */
  readonly format = computed(() => {
    return (value: number): string => this.regionalFormat.number(value, '1.0-2');
  });
  /** Whether the person folded the plan into the rail (two-way, so the host can give the width back). */
  readonly collapsed = model(false);
  /** Narrow screens have no toggle, so the list is always open there whatever `collapsed` says. */
  private readonly narrow = signal(false);
  readonly shut = computed(() => this.collapsed() && !this.narrow());

  constructor() {
    const query = inject(MATCH_MEDIA)(NARROW_QUERY);
    if (!query) return;
    this.narrow.set(query.matches);
    const update = (): void => this.narrow.set(query.matches);
    query.addEventListener('change', update);
    inject(DestroyRef).onDestroy(() => query.removeEventListener('change', update));
  }
  /** Every row of every group, in order. */
  readonly allItems = computed(() => [...this.items(), ...this.extraItems()]);
  /** The groups to list, each with its count of weighted rows and the sum of their shares. */
  readonly groups = computed(() =>
    [
      { label: this.groupLabel(), items: this.items() },
      { label: this.extraGroupLabel(), items: this.extraItems() },
    ]
      .filter((group, index) => index === 0 || group.items.length > 0 || this.showEmptyExtra())
      .map(group => ({
        ...group,
        // The instructions row carries no weight and does not count as an evaluation.
        weighted: group.items.filter(item => item.share !== null).length,
        sum:
          Math.round(group.items.reduce((total, item) => total + (item.share ?? 0), 0) * 100) / 100,
      })),
  );

  private readonly rowButtons = viewChildren<ElementRef<HTMLElement>>('row');

  /** Moves the keyboard focus to the row of `key`, e.g. after the row that had it went away. */
  focusItem(key: string): void {
    this.rowButtons()
      .find(row => row.nativeElement.dataset['key'] === key)
      ?.nativeElement.focus();
  }

  /** Name of a row: system areas and the instructions row carry a key, AI criteria free text. */
  nameOf(item: PlanItem): string {
    this.i18n.lang(); // read so the template follows a language change
    if ((item.family === 'system' && !item.literal) || item.key === 'instructions') {
      return this.i18n.t(item.label);
    }
    return item.label || this.i18n.t('rubricAuthoring.plan.untitled');
  }
}
