import { describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { GenericPagination, paginationSlots } from './pagination';

describe('paginationSlots', () => {
  it('keeps every page when there are few pages', () => {
    expect(paginationSlots(0, 3)).toEqual([0, 1, 2]);
  });

  it('collapses distant pages into gaps around the current page', () => {
    expect(paginationSlots(5, 10)).toEqual([0, 'gap', 4, 5, 6, 'gap', 9]);
  });
});

describe('GenericPagination', () => {
  it('marks the primary tone only when asked and keeps aria-current', () => {
    const fixture = TestBed.createComponent(GenericPagination);
    fixture.componentRef.setInput('total', 38);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    expect(host.classList).not.toContain('tpi-pager-tone-primary');

    fixture.componentRef.setInput('tone', 'primary');
    fixture.detectChanges();
    expect(host.classList).toContain('tpi-pager-tone-primary');
    expect(host.querySelector('[aria-current="page"]')?.textContent?.trim()).toBe('1');
  });

  it('renders the summary and moves to the next page', () => {
    const fixture = TestBed.createComponent(GenericPagination);
    fixture.componentRef.setInput('total', 38);
    fixture.componentRef.setInput('pageSize', 10);
    fixture.detectChanges();

    const host: HTMLElement = fixture.nativeElement;
    expect(host.querySelector('.tpi-pager-summary')?.textContent).toContain('1–10');

    host.querySelector<HTMLButtonElement>('[aria-label="Página siguiente"]')?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.page()).toBe(1);
    expect(host.querySelector('[aria-current="page"]')?.textContent?.trim()).toBe('2');
  });

  it('marks the pager only with keepSummaryOnOneLine on', () => {
    const fixture = TestBed.createComponent(GenericPagination);
    fixture.componentRef.setInput('total', 38);
    fixture.detectChanges();
    const pager = (fixture.nativeElement as HTMLElement).querySelector('.tpi-pager')!;
    expect(pager.classList).not.toContain('tpi-pager-one-line');

    fixture.componentRef.setInput('keepSummaryOnOneLine', true);
    fixture.detectChanges();
    expect(pager.classList).toContain('tpi-pager-one-line');
  });

  it('hides the summary with showSummary off and keeps the navigation', () => {
    const fixture = TestBed.createComponent(GenericPagination);
    fixture.componentRef.setInput('total', 38);
    fixture.componentRef.setInput('noun', 'preguntas');
    fixture.componentRef.setInput('showSummary', false);
    fixture.detectChanges();

    const host: HTMLElement = fixture.nativeElement;
    expect(host.querySelector('.tpi-pager-summary')).toBeNull();
    expect(host.textContent).not.toContain('Mostrando');
    expect(host.querySelector('nav')?.getAttribute('aria-label')).toBe('Paginación de preguntas');
    expect(host.querySelectorAll('.tpi-pg-btn').length).toBeGreaterThan(2);
  });

  it('keeps the size select, without the dot, when only the summary is hidden', () => {
    const fixture = TestBed.createComponent(GenericPagination);
    fixture.componentRef.setInput('total', 38);
    fixture.componentRef.setInput('pageSizeOptions', [10, 25]);
    fixture.componentRef.setInput('showSummary', false);
    fixture.detectChanges();

    const host: HTMLElement = fixture.nativeElement;
    expect(host.querySelector('.tpi-pager-size [role="combobox"]')).not.toBeNull();
    expect(host.querySelector('.tpi-muted')).toBeNull();
    expect(host.textContent).not.toContain('Mostrando');
  });

  it('hides the size select without options and applies a picked size', () => {
    const fixture = TestBed.createComponent(GenericPagination);
    fixture.componentRef.setInput('total', 48);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    expect(host.querySelector('.tpi-pager-size')).toBeNull();

    fixture.componentRef.setInput('pageSizeOptions', [10, 25]);
    fixture.componentInstance.go(2);
    fixture.detectChanges();
    const trigger = host.querySelector<HTMLButtonElement>('.tpi-pager-size [role="combobox"]');
    expect(trigger?.getAttribute('aria-label')).toBe('Por página:');
    expect(host.textContent).not.toContain('Por página');
    trigger!.click();
    fixture.detectChanges();
    const option = Array.from(host.querySelectorAll<HTMLElement>('[role="option"]')).find(
      o => o.textContent?.trim() === '25',
    );
    option!.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.pageSize()).toBe(25);
    expect(fixture.componentInstance.page()).toBe(0);
  });

  it('adds the current pageSize to the options when missing', () => {
    const fixture = TestBed.createComponent(GenericPagination);
    fixture.componentRef.setInput('total', 48);
    fixture.componentRef.setInput('pageSizeOptions', [20, 50]);
    fixture.detectChanges();
    expect(fixture.componentInstance.sizeOptions().map(o => o.value)).toEqual([
      '10',
      '20',
      '50',
      'custom',
    ]);
    const trigger = (fixture.nativeElement as HTMLElement).querySelector('[role="combobox"]')!;
    expect(trigger.textContent?.trim()).toBe('10');
  });

  describe('custom page size', () => {
    function setup(inputs: Record<string, unknown> = {}) {
      const fixture = TestBed.createComponent(GenericPagination);
      fixture.componentRef.setInput('total', 480);
      fixture.componentRef.setInput('pageSizeOptions', [10, 25]);
      for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
      fixture.detectChanges();
      const host: HTMLElement = fixture.nativeElement;
      const labels = () => fixture.componentInstance.sizeOptions().map(o => o.label);
      const input = () => host.querySelector<HTMLInputElement>('.tpi-pager-size-field input');
      const message = () =>
        host.querySelector('.tpi-pager-size-field .tpi-err')?.textContent?.trim();
      const open = () => {
        host.querySelector<HTMLButtonElement>('.tpi-pager-size [role="combobox"]')!.click();
        fixture.detectChanges();
        Array.from(host.querySelectorAll<HTMLElement>('[role="option"]')).at(-1)!.click();
        fixture.detectChanges();
      };
      const type = (value: string) => {
        input()!.value = value;
        input()!.dispatchEvent(new Event('input'));
        fixture.detectChanges();
      };
      const key = (name: string) => {
        input()!.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true }));
        fixture.detectChanges();
      };
      return { fixture, host, labels, input, message, open, type, key };
    }

    it('offers "Other" by default, and the deprecated opt-out keeps the fixed list', () => {
      expect(setup().labels()).toEqual(['10', '25', 'Otro…']);
      expect(setup({ allowCustomPageSize: false }).labels()).toEqual(['10', '25']);
    });

    it('swaps the picker for a labelled number field with − and + buttons', () => {
      const { host, input, open } = setup();
      expect(input()).toBeNull();
      open();
      expect(input()?.getAttribute('aria-label')).toBe('Cantidad por página');
      expect(host.querySelector('.tpi-pager-size [role="combobox"]')).toBeNull();
      const steps = Array.from(host.querySelectorAll('.tpi-input-stepper'));
      expect(steps.map(b => b.getAttribute('aria-label'))).toEqual(['Menos filas', 'Más filas']);
    });

    it('applies a valid size on Enter, returns to page 0 and lists it in the options', () => {
      const { fixture, labels, input, open, type, key } = setup();
      fixture.componentInstance.go(3);
      open();
      type('35');
      key('Enter');
      expect(fixture.componentInstance.pageSize()).toBe(35);
      expect(fixture.componentInstance.page()).toBe(0);
      expect(input()).toBeNull();
      expect(labels()).toEqual(['10', '25', '35', 'Otro…']);
    });

    it('applies a valid size when focus leaves the field', () => {
      const { fixture, input, open, type } = setup();
      open();
      type('15');
      input()!.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
      fixture.detectChanges();
      expect(fixture.componentInstance.pageSize()).toBe(15);
    });

    // The number input sanitises letters to '' (an empty field just closes), so no 'abc' case.
    it.each(['0', '101', '1.5', '-5', '1e2'])(
      'rejects %s, keeps the size and announces it in text',
      value => {
        const { fixture, input, message, open, type, key } = setup();
        open();
        type(value);
        key('Enter');
        expect(fixture.componentInstance.pageSize()).toBe(10);
        expect(input()?.getAttribute('aria-invalid')).toBe('true');
        expect(message()).toBe('Ingresá un número entero entre 1 y 100');
        const errorId = fixture.nativeElement.querySelector('.tpi-pager-size-field .tpi-err').id;
        expect(input()?.getAttribute('aria-describedby')).toContain(errorId);
      },
    );

    it('honours the bounds and the invalid label', () => {
      const { fixture, message, open, type, key } = setup({
        minPageSize: 5,
        maxPageSize: 50,
        customPageSizeInvalidLabel: 'Out of range',
      });
      open();
      type('4');
      key('Enter');
      expect(message()).toBe('Out of range');
      type('50');
      key('Enter');
      expect(fixture.componentInstance.pageSize()).toBe(50);
    });

    it('reverts on Escape without changing the size', () => {
      const { fixture, host, input, open, type, key } = setup();
      open();
      type('40');
      key('Escape');
      expect(fixture.componentInstance.pageSize()).toBe(10);
      expect(input()).toBeNull();
      expect(host.querySelector('.tpi-pager-size [role="combobox"]')?.textContent?.trim()).toBe(
        '10',
      );
    });

    it('hides the whole picker, custom entry included, without options', () => {
      const { host } = setup({ pageSizeOptions: [] });
      expect(host.querySelector('.tpi-pager-size')).toBeNull();
    });
  });

  it('emits page 0 before the new pageSize', () => {
    const fixture = TestBed.createComponent(GenericPagination);
    fixture.componentRef.setInput('total', 48);
    fixture.componentRef.setInput('pageSizeOptions', [10, 25]);
    fixture.componentInstance.go(3);
    const events: string[] = [];
    fixture.componentInstance.page.subscribe(p => events.push(`page ${p}`));
    fixture.componentInstance.pageSize.subscribe(s => events.push(`size ${s}`));
    fixture.componentInstance.setPageSize('25');
    expect(events).toEqual(['page 0', 'size 25']);
  });
});
