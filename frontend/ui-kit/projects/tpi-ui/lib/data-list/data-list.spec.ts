import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericDataList, GenericDataValue } from './data-list';

@Component({
  imports: [GenericDataList, GenericDataValue],
  template: `
    <generic-data-list
      [columns]="4"
      [items]="[
        { label: 'Pruebas', key: 'tests', value: '12 de 12' },
        { label: 'Archivo', value: 'a.py' },
        { label: 'Devolución', value: 'Muy bien', wide: true },
      ]"
    >
      <ng-template genericDataValue="tests" let-item
        ><b class="custom">{{ item.value }}</b></ng-template
      >
    </generic-data-list>
  `,
})
class Host {}

describe('GenericDataList', () => {
  const render = (inputs: Record<string, unknown>) => {
    const fixture = TestBed.createComponent(GenericDataList);
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  it('renders each pair as dt/dd inside a dl', () => {
    const root = render({
      items: [
        { label: 'Cohorte', value: 'MSI 2026 - C1' },
        { label: 'Vidas', value: 3 },
      ],
    });
    expect(root.querySelector('dl')).toBeTruthy();
    const terms = Array.from(root.querySelectorAll('dt'), dt => dt.textContent?.trim());
    const values = Array.from(root.querySelectorAll('dd'), dd => dd.textContent?.trim());
    expect(terms).toEqual(['Cohorte', 'Vidas']);
    expect(values).toEqual(['MSI 2026 - C1', '3']);
  });

  it('shows the empty text for missing values, but keeps 0', () => {
    const root = render({
      items: [
        { label: 'Aula', value: null },
        { label: 'Horario', value: '' },
        { label: 'Monedas', value: 0 },
      ],
      emptyText: 'Sin dato',
    });
    const values = Array.from(root.querySelectorAll('dd'), dd => dd.textContent?.trim());
    expect(values).toEqual(['Sin dato', 'Sin dato', '0']);
    expect(root.querySelectorAll('dd.empty')).toHaveLength(2);
  });

  it('renders a projected template for an item key, and plain text for the rest', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const values = root.querySelectorAll('dd');
    expect(values[0].querySelector('b.custom')?.textContent).toBe('12 de 12');
    expect(values[1].textContent?.trim()).toBe('a.py');
  });

  it('uses up to the given columns and lets wide items span the row', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const list = root.querySelector('dl') as HTMLElement;
    // Two non-wide items asked to use four columns fill the row in two.
    expect(list.style.getPropertyValue('--data-list-columns')).toBe('2');
    expect(list.style.getPropertyValue('--data-list-min')).toBe('12rem');
    const pairs = root.querySelectorAll('.pair');
    expect(pairs[2].classList).toContain('wide');
    expect(pairs[0].classList).not.toContain('wide');
  });

  it('keeps two columns and the 16rem minimum by default', () => {
    const list = render({
      items: [
        { label: 'A', value: 1 },
        { label: 'B', value: 2 },
        { label: 'C', value: 3 },
      ],
    }).querySelector('dl') as HTMLElement;
    expect(list.style.getPropertyValue('--data-list-columns')).toBe('2');
    expect(list.style.getPropertyValue('--data-list-min')).toBe('');
  });

  it('marks the host with dense only when asked', () => {
    expect(render({}).classList).not.toContain('dense');
    expect(render({ dense: '' }).classList).toContain('dense');
  });
});
