import { TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { BadgeCatalog, BadgeStat } from '../../data-access/badges/badges.models';
import { BadgeStatsComponent } from './badge-stats.component';

const badge = (id: string, name: string, extra: Partial<BadgeCatalog> = {}): BadgeCatalog => ({
  badgeId: id,
  code: 'generic_star',
  name,
  description: `Regla de ${name}`,
  type: 'CROSS_CUTTING',
  origin: 'TEACHER',
  ...extra,
});

const BADGES = [
  badge('a', 'Constante'),
  badge('b', 'Veloz'),
  badge('c', 'Perfecta'),
  badge('d', 'Apagada', { origin: 'SYSTEM', hidden: true }),
];

const STATS: BadgeStat[] = [
  { badgeId: 'a', earned: 3, totalStudents: 10 },
  { badgeId: 'b', earned: 7, totalStudents: 10 },
  { badgeId: 'c', earned: 0, totalStudents: 10 },
  { badgeId: 'd', earned: 0, totalStudents: 10 },
];

function render(badges: BadgeCatalog[], stats: BadgeStat[]): { el: HTMLElement; opened: string[] } {
  TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  const fixture = TestBed.createComponent(BadgeStatsComponent);
  const opened: string[] = [];
  fixture.componentInstance.openBadge.subscribe(id => opened.push(id));
  fixture.componentRef.setInput('badges', badges);
  fixture.componentRef.setInput('stats', stats);
  fixture.detectChanges();
  return { el: fixture.nativeElement as HTMLElement, opened };
}

describe('BadgeStatsComponent', () => {
  it('says how the course is going: the share of the possible badges already earned', () => {
    const { el } = render(BADGES, STATS);

    // Three badges are on and ten students: 30 possible, 10 awarded. «Apagada» is not counted.
    expect(el.querySelector('.percent-value')?.textContent).toContain('33%');
    const summary = el.querySelector('.headline')?.textContent ?? '';
    expect(summary).toContain('10 de las 30 insignias');
    expect(summary).toContain('10 alumnos');
    expect(summary).toContain('ganó 1');
  });

  it('splits the badges between the ones that do well, the ones few earn and the ones nobody has', () => {
    const { el } = render(BADGES, STATS);

    const legend = el.querySelector('.split-legend')?.textContent ?? '';
    expect(legend).toContain('Andan bien: 1');
    expect(legend).toContain('La gana poca gente: 1');
    expect(legend).toContain('Nadie la ganó: 1');
  });

  it('lists first what to review, the badges nobody earned before the ones few earn, with their rule', () => {
    const { el } = render(BADGES, STATS);

    const items = [...el.querySelectorAll('.review-item')].map(i => i.textContent ?? '');
    expect(items).toHaveLength(2);
    expect(items[0]).toContain('Perfecta');
    expect(items[0]).toContain('Nadie');
    expect(items[0]).toContain('Regla de Perfecta');
    expect(items[1]).toContain('Constante');
    expect(items[1]).toContain('3 de 10');
    expect(el.querySelector('.review-item.is-none')?.textContent).toContain('Perfecta');
  });

  it('does not list a badge that does well, nor one that is turned off, as something to review', () => {
    const { el } = render(BADGES, STATS);

    const review = el.querySelector('.review')?.textContent ?? '';
    expect(review).not.toContain('Veloz');
    expect(review).not.toContain('Apagada');
  });

  it('asks for the detail of a badge from its row', () => {
    const { el, opened } = render(BADGES, STATS);

    el.querySelector<HTMLButtonElement>('.review-item button')?.click();

    expect(opened).toEqual(['c']);
  });

  it('keeps the full list folded, the most earned first, and marks the badge that is turned off', () => {
    const { el } = render(BADGES, STATS);

    expect(el.querySelector('generic-disclosure')?.textContent).toContain('Ver las 4 insignias');
    const rows = [...el.querySelectorAll('.all-row')].map(r => r.textContent ?? '');
    expect(rows[0]).toContain('Veloz');
    expect(rows[0]).toContain('7 de 10 alumnos');
    expect(rows.find(r => r.includes('Perfecta'))).toContain('Nadie la ganó todavía');
    expect(rows.find(r => r.includes('Apagada'))).toContain('Oculta');
  });

  it('lists every badge to review, and the number in the title is the number listed', () => {
    const many = Array.from({ length: 8 }, (_, i) => badge(`n${i}`, `Nadie ${i}`));
    const { el } = render(
      many,
      many.map(b => ({ badgeId: b.badgeId, earned: 0, totalStudents: 10 })),
    );

    expect(el.querySelectorAll('.review-item')).toHaveLength(8);
    expect(el.querySelector('#stats-review-title')?.textContent).toContain('Para revisar · 8');
  });

  it('says every badge is being earned when none needs review', () => {
    const { el } = render(
      [badge('a', 'Constante')],
      [{ badgeId: 'a', earned: 9, totalStudents: 10 }],
    );

    expect(el.querySelector('.review')).toBeNull();
    expect(el.textContent).toContain('Todas las insignias se están ganando');
  });

  it('asks for students instead of showing zeros when the course has none', () => {
    const { el } = render(
      BADGES,
      STATS.map(s => ({ ...s, totalStudents: 0 })),
    );

    expect(el.querySelector('.overview')).toBeNull();
    expect(el.textContent).toContain('Todavía no hay alumnos activos');
  });
});
