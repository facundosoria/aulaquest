import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import {
  GenericPendingCorrection,
  GenericPendingCorrectionsWidget,
} from './pending-corrections-widget';

const NOW = new Date(2026, 10, 20, 10, 0);

const ITEMS: readonly GenericPendingCorrection[] = [
  {
    challengeId: 'p-last',
    title: 'TP Práctico sin IA',
    course: 'Programación IV',
    courseColor: 'petroleo',
    count: 3,
    practical: true,
  },
  {
    challengeId: 'p-urgent',
    title: 'TP 3 · Normalización',
    course: 'Base de Datos I · K2051',
    courseColor: 'lila',
    count: 4,
    aiDueAt: new Date(2026, 10, 20, 18, 0),
    practical: false,
  },
  {
    challengeId: 'p-tomorrow',
    title: 'Parcial 1 · Consultas SQL',
    course: 'Base de Datos I · K2051',
    courseColor: 'lila',
    count: 3,
    aiDueAt: new Date(2026, 10, 21, 14, 0),
    practical: false,
  },
];

describe('GenericPendingCorrectionsWidget', () => {
  it('orders urgent AI items first, renders 2 rows in 2x1 with header total, and emits grade', () => {
    const fixture = TestBed.createComponent(GenericPendingCorrectionsWidget);
    fixture.componentRef.setInput('items', ITEMS);
    fixture.componentRef.setInput('referenceDate', NOW);
    fixture.componentRef.setInput('size', '2x1');
    fixture.detectChanges();

    const graded: string[] = [];
    fixture.componentInstance.grade.subscribe(id => graded.push(id));

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.wc-count')?.textContent?.trim()).toBe('· 10 entregas');
    const rows = el.querySelectorAll('.tg-row');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('TP 3 · Normalización');
    expect(rows[0].textContent).toContain('La IA corrige hoy 18:00');
    expect(rows[1].textContent).toContain('Parcial 1 · Consultas SQL');

    (rows[0].querySelector('button') as HTMLButtonElement).click();
    expect(graded).toEqual(['p-urgent']);
  });

  it('renders total and most urgent item in 1x1 without header action link', () => {
    const fixture = TestBed.createComponent(GenericPendingCorrectionsWidget);
    fixture.componentRef.setInput('items', ITEMS);
    fixture.componentRef.setInput('referenceDate', NOW);
    fixture.componentRef.setInput('size', '1x1');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.wc-action')).toBeNull();
    expect(el.querySelector('.tg-1x1-total')?.textContent?.trim()).toBe('10');
    expect(el.textContent).toContain('TP 3 · Normalización');
  });

  it('renders empty state with optional nextClose', () => {
    const fixture = TestBed.createComponent(GenericPendingCorrectionsWidget);
    fixture.componentRef.setInput('items', []);
    fixture.componentRef.setInput('nextClose', {
      title: 'TP 4 · Índices',
      course: 'Base de Datos I',
      date: new Date(2026, 10, 25),
    });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Todo corregido');
    expect(el.textContent).toContain('Próximo cierre');
    expect(el.textContent).toContain('TP 4 · Índices');
  });

  describe('maxRows', () => {
    function render(maxRows?: number | null) {
      const fixture = TestBed.createComponent(GenericPendingCorrectionsWidget);
      fixture.componentRef.setInput('items', ITEMS);
      fixture.componentRef.setInput('referenceDate', NOW);
      fixture.componentRef.setInput('size', '2x1');
      if (maxRows !== undefined) fixture.componentRef.setInput('maxRows', maxRows);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    it('defaults to 2 rows', () => {
      expect(render().querySelectorAll('.tg-row').length).toBe(2);
    });

    it('honours a custom limit', () => {
      expect(render(1).querySelectorAll('.tg-row').length).toBe(1);
    });

    it('shows every row when null', () => {
      expect(render(null).querySelectorAll('.tg-row').length).toBe(3);
    });

    it('shows every row when Infinity', () => {
      expect(render(Infinity).querySelectorAll('.tg-row').length).toBe(3);
    });

    it('clamps negatives to 0 and falls back to 2 on NaN', () => {
      expect(render(-3).querySelectorAll('.tg-row').length).toBe(0);
      expect(render(NaN).querySelectorAll('.tg-row').length).toBe(2);
    });

    it('keeps the header count as the total', () => {
      expect(render(1).querySelector('.wc-count')?.textContent?.trim()).toBe('· 10 entregas');
    });
  });
});
