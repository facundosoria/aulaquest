import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericHeatmap } from './heatmap';

describe('GenericHeatmap', () => {
  const render = (inputs: Record<string, unknown>) => {
    const fixture = TestBed.createComponent(GenericHeatmap);
    const base = {
      rows: ['Mon', 'Tue'],
      columns: ['09h', '10h'],
      values: [
        [0, 5],
        [10, null],
      ],
    };
    for (const [name, value] of Object.entries({ ...base, ...inputs }))
      fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    return { fixture, root: fixture.nativeElement as HTMLElement };
  };

  it('should render a table with row and column headers and a caption', () => {
    const { root } = render({ caption: 'Submissions' });
    expect(root.querySelector('caption')?.textContent?.trim()).toBe('Submissions');
    expect(Array.from(root.querySelectorAll('thead th'), h => h.textContent?.trim())).toEqual([
      '09h',
      '10h',
    ]);
    expect(root.querySelectorAll('tbody th[scope="row"]')).toHaveLength(2);
    expect(root.querySelectorAll('.tpi-heatmap-cell')).toHaveLength(4);
  });

  it('should print the values as text so colour is not the only signal', () => {
    const { root } = render({});
    const text = Array.from(root.querySelectorAll('.tpi-heatmap-cell'), c => c.textContent?.trim());
    expect(text).toEqual(['0', '5', '10', '–']);
  });

  it('should scale the colour between min and max and leave empty cells flat', () => {
    const { root } = render({});
    const cells = Array.from(root.querySelectorAll<HTMLElement>('.tpi-heatmap-cell'));
    expect(cells[0].style.getPropertyValue('--tpi-heat')).toBe('0%');
    expect(cells[1].style.getPropertyValue('--tpi-heat')).toBe('50%');
    expect(cells[2].style.getPropertyValue('--tpi-heat')).toBe('100%');
    expect(cells[3].classList.contains('is-empty')).toBe(true);
  });

  it('should honour a fixed min and max and clamp outside values', () => {
    const { root } = render({ min: 0, max: 5 });
    const cells = Array.from(root.querySelectorAll<HTMLElement>('.tpi-heatmap-cell'));
    expect(cells[2].style.getPropertyValue('--tpi-heat')).toBe('100%');
    expect(cells[1].classList.contains('is-inverse')).toBe(true);
  });

  it('should format values and keep them available when hidden visually', () => {
    const { root } = render({ valueFormat: (v: number) => `${v} u`, showValues: false });
    const hidden = Array.from(root.querySelectorAll('.tpi-heatmap-sr'), e => e.textContent?.trim());
    expect(hidden).toEqual(['0 u', '5 u', '10 u']);
  });

  it('should draw no NaN for empty or uniform data', () => {
    for (const values of [[], [[3, 3]]]) {
      const { root } = render({ values, rows: ['a'], columns: ['x', 'y'] });
      expect(root.innerHTML).not.toMatch(/NaN|Infinity/);
    }
  });

  it('should be static by default and emit selections when interactive', () => {
    const { fixture, root } = render({});
    expect(root.querySelector('button')).toBeNull();
    fixture.componentRef.setInput('interactive', true);
    fixture.detectChanges();
    const selections: unknown[] = [];
    fixture.componentInstance.cellSelect.subscribe(s => selections.push(s));
    const buttons = root.querySelectorAll('button');
    expect(buttons[1].getAttribute('aria-label')).toBe('Mon, 10h: 5');
    buttons[1].click();
    expect(selections).toEqual([
      { row: 0, column: 1, rowLabel: 'Mon', columnLabel: '10h', value: 5 },
    ]);
  });
});
