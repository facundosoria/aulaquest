import { LiveAnnouncer } from '@angular/cdk/a11y';
import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  Directive,
  ElementRef,
  TemplateRef,
  computed,
  contentChildren,
  inject,
  input,
  model,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericConfirmModal,
  GenericDashboardGrid,
  GenericDashboardItem,
  GenericDashboardLayoutItem,
  GenericDrawer,
  GenericHomeRole,
  GenericTitle,
  GenericWidgetGrid,
  GenericWidgetLayout,
  GenericWidgetPicker,
  GenericWidgetPickerLabels,
  GenericWidgetPickerOption,
  GenericWidgetPickerSelection,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { homeWidgetsOf, snapLayout, toDashboardItem } from '../../data-access/home-widgets';

/** What a widget template receives: its footprint, whether it is a picker preview, and its ⋮. */
export interface HomeWidgetContext {
  readonly $implicit: GenericWidgetLayout;
  readonly preview: boolean;
  readonly menu: () => void;
}

/** A widget of the home, drawn by the page that owns its data: `<ng-template appHomeWidget="grades" let-size>`. */
@Directive({ selector: 'ng-template[appHomeWidget]', standalone: true })
export class HomeWidgetTemplate {
  readonly id = input.required<string>({ alias: 'appHomeWidget' });
  readonly template = inject<TemplateRef<HomeWidgetContext>>(TemplateRef);

  static ngTemplateContextGuard(
    _dir: HomeWidgetTemplate,
    _ctx: unknown,
  ): _ctx is HomeWidgetContext {
    return true;
  }
}

const KEY = 'homeSummary.widgets';
const LAYOUTS: readonly GenericWidgetLayout[] = ['1x1', '2x1', '1x2', '2x2', '4x1', '4x2'];

/**
 * "Mi resumen": the bento grid of a home. The user adds widgets from a drawer (button or drag),
 * moves them, resizes them while "Cambiar tamaños" is on, and removes them from their ⋮. The page
 * keeps the layout and the data; this only draws the grid around its widget templates.
 */
@Component({
  selector: 'app-home-bento',
  standalone: true,
  imports: [
    GenericButtonStyle,
    GenericConfirmModal,
    GenericDashboardGrid,
    GenericDashboardItem,
    GenericDrawer,
    GenericTitle,
    GenericWidgetGrid,
    GenericWidgetPicker,
    NgTemplateOutlet,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './home-bento.component.html',
  styleUrl: './home-bento.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HomeBentoComponent {
  private readonly i18n = inject(I18nPort);
  private readonly announcer = inject(LiveAnnouncer);

  readonly role = input.required<GenericHomeRole>();
  readonly layout = model.required<readonly GenericDashboardLayoutItem[]>();
  /** One skeleton for the whole board, so the widgets show up together on the first load. */
  readonly loading = input(false);
  /** Widgets of the role this user may not see (for example at-risk without the permission). */
  readonly exclude = input<readonly string[]>([]);

  private readonly templates = contentChildren(HomeWidgetTemplate);
  private readonly addButton = viewChild<ElementRef<HTMLElement>>('addButton');

  protected readonly titleId = computed(() => `${this.role()}-summary-title`);
  protected readonly pickerOpen = signal(false);
  protected readonly resizing = signal(false);
  /** Widget whose removal waits for confirmation. */
  protected readonly removing = signal<string | null>(null);

  private readonly widgets = computed(() =>
    homeWidgetsOf(this.role()).filter(widget => !this.exclude().includes(widget.id)),
  );
  /** The saved layout without the widgets this user may not see. */
  protected readonly shown = computed(() =>
    this.layout().filter(item => this.widgets().some(widget => widget.id === item.id)),
  );

  protected readonly pickerOptions = computed<GenericWidgetPickerOption[]>(() => {
    this.i18n.lang();
    const present = new Set(this.layout().map(item => item.id));
    return this.widgets()
      .filter(widget => !present.has(widget.id))
      .map(widget => ({
        id: widget.id,
        title: this.titleOf(widget.id),
        description: this.i18n.t(`homeSummary.${this.role()}.widgets.${widget.id}.description`),
        sizes: widget.allowedLayouts,
      }));
  });

  protected readonly pickerLabels = computed<GenericWidgetPickerLabels>(() => {
    this.i18n.lang();
    return {
      sizeGroup: (title: string): string => this.i18n.t(`${KEY}.sizeGroup`, { title }),
      sizes: Object.fromEntries(
        LAYOUTS.map(layout => [layout, this.i18n.t(`${KEY}.sizes.${layout}`)]),
      ),
      add: this.i18n.t(`${KEY}.addOne`),
      addFor: (title: string, size: string): string =>
        this.i18n.t(`${KEY}.addFor`, { title, size }),
      empty: this.i18n.t(`${KEY}.allAdded`),
    };
  });

  protected readonly removingTitle = computed(() => {
    const id = this.removing();
    return id ? this.titleOf(id) : '';
  });

  protected titleOf(id: string): string {
    return this.i18n.t(`homeSummary.${this.role()}.widgets.${id}.title`);
  }

  protected templateOf(id: string): TemplateRef<HomeWidgetContext> | null {
    return this.templates().find(template => template.id() === id)?.template ?? null;
  }

  protected contextOf(item: GenericDashboardLayoutItem): HomeWidgetContext {
    return {
      $implicit: `${item.w}x${item.h}` as GenericWidgetLayout,
      preview: false,
      menu: () => this.removing.set(item.id),
    };
  }

  protected previewContext(size: GenericWidgetLayout): HomeWidgetContext {
    return { $implicit: size, preview: true, menu: () => undefined };
  }

  /** Keeps a move or resize, snapped to the footprints each widget allows. */
  protected onLayoutChange(next: readonly GenericDashboardLayoutItem[]): void {
    this.layout.set(
      next.flatMap(item => {
        const widget = this.widgets().find(entry => entry.id === item.id);
        return widget
          ? [toDashboardItem(widget, snapLayout(widget, item.w, item.h), item.x, item.y)]
          : [];
      }),
    );
  }

  /** Adds a widget from the picker (button or drop) under the ones already on the board. */
  protected add(selection: GenericWidgetPickerSelection): void {
    const widget = this.widgets().find(entry => entry.id === selection.id);
    if (!widget || this.layout().some(item => item.id === widget.id)) return;
    const size = selection.size as GenericWidgetLayout;
    const layout = widget.allowedLayouts.includes(size) ? size : widget.layout;
    const bottom = Math.max(0, ...this.layout().map(item => item.y + item.h));
    this.layout.set([...this.layout(), toDashboardItem(widget, layout, 0, bottom)]);
    this.pickerOpen.set(false);
    void this.announcer.announce(this.i18n.t(`${KEY}.added`, { title: this.titleOf(widget.id) }));
  }

  /** The drawer closes on the next tick so the browser captures the drag image first. */
  protected onPickerDragStart(): void {
    setTimeout(() => this.pickerOpen.set(false), 0);
  }

  protected confirmRemove(): void {
    const id = this.removing();
    if (!id) return;
    this.layout.set(this.layout().filter(item => item.id !== id));
    this.removing.set(null);
    void this.announcer.announce(this.i18n.t(`${KEY}.removed`, { title: this.titleOf(id) }));
    // The ⋮ that asked is gone with its widget: the focus goes to the add button.
    this.addButton()?.nativeElement.focus();
  }
}
