import { NgTemplateOutlet } from '@angular/common';
import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  TemplateRef,
  computed,
  input,
  output,
  signal,
} from '@angular/core';
import { GenericButton } from '../button/button';
import { GenericEmptyState } from '../empty-state/empty-state';
import { GenericIcon } from '../icon/icon';
import { GenericSegmented } from '../segmented/segmented';
import {
  GENERIC_WIDGET_SIZES,
  GenericWidgetLayout,
  GenericWidgetSize,
} from '../widget/widget.models';

/** Size value accepted by {@link GenericWidgetPicker}: Bento footprints (`1x1`, `2x1`, `1x2`, `2x2`, `4x1`) or legacy names (`mini`, `medium`, `large`). */
export type GenericWidgetPickerSize = GenericWidgetSize | GenericWidgetLayout;

/** A kind of widget the user can add, listed in {@link GenericWidgetPicker}. */
export interface GenericWidgetPickerOption {
  /** Stable id of the kind, e.g. `'challenges'`. Comes back in `add`. */
  readonly id: string;
  /** Name of the widget, e.g. "Desafíos pendientes". */
  readonly title: string;
  /** One line saying what it shows, e.g. "Próximos cierres por curso". */
  readonly description?: string;
  /** Sizes this widget can take (e.g. `['2x1', '1x1', '1x2']` or legacy `['mini', 'medium']`). Defaults to legacy sizes when omitted. */
  readonly sizes?: readonly GenericWidgetPickerSize[];
}

/** What {@link GenericWidgetPicker} emits when the user adds a widget. */
export interface GenericWidgetPickerSelection {
  /** `id` of the chosen option. */
  readonly id: string;
  /** Size picked in the row. */
  readonly size: GenericWidgetPickerSize;
}

/** Context of the preview template: the option and the size in view. */
export interface GenericWidgetPickerPreviewContext {
  readonly $implicit: GenericWidgetPickerOption;
  readonly size: GenericWidgetPickerSize;
}

/** Texts of {@link GenericWidgetPicker}. */
export interface GenericWidgetPickerLabels {
  /** Accessible name of the size selector of a row. */
  readonly sizeGroup: (title: string) => string;
  /** Names of the sizes. */
  readonly sizes: Readonly<Partial<Record<GenericWidgetPickerSize, string>>>;
  /** Text of the add button. */
  readonly add: string;
  /** Accessible name of the add button. */
  readonly addFor: (title: string, size: string) => string;
  /** Message when there is nothing left to add. */
  readonly empty: string;
}

const DEFAULT_SIZE_LABELS: Readonly<Record<GenericWidgetPickerSize, string>> = {
  mini: 'Mini',
  medium: 'Medio',
  large: 'Grande',
  '1x1': '1×1',
  '2x1': '2×1',
  '1x2': '1×2',
  '2x2': '2×2',
  '4x1': '4×1',
  '4x2': '4×2',
};

/** MIME type written to `DataTransfer` when dragging a preview from {@link GenericWidgetPicker}. */
export const GENERIC_WIDGET_DRAG_MIME = 'application/x-tpi-widget';

/** Spanish defaults used when `labels` does not override a text. */
const DEFAULT_PICKER_LABELS: GenericWidgetPickerLabels = {
  sizeGroup: title => `Tamaño de ${title}`,
  sizes: DEFAULT_SIZE_LABELS,
  add: 'Agregar',
  addFor: (title, size) => `Agregar ${title}, tamaño ${size}`,
  empty: 'Ya agregaste todos los widgets.',
};

let nextId = 0;

/**
 * Content of the "Agregar widgets" drawer: the kinds of widget that can still be added, each one a
 * row that opens to pick a size, see a live preview, and add it. One row is open at a time.
 *
 * Supports both Bento footprints (`'1x1'`, `'2x1'`, `'1x2'`, `'2x2'`, `'4x1'`) and legacy sizes
 * (`'mini'`, `'medium'`, `'large'`). Hides the size selector automatically when a widget only
 * supports a single footprint.
 *
 * @example
 * ```html
 * <generic-drawer [(open)]="pickerOpen" title="Agregar widgets">
 *   <generic-widget-picker [options]="available()" [preview]="preview" (add)="addWidget($event)" />
 * </generic-drawer>
 * <ng-template #preview let-option let-size="size">…</ng-template>
 * ```
 */
@Component({
  selector: 'generic-widget-picker',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, GenericButton, GenericEmptyState, GenericIcon, GenericSegmented],
  templateUrl: './widget-picker.html',
  styleUrl: './widget-picker.css',
})
export class GenericWidgetPicker {
  /** Kinds of widget that can be added. */
  readonly options = input<readonly GenericWidgetPickerOption[]>([]);
  /** Template of the preview of an option at a size; optional. */
  readonly preview = input<TemplateRef<GenericWidgetPickerPreviewContext> | null>(null);
  /** Overrides the default Spanish texts. */
  readonly labels = input<Partial<GenericWidgetPickerLabels>>({});
  /** Allows dragging the live preview card directly onto a grid (`GenericWidgetGrid` or `GenericDashboardGrid`). */
  readonly draggable = input(false, { transform: booleanAttribute });

  /** Emits the option and the size when the user presses "Agregar". */
  readonly add = output<GenericWidgetPickerSelection>();
  /** Emits the option and the size when the user begins dragging the preview card. */
  readonly widgetDragStart = output<GenericWidgetPickerSelection>();

  protected readonly text = computed(() => {
    const overrides = this.labels();
    return {
      ...DEFAULT_PICKER_LABELS,
      ...overrides,
      sizes: { ...DEFAULT_SIZE_LABELS, ...overrides.sizes },
    };
  });

  private readonly id = `generic-widget-picker-${nextId++}`;
  protected readonly openId = signal<string | null>(null);
  private readonly picked = signal<Readonly<Record<string, GenericWidgetPickerSize>>>({});

  protected panelId(option: GenericWidgetPickerOption): string {
    return `${this.id}-${encodeURIComponent(option.id)}`;
  }

  /** Sizes a row offers, preserving the option's declared order (deduplicated and validated). */
  protected sizesOf(option: GenericWidgetPickerOption): readonly GenericWidgetPickerSize[] {
    if (!option.sizes?.length) return GENERIC_WIDGET_SIZES;
    const unique: GenericWidgetPickerSize[] = [];
    for (const size of option.sizes) {
      if (size in DEFAULT_SIZE_LABELS && !unique.includes(size)) unique.push(size);
    }
    return unique.length ? unique : GENERIC_WIDGET_SIZES;
  }

  /** Size shown in a row: the one picked, or the first it offers. */
  protected sizeOf(option: GenericWidgetPickerOption): GenericWidgetPickerSize {
    const sizes = this.sizesOf(option);
    const picked = this.picked()[option.id];
    return picked && sizes.includes(picked) ? picked : sizes[0];
  }

  protected sizeLabel(size: GenericWidgetPickerSize): string {
    return this.text().sizes[size] ?? size;
  }

  protected sizeOptions(option: GenericWidgetPickerOption) {
    return this.sizesOf(option).map(size => ({ value: size, label: this.sizeLabel(size) }));
  }

  protected toggle(option: GenericWidgetPickerOption): void {
    this.openId.update(open => (open === option.id ? null : option.id));
  }

  protected setSize(option: GenericWidgetPickerOption, value: string): void {
    const size = this.sizesOf(option).find(candidate => candidate === value);
    if (size) this.picked.update(picked => ({ ...picked, [option.id]: size }));
  }

  protected addOption(option: GenericWidgetPickerOption): void {
    this.add.emit({ id: option.id, size: this.sizeOf(option) });
  }

  protected onPreviewDragStart(option: GenericWidgetPickerOption, event: DragEvent): void {
    if (!this.draggable()) return;
    const selection: GenericWidgetPickerSelection = { id: option.id, size: this.sizeOf(option) };
    if (event.dataTransfer) {
      event.dataTransfer.effectAllowed = 'copy';
      event.dataTransfer.setData(GENERIC_WIDGET_DRAG_MIME, JSON.stringify(selection));
      event.dataTransfer.setData('text/plain', option.id);
    }
    this.widgetDragStart.emit(selection);
  }
}
