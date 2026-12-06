import { OverlayContainer } from '@angular/cdk/overlay';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericIcon } from '../icon/icon';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericPopover } from '../popover/popover';
import { AppearanceService } from '../theme/appearance.service';
import { GenericFilter, GenericFilterGroup, applyGenericFilters, readFilterField } from './filter';

const GROUPS: readonly GenericFilterGroup[] = [
  {
    key: 'course',
    label: 'Course',
    options: [
      { value: 'iv', label: 'IV' },
      { value: 'msi', label: 'MSI' },
      { value: 'locked', label: 'Locked', disabled: true },
    ],
  },
  {
    key: 'status',
    label: 'Status',
    options: [
      { value: 'open', label: 'Open' },
      { value: 'done', label: 'Done' },
    ],
  },
];

const ITEMS = [
  { id: '1', course: 'iv', status: 'open' },
  { id: '2', course: 'msi', status: 'open' },
  { id: '3', course: 'iv', status: 'done' },
];

describe('applyGenericFilters', () => {
  it('returns the same list when nothing is selected', () => {
    expect(applyGenericFilters(ITEMS, {})).toBe(ITEMS);
    expect(applyGenericFilters(ITEMS, { course: [] })).toBe(ITEMS);
  });

  it('matches any selected value inside a group and every active group', () => {
    expect(applyGenericFilters(ITEMS, { course: ['iv'] }).map(item => item.id)).toEqual(['1', '3']);
    expect(
      applyGenericFilters(ITEMS, { course: ['iv', 'msi'], status: ['done'] }).map(item => item.id),
    ).toEqual(['3']);
  });

  it('reads lists, scalars and nested values', () => {
    const tagged = [{ id: 'a', tags: ['red', 'blue'] }, { id: 'b', year: 2026 }, { id: 'c' }];
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);
    expect(readFilterField(tagged[0], 'tags')).toEqual(['red', 'blue']);
    expect(readFilterField(tagged[1], 'year')).toBe('2026');
    expect(readFilterField(tagged[2], 'missing')).toBeNull();
    expect(readFilterField({ course: { id: 'iv' } }, 'nested-course')).toBeNull();
    expect(readFilterField({ year: Number.NaN }, 'year')).toBeNull();
    expect(warn).toHaveBeenCalled();
    warn.mockRestore();
    expect(applyGenericFilters(tagged, { tags: ['blue'] }).map(item => item.id)).toEqual(['a']);
    expect(applyGenericFilters(tagged, { year: ['2026'] }).map(item => item.id)).toEqual(['b']);
    expect(applyGenericFilters(tagged, { course: ['iv'] })).toEqual([]);
  });

  it('uses a custom reader for nested fields', () => {
    const rows = [{ id: '1', meta: { course: 'iv' } }];
    const filtered = applyGenericFilters(rows, { course: ['iv'] }, (item, key) =>
      key === 'course' ? item.meta.course : null,
    );
    expect(filtered).toEqual(rows);
  });
});

/** A storage kept in memory, so a spec can change the appearance without touching the real one. */
function memoryStorage(): Storage {
  const data = new Map<string, string>();
  return {
    getItem: key => data.get(key) ?? null,
    setItem: (key, value) => void data.set(key, String(value)),
    removeItem: key => void data.delete(key),
    clear: () => data.clear(),
    key: index => [...data.keys()][index] ?? null,
    get length() {
      return data.size;
    },
  };
}

describe('GenericFilter', () => {
  let fixture: ComponentFixture<GenericFilter<(typeof ITEMS)[number]>>;
  let overlay: OverlayContainer | undefined;

  const trigger = () =>
    fixture.nativeElement.querySelector('.tpi-popover-trigger') as HTMLButtonElement;
  const panel = () =>
    overlay?.getContainerElement().querySelector<HTMLElement>('.tpi-popover-panel');
  const boxes = () =>
    Array.from(panel()?.querySelectorAll<HTMLInputElement>('input[type="checkbox"]') ?? []);
  const settle = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };

  // AppearanceService persists the appearance in localStorage. A spec that changes it gets a storage
  // of its own, so the real one is never written and there is nothing to put back afterwards: the
  // service of the next spec reads an empty storage and starts in its default appearance.
  beforeEach(() => vi.stubGlobal('localStorage', memoryStorage()));

  afterEach(() => {
    if (overlay) overlay.getContainerElement().innerHTML = '';
    overlay = undefined;
    vi.unstubAllGlobals();
    document.documentElement.removeAttribute('data-appearance');
  });

  function useAppearance(appearance: 'sober' | 'arcade'): void {
    TestBed.inject(AppearanceService).set(appearance);
  }

  async function setup(): Promise<void> {
    await TestBed.configureTestingModule({ imports: [GenericFilter] }).compileComponents();
    overlay = TestBed.inject(OverlayContainer);
    fixture = TestBed.createComponent(GenericFilter<(typeof ITEMS)[number]>);
    fixture.componentRef.setInput('label', 'Filters');
    fixture.componentRef.setInput('groups', GROUPS);
    fixture.componentRef.setInput('items', ITEMS);
    fixture.detectChanges();
  }

  it('shows the filter button without a count until a filter is applied', async () => {
    await setup();
    expect(fixture.nativeElement.querySelector('generic-icon')).toBeTruthy();
    expect(fixture.nativeElement.querySelector('.count')).toBeNull();
    expect(trigger().getAttribute('aria-label')).toBe('Filters');
    expect(trigger().getAttribute('aria-expanded')).toBe('false');
    expect(fixture.componentInstance.filtered()).toBe(ITEMS);
  });

  it('puts panelClass on the filter panel and nothing else by default', async () => {
    await setup();
    trigger().click();
    await settle();
    expect(Array.from(panel()!.classList).sort()).toEqual(['tpi-popover-panel']);

    fixture.componentRef.setInput('panelClass', 'backpack-filter-panel');
    fixture.detectChanges();
    expect(panel()!.classList).toContain('backpack-filter-panel');
    expect(panel()!.querySelector('.group')).toBeTruthy();
  });

  it('reads the panel variables with the current look as the fallback', () => {
    const css = readFileSync('projects/tpi-ui/lib/filter/filter.css', 'utf8') as string;
    for (const rule of [
      'gap: var(--tpi-filter-panel-gap, 12px)',
      'padding: var(--tpi-filter-panel-padding, 12px)',
      'color: var(--tpi-filter-title-color, inherit)',
      'font-size: var(--tpi-filter-title-size, var(--fs-small))',
      'font-weight: var(--tpi-filter-title-weight, 700)',
      'gap: var(--tpi-filter-options-gap, 8px)',
    ]) {
      expect(css, rule).toContain(rule);
    }
    const popover = readFileSync('projects/tpi-ui/lib/popover/popover.css', 'utf8') as string;
    expect(popover).toContain('background: var(--tpi-menu-surface, var(--bg-surface))');
    expect(popover).toContain('box-shadow: var(--tpi-popover-shadow, var(--shadow-card))');
  });

  it('shows only the icon by default', async () => {
    await setup();
    expect(fixture.nativeElement.querySelector('.text')).toBeNull();
    expect(fixture.nativeElement.querySelector('.trigger.has-label')).toBeNull();
  });

  it('shows the label next to the icon without changing the accessible name', async () => {
    await setup();
    fixture.componentRef.setInput('showLabel', true);
    fixture.detectChanges();

    const text = fixture.nativeElement.querySelector('.text') as HTMLElement;
    expect(text.textContent?.trim()).toBe('Filters');
    expect(fixture.nativeElement.querySelector('.trigger.has-label')).toBeTruthy();
    expect(fixture.nativeElement.querySelector('generic-icon')).toBeTruthy();
    expect(trigger().getAttribute('aria-label')).toBe('Filters');
  });

  it('keeps the applied count visible and in the accessible name with the label shown', async () => {
    await setup();
    fixture.componentRef.setInput('showLabel', true);
    fixture.componentRef.setInput('value', { course: ['iv'] });
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.count')?.textContent?.trim()).toBe('1');
    expect(trigger().getAttribute('aria-label')).toBe('Filters, 1');
  });

  it('keeps the icon-only look when the variant is default', async () => {
    await setup();
    expect(fixture.nativeElement.querySelector('.trigger.is-button')).toBeNull();
    expect(fixture.nativeElement.querySelector('.chevron')).toBeNull();
    expect(fixture.nativeElement.querySelector('.count-box')).toBeNull();
  });

  it('shows the label and a chevron in the button variant, even without showLabel', async () => {
    await setup();
    fixture.componentRef.setInput('variant', 'button');
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.trigger.is-button.has-label')).toBeTruthy();
    expect(fixture.nativeElement.querySelector('.text')?.textContent?.trim()).toBe('Filters');
    expect(fixture.nativeElement.querySelector('.chevron')).toBeTruthy();
    expect(trigger().getAttribute('aria-label')).toBe('Filters');
  });

  it('reserves the count space in the button variant while nothing is applied', async () => {
    await setup();
    fixture.componentRef.setInput('variant', 'button');
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.count-box')).toBeTruthy();
    expect(fixture.nativeElement.querySelector('.count')).toBeNull();
  });

  it('reserves the space with an invisible copy of the widest count, with or without a count', async () => {
    await setup();
    fixture.componentRef.setInput('variant', 'button');
    fixture.detectChanges();
    const sizer = () =>
      fixture.nativeElement.querySelector('.count-box .count-sizer') as HTMLElement;
    expect(sizer().textContent?.trim()).toBe('9+');
    expect(sizer().closest('.count-box')!.getAttribute('aria-hidden')).toBe('true');

    fixture.componentRef.setInput('value', { course: ['iv'] });
    fixture.detectChanges();
    expect(sizer().textContent?.trim()).toBe('9+');
    expect(fixture.nativeElement.querySelectorAll('.count-box').length).toBe(1);
  });

  it('styles the sizer like the count and hides it, so both share one width', () => {
    const css = readFileSync('projects/tpi-ui/lib/filter/filter.css', 'utf8') as string;
    expect(css).toMatch(/\.count\.is-inline,\s*\.count-sizer \{[^}]*min-width: 20px/);
    expect(css).toMatch(/\.count-sizer \{\s*visibility: hidden;/);
    expect(css).toMatch(
      /forced-colors: active\) \{\s*\.count\.is-inline,\s*\.count-sizer \{\s*border/,
    );
  });

  it('puts the count inside the button, hidden from assistive tech, and keeps it in the name', async () => {
    await setup();
    fixture.componentRef.setInput('variant', 'button');
    fixture.componentRef.setInput('value', { course: ['iv'], status: ['open'] });
    fixture.detectChanges();

    const count = fixture.nativeElement.querySelector('.count.is-inline') as HTMLElement;
    expect(count.textContent?.trim()).toBe('2');
    expect(count.closest('.count-box')!.getAttribute('aria-hidden')).toBe('true');
    expect(trigger().contains(count)).toBe(true);
    expect(trigger().getAttribute('aria-label')).toBe('Filters, 2');
  });

  it('keeps the count (or its reserved space) before the chevron', async () => {
    await setup();
    fixture.componentRef.setInput('variant', 'button');
    fixture.detectChanges();
    const lastTwo = () =>
      Array.from(fixture.nativeElement.querySelector('.trigger').children as HTMLCollection).slice(
        -2,
      );
    const [box, chevron] = lastTwo();
    expect(box.classList.contains('count-box')).toBe(true);
    expect(box.querySelector('.count')).toBeNull();
    expect(chevron.classList.contains('chevron')).toBe(true);

    fixture.componentRef.setInput('value', { course: ['iv'] });
    fixture.detectChanges();
    const [nextBox, nextChevron] = lastTwo();
    expect(nextBox.classList.contains('count-box')).toBe(true);
    expect(nextBox.querySelector('.count.is-inline')).toBeTruthy();
    expect(nextChevron.classList.contains('chevron')).toBe(true);
  });

  describe('disabled', () => {
    it('marks the trigger only while the filter is disabled, in both variants', async () => {
      await setup();
      const marked = () => !!fixture.nativeElement.querySelector('.trigger.is-disabled');
      expect(marked()).toBe(false);

      fixture.componentRef.setInput('disabled', true);
      fixture.detectChanges();
      expect(marked()).toBe(true);

      fixture.componentRef.setInput('variant', 'button');
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.trigger.is-button.is-disabled')).toBeTruthy();

      fixture.componentRef.setInput('disabled', false);
      fixture.detectChanges();
      expect(marked()).toBe(false);
    });

    it('does not look open while disabled, even if open is still true', async () => {
      await setup();
      fixture.componentRef.setInput('variant', 'button');
      fixture.componentRef.setInput('open', true);
      fixture.componentRef.setInput('disabled', true);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.trigger.is-open')).toBeNull();
      expect(fixture.nativeElement.querySelector('.trigger.is-disabled')).toBeTruthy();

      fixture.componentRef.setInput('disabled', false);
      await settle();
      expect(fixture.nativeElement.querySelector('.trigger.is-open')).toBeTruthy();
    });

    it('does not react to the pointer while disabled', () => {
      const css = readFileSync('projects/tpi-ui/lib/filter/filter.css', 'utf8') as string;
      expect(css).toContain('.trigger:where(:not(.is-disabled)):hover');
      expect(css).toContain('.trigger.is-button:where(:not(.is-disabled)):hover');
      // The open state is not a pointer state, so it stays as it was.
      expect(css).toMatch(
        /\.trigger:where\(:not\(\.is-disabled\)\):hover,\s*\.trigger\.is-open \{/,
      );
    });
  });

  describe('Sober skin', () => {
    // jsdom does not resolve var() tokens, so the skin is read through a literal value.
    const weight = () =>
      getComputedStyle(fixture.nativeElement.querySelector('.trigger.is-button')).fontWeight;

    it('applies the skin only under Sober', async () => {
      await setup();
      fixture.componentRef.setInput('variant', 'button');
      useAppearance('sober');
      fixture.detectChanges();
      expect(weight()).toBe('600');

      useAppearance('arcade');
      fixture.detectChanges();
      expect(weight()).not.toBe('600');
    });
  });

  describe('icon size', () => {
    const iconSize = () =>
      fixture.debugElement.query(By.directive(GenericIcon)).componentInstance.size();

    it('draws the icon at 20px in the button variant under Sober', async () => {
      await setup();
      useAppearance('sober');
      fixture.componentRef.setInput('variant', 'button');
      fixture.detectChanges();
      expect(iconSize()).toBe(20);
    });

    it('keeps 18px in the button variant under Arcade', async () => {
      await setup();
      useAppearance('arcade');
      fixture.componentRef.setInput('variant', 'button');
      fixture.detectChanges();
      expect(iconSize()).toBe(18);
    });

    it('keeps 18px in the default variant under Sober', async () => {
      await setup();
      useAppearance('sober');
      fixture.detectChanges();
      expect(iconSize()).toBe(18);
    });
  });

  describe('count of ten or more', () => {
    const options = Array.from({ length: 12 }, (_, i) => ({
      value: `o${i}`,
      label: `Option ${i}`,
    }));
    const pick = (n: number) => ({ many: options.slice(0, n).map(option => option.value) });
    const badge = () =>
      (fixture.nativeElement.querySelector('.count.is-inline') as HTMLElement).textContent?.trim();

    async function setupMany(selected: number): Promise<void> {
      await setup();
      fixture.componentRef.setInput('variant', 'button');
      fixture.componentRef.setInput('groups', [{ key: 'many', label: 'Many', options }]);
      fixture.componentRef.setInput('value', pick(selected));
      fixture.detectChanges();
    }

    it('shows the number up to 9', async () => {
      await setupMany(9);
      expect(badge()).toBe('9');
    });

    it('shows 9+ from 10 so the circle keeps its width, and the name keeps the real number', async () => {
      await setupMany(12);
      expect(badge()).toBe('9+');
      expect(trigger().getAttribute('aria-label')).toBe('Filters, 12');
    });
  });

  it('marks the button as open so the chevron turns', async () => {
    await setup();
    fixture.componentRef.setInput('variant', 'button');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.trigger.is-open')).toBeNull();

    trigger().click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.trigger.is-open')).toBeTruthy();
  });

  it('keeps the visible label at the start of the accessible name (WCAG 2.5.3)', async () => {
    await setup();
    fixture.componentRef.setInput('showLabel', true);
    fixture.componentRef.setInput('label', 'Filtrar cursos');
    fixture.componentRef.setInput('value', { course: ['iv'] });
    fixture.detectChanges();

    const visible = (
      fixture.nativeElement.querySelector('.text') as HTMLElement
    ).textContent!.trim();
    expect(trigger().getAttribute('aria-label')!.startsWith(visible)).toBe(true);
  });

  it('says so when a selected group reads a field the default reader cannot compare', async () => {
    await setup();
    fixture.componentRef.setInput('items', [{ id: '1', course: { name: 'iv' }, status: 'open' }]);
    fixture.componentRef.setInput('value', { course: ['iv'] });
    fixture.detectChanges();

    trigger().click();
    await settle();

    expect(panel()?.querySelectorAll('.unreadable')).toHaveLength(1);
    expect(panel()?.querySelector('.unreadable')?.textContent).toContain('No se pudo aplicar');
  });

  it('does not warn when the fields are readable or the reader is custom', async () => {
    await setup();
    fixture.componentRef.setInput('value', { course: ['iv'] });
    fixture.detectChanges();
    trigger().click();
    await settle();

    expect(panel()?.querySelector('.unreadable')).toBeNull();

    fixture.componentRef.setInput('items', [{ id: '1', course: { name: 'iv' }, status: 'open' }]);
    fixture.componentRef.setInput('read', (item: { course: { name: string } }) => item.course.name);
    fixture.detectChanges();
    await settle();

    expect(panel()?.querySelector('.unreadable')).toBeNull();
  });

  it('filters from the panel, counts the selection and can clear it', async () => {
    await setup();
    const change = vi.fn();
    fixture.componentInstance.value.subscribe(change);

    trigger().click();
    await settle();
    expect(panel()?.getAttribute('aria-label')).toBe('Filters');
    expect(panel()?.textContent).toContain('Course');
    expect(boxes().map(box => box.closest('label')?.textContent)).toEqual([
      expect.stringContaining('IV'),
      expect.stringContaining('MSI'),
      expect.stringContaining('Locked'),
      expect.stringContaining('Open'),
      expect.stringContaining('Done'),
    ]);

    check(boxes()[0]);
    await settle();
    check(boxes()[4]);
    await settle();

    expect(fixture.componentInstance.value()).toEqual({ course: ['iv'], status: ['done'] });
    expect(fixture.componentInstance.filtered().map(item => item.id)).toEqual(['3']);
    expect(fixture.nativeElement.querySelector('.count')?.textContent?.trim()).toBe('2');
    expect(trigger().getAttribute('aria-label')).toBe('Filters, 2');
    expect(panel()).toBeTruthy();
    expect(change).toHaveBeenLastCalledWith({ course: ['iv'], status: ['done'] });

    const clear = panel()?.querySelector('button.tpi-btn') as HTMLButtonElement;
    clear.focus();
    clear.click();
    await settle();
    expect(fixture.componentInstance.value()).toEqual({});
    expect(fixture.componentInstance.filtered()).toBe(ITEMS);
    expect(fixture.nativeElement.querySelector('.count')).toBeNull();
    expect(clear.disabled).toBe(true);
    expect(fixture.componentInstance.open()).toBe(true);
    expect(panel()?.contains(document.activeElement)).toBe(true);
    expect(document.activeElement).not.toBe(clear);
  });

  it('keeps undeclared values without counting or filtering by them', async () => {
    await setup();
    fixture.componentRef.setInput('value', { course: ['legacy'] });
    fixture.detectChanges();
    expect(fixture.componentInstance.appliedCount()).toBe(0);
    expect(fixture.componentInstance.filtered()).toBe(ITEMS);

    trigger().click();
    await settle();
    check(boxes()[1]);
    await settle();
    expect(fixture.componentInstance.value()).toEqual({ course: ['msi', 'legacy'] });
    expect(fixture.componentInstance.appliedCount()).toBe(1);
    expect(fixture.componentInstance.filtered().map(item => item.id)).toEqual(['2']);
  });

  it('ignores disabled options and a disabled filter', async () => {
    await setup();
    trigger().click();
    await settle();
    expect(boxes()[2].disabled).toBe(true);
    check(boxes()[2]);
    await settle();
    expect(boxes()[2].checked).toBe(false);
    expect(fixture.componentInstance.value()).toEqual({});

    fixture.componentRef.setInput('value', { course: ['locked'] });
    await settle();
    expect(boxes()[2].disabled).toBe(false);
    boxes()[2].focus();
    boxes()[2].checked = false;
    boxes()[2].dispatchEvent(new Event('change'));
    await settle();
    expect(fixture.componentInstance.value()).toEqual({});
    expect(boxes()[2].disabled).toBe(true);
    expect(fixture.componentInstance.open()).toBe(true);
    expect(panel()?.contains(document.activeElement)).toBe(true);
    expect(document.activeElement).not.toBe(boxes()[2]);

    fixture.componentInstance.open.set(false);
    await settle();
    fixture.componentRef.setInput('value', { course: ['msi'] });
    fixture.componentRef.setInput('disabled', true);
    await settle();
    expect(fixture.nativeElement.querySelector('.count')?.textContent?.trim()).toBe('1');
    expect(trigger().disabled).toBe(true);
    trigger().click();
    await settle();
    expect(fixture.componentInstance.open()).toBe(false);
    expect(panel()).toBeNull();
  });

  it('chooses a side when opened and keeps it while the panel stays open', async () => {
    await setup();
    await fixture.whenStable();
    const popover = () =>
      fixture.debugElement.query(By.directive(GenericPopover)).componentInstance as GenericPopover;
    const height = document.defaultView?.innerHeight ?? 768;
    const at = (top: number, bottom: number) =>
      vi.spyOn(fixture.nativeElement, 'getBoundingClientRect').mockReturnValue({
        top,
        bottom,
        left: 0,
        right: 36,
        width: 36,
        height: bottom - top,
        x: 0,
        y: top,
        toJSON: () => ({}),
      });

    at(8, 44);
    trigger().dispatchEvent(new Event('pointerdown', { bubbles: true }));
    trigger().click();
    await settle();
    expect(popover().placement()).toBe('bottom');

    at(height - 48, height - 12);
    document.dispatchEvent(new Event('scroll'));
    fixture.detectChanges();
    expect(popover().placement()).toBe('bottom');
    expect(panel()).toBeTruthy();

    trigger().click();
    await settle();
    trigger().dispatchEvent(new Event('pointerdown', { bubbles: true }));
    trigger().click();
    await settle();
    expect(popover().placement()).toBe('top');
  });

  it('places a panel that a parent opens without pressing the filter button', async () => {
    await setup();
    await fixture.whenStable();
    const popover = () =>
      fixture.debugElement.query(By.directive(GenericPopover)).componentInstance as GenericPopover;
    const height = document.defaultView?.innerHeight ?? 768;
    vi.spyOn(fixture.nativeElement, 'getBoundingClientRect').mockReturnValue({
      top: height - 48,
      bottom: height - 12,
      left: 0,
      right: 36,
      width: 36,
      height: 36,
      x: 0,
      y: height - 48,
      toJSON: () => ({}),
    });
    fixture.componentInstance.open.set(true);
    await settle();
    expect(popover().placement()).toBe('top');
    expect(panel()).toBeTruthy();
  });

  it('shows the empty message and disables clear when there is nothing to remove', async () => {
    await setup();
    fixture.componentRef.setInput('groups', []);
    trigger().click();
    await settle();
    expect(panel()?.textContent).toContain('No hay filtros');
    const clear = panel()?.querySelector('button.tpi-btn') as HTMLButtonElement;
    expect(clear.disabled).toBe(true);
    clear.click();
    expect(fixture.componentInstance.value()).toEqual({});
    expect(fixture.componentInstance.open()).toBe(true);
  });
});

function check(box: HTMLInputElement): void {
  box.checked = true;
  box.dispatchEvent(new Event('change'));
}
