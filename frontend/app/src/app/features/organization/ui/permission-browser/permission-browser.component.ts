import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCheckbox,
  GenericEmptyState,
  GenericSearchField,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';

/** One permission as the browser shows it; the page resolves the labels. */
export interface PermissionBrowserItem {
  readonly code: string;
  readonly label: string;
  readonly description: string;
  /** Stable key of the area (the service that owns the permission). */
  readonly area: string;
  readonly areaLabel: string;
  /** A locked permission is shown checked and cannot be changed. */
  readonly locked?: boolean;
  /** Already translated note of a manual exception on this permission, when there is one. */
  readonly exception?: string;
}

/** Words this long or shorter carry no meaning of their own ("de", "la", "ver"...). */
const MIN_WORD_LENGTH = 4;
/** A description with at most this many words beyond the label only restates it. */
const MAX_REDUNDANT_EXTRA_WORDS = 2;

/** Folds case and accents and cuts words to their stem, so "Consultar" and "consulta" match. */
function stems(text: string): string[] {
  return text
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .split(/[^a-z0-9]+/)
    .filter(word => word.length >= MIN_WORD_LENGTH)
    .map(word => word.slice(0, 5));
}

/** The (i) is worth showing only when the description says more than the label already does. */
export function describesBeyondLabel(item: { label: string; description: string }): boolean {
  if (!item.description?.trim()) return false;
  const known = new Set(stems(item.label));
  return (
    stems(item.description).filter(word => !known.has(word)).length > MAX_REDUNDANT_EXTRA_WORDS
  );
}

export interface PermissionToggle {
  readonly code: string;
  readonly checked: boolean;
}

export interface PermissionBulkToggle {
  readonly codes: readonly string[];
  readonly checked: boolean;
}

interface AreaView {
  readonly key: string;
  readonly label: string;
  readonly items: readonly PermissionBrowserItem[];
  readonly hits: readonly PermissionBrowserItem[];
  readonly selectedCount: number;
}

/**
 * Permissions grouped by area: the areas on one side and the permissions of the chosen area on the
 * other, with a search across every area. Read-only by default; `editable` adds a checkbox per
 * permission and "select all / clear all" for the area.
 */
@Component({
  selector: 'app-permission-browser',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCheckbox,
    GenericEmptyState,
    GenericSearchField,
    HelpHintComponent,
    NgTemplateOutlet,
    TPipe,
  ],
  templateUrl: './permission-browser.component.html',
  styleUrl: './permission-browser.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PermissionBrowserComponent {
  readonly items = input.required<readonly PermissionBrowserItem[]>();
  readonly editable = input(false);
  readonly disabled = input(false);
  /** Shows "select all / clear all" for the area while `editable`. */
  readonly bulk = input(true);
  /** Codes that are checked while `editable`. */
  readonly selected = input<ReadonlySet<string>>(new Set<string>());

  readonly toggled = output<PermissionToggle>();
  readonly bulkToggled = output<PermissionBulkToggle>();
  /** A manual exception was asked to be cleared. */
  readonly exceptionCleared = output<string>();

  protected readonly query = signal('');
  protected readonly showCodes = signal(false);
  private readonly chosenArea = signal<string | null>(null);

  protected readonly areas = computed<AreaView[]>(() => {
    const text = this.query().trim().toLowerCase();
    const selected = this.selected();
    const byArea = new Map<string, PermissionBrowserItem[]>();
    for (const item of this.items()) {
      const list = byArea.get(item.area) ?? [];
      list.push(item);
      byArea.set(item.area, list);
    }
    return [...byArea]
      .map(([key, items]) => {
        const sorted = [...items].sort((a, b) => a.label.localeCompare(b.label));
        return {
          key,
          label: items[0].areaLabel,
          items: sorted,
          hits: text
            ? sorted.filter(
                item =>
                  item.label.toLowerCase().includes(text) || item.code.toLowerCase().includes(text),
              )
            : sorted,
          selectedCount: sorted.filter(item => selected.has(item.code)).length,
        };
      })
      .sort((a, b) => a.label.localeCompare(b.label));
  });

  protected readonly searching = computed(() => this.query().trim().length > 0);
  protected readonly currentArea = computed(() => {
    const areas = this.areas();
    return areas.find(area => area.key === this.chosenArea()) ?? areas[0];
  });
  protected readonly resultGroups = computed(() =>
    this.areas().filter(area => area.hits.length > 0),
  );
  protected readonly total = computed(() => this.items().length);

  protected chooseArea(key: string): void {
    this.chosenArea.set(key);
    this.query.set('');
  }

  protected readonly hasHint = describesBeyondLabel;

  protected isChecked(code: string): boolean {
    return this.selected().has(code);
  }

  protected toggleAll(area: AreaView, checked: boolean): void {
    this.bulkToggled.emit({ codes: area.items.map(item => item.code), checked });
  }
}
