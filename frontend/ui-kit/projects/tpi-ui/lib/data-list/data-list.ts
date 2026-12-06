import {
  ChangeDetectionStrategy,
  Component,
  booleanAttribute,
  Directive,
  TemplateRef,
  computed,
  contentChildren,
  inject,
  input,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';

/** One label–value pair of a `generic-data-list`. */
export interface GenericDataItem {
  /** Name of the datum, e.g. "Cohorte". */
  label: string;
  /** Datum to show; `null`, `undefined` and `''` count as empty. */
  value: string | number | null | undefined;
  /** Identifies the item for a `genericDataValue` template that renders its value. */
  key?: string;
  /** Spans the whole row, for long text such as a comment. */
  wide?: boolean;
}

/**
 * Custom value for one item of `generic-data-list`, e.g. a badge or a download button. Put it on
 * an `ng-template` inside the list, named after the item's `key`; the item is the implicit context.
 *
 * ```html
 * <ng-template genericDataValue="tests" let-item><generic-badge>{{ item.value }}</generic-badge></ng-template>
 * ```
 */
@Directive({ selector: 'ng-template[genericDataValue]' })
export class GenericDataValue {
  /** Key of the item this template renders. */
  readonly key = input.required<string>({ alias: 'genericDataValue' });
  readonly template = inject<TemplateRef<{ $implicit: GenericDataItem }>>(TemplateRef);
}

/**
 * Label–value pairs for detail screens, as a `<dl>`: up to `columns` columns when there is room,
 * one on phones. Empty values (`null`, `undefined`, `''`) show `emptyText`.
 *
 * @example
 * ```html
 * <generic-data-list [items]="[{ label: 'Cohorte', value: 'MSI 2026 - C1' }, { label: 'Aula', value: null }]" />
 * ```
 */
@Component({
  selector: 'generic-data-list',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet],
  templateUrl: './data-list.html',
  styleUrl: './data-list.css',
  host: { '[class.dense]': 'dense()' },
})
export class GenericDataList {
  /** Pairs to list, in order. */
  readonly items = input<GenericDataItem[]>([]);
  /** Text shown for an empty value. */
  readonly emptyText = input('—');
  /** Most columns to use when there is room, e.g. 4 for the detail under a table row. */
  readonly columns = input(2);
  /** Smaller type with stronger labels, for a list nested in a denser surface such as a table row detail. */
  readonly dense = input(false, { transform: booleanAttribute });

  /**
   * Columns actually laid out: never more than there are (non-wide) items, so three items asked to
   * use four columns fill the row instead of leaving the last column empty.
   */
  readonly layoutColumns = computed(() =>
    Math.max(1, Math.min(this.columns(), this.items().filter(item => !item.wide).length)),
  );

  /** Value templates projected by the consumer, by item key. */
  readonly valueTemplates = contentChildren(GenericDataValue);
  private readonly templateByKey = computed(
    () => new Map(this.valueTemplates().map(value => [value.key(), value.template])),
  );

  /** Custom template for an item, if the consumer projected one for its `key`. */
  valueTemplate(item: GenericDataItem): TemplateRef<{ $implicit: GenericDataItem }> | undefined {
    return item.key ? this.templateByKey().get(item.key) : undefined;
  }

  /** Whether `value` shows `emptyText` instead (`0` is not empty). */
  isEmpty(value: GenericDataItem['value']): boolean {
    return value === null || value === undefined || value === '';
  }

  /** Text shown for `value`. */
  display(value: GenericDataItem['value']): string {
    return this.isEmpty(value) ? this.emptyText() : String(value);
  }
}
