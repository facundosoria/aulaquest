import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCard,
  GenericIcon,
  GenericPopover,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

/**
 * Frame of the professor market lists (Tienda, Metas colaborativas, Subastas): one toolbar card on
 * top of the full-width results. The toolbar puts the search first, then a "Filtros" button that
 * opens the filters in a popover (the same pattern as Participantes), then the section controls.
 * The filters apply as soon as they change; "Listo" only closes the popover.
 *
 * Slots: `[search]` (the search field), `[filters]` (the controls inside the popover), `[toolbar]`
 * (the remaining controls, grouped at the end of the toolbar), and the results.
 */
@Component({
  selector: 'app-manage-market-frame',
  imports: [GenericBadge, GenericButton, GenericCard, GenericIcon, GenericPopover, TPipe],
  template: `
    <section class="results" [attr.aria-label]="resultsLabel()">
      <generic-card class="toolbar-card" padding="sm">
        <div class="toolbar">
          <div class="search">
            <ng-content select="[search]" />
          </div>

          <generic-popover
            [(open)]="filtersOpen"
            [triggerLabel]="filtersButtonLabel()"
            [panelLabel]="filtersLabel()"
            placement="bottom"
            alignment="end"
            [width]="320"
            (opened)="focusFirstFilter()"
          >
            <span popoverTrigger class="filters-trigger">
              <generic-icon name="sliders" [size]="14" label="" />
              {{ 'marketplace.professor.nav.filters' | t }}
              @if (activeFilters() > 0) {
                <generic-badge tone="primary" size="sm">{{ activeFilters() }}</generic-badge>
              }
            </span>

            <div
              #filtersPanel
              class="filters-panel"
              role="group"
              [attr.aria-label]="filtersLabel()"
            >
              <ng-content select="[filters]" />
              <div class="filters-actions">
                <generic-button
                  variant="ghost"
                  size="sm"
                  [disabled]="activeFilters() === 0"
                  (click)="filtersCleared.emit()"
                >
                  {{ 'common.actions.clearFilters' | t }}
                </generic-button>
                <generic-button variant="primary" size="sm" (click)="filtersOpen.set(false)">
                  {{ 'marketplace.professor.nav.filtersDone' | t }}
                </generic-button>
              </div>
            </div>
          </generic-popover>

          <div class="extras">
            <ng-content select="[toolbar]" />
          </div>
        </div>
      </generic-card>
      <ng-content />
    </section>
  `,
  styleUrl: './manage-market-frame.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ManageMarketFrameComponent {
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly filtersPanel = viewChild<ElementRef<HTMLElement>>('filtersPanel');

  /** Accessible name of the filters popover (translated by the caller). */
  readonly filtersLabel = input.required<string>();
  /** Accessible name of the results region (translated by the caller). */
  readonly resultsLabel = input.required<string>();
  /** How many filters of the popover are away from their default. */
  readonly activeFilters = input(0);
  /** The person asked to reset the filters of the popover. */
  readonly filtersCleared = output<void>();

  /** Whether the filters popover is open. */
  readonly filtersOpen = signal(false);

  /** Accessible name of the filters button, with how many filters are on. */
  protected readonly filtersButtonLabel = computed(() => {
    this.i18n.lang();
    const count = this.activeFilters();
    return count > 0
      ? this.i18n.t('marketplace.professor.nav.filtersActive', { count })
      : this.i18n.t('marketplace.professor.nav.filters');
  });

  /**
   * The kit focuses the panel when it opens; the keyboard goes on to the first filter instead (the
   * picked option of a radio group), so the arrow keys work at once (#14228).
   */
  protected focusFirstFilter(): void {
    afterNextRender(
      () => {
        const panel = this.filtersPanel()?.nativeElement;
        const radio = panel?.querySelector<HTMLInputElement>('input[type="radio"]:checked');
        const first = panel?.querySelector<HTMLElement>(
          'input:not(:disabled), select:not(:disabled), button:not(:disabled)',
        );
        (radio ?? first)?.focus({ preventScroll: true });
      },
      { injector: this.injector },
    );
  }
}
