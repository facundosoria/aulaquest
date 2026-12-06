import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericRankingLeaderboard } from './ranking-leaderboard';
import { GenericRankingRow, GenericRankingSort } from './ranking-leaderboard.models';

const ROWS: GenericRankingRow[] = [
  {
    id: 'a',
    rank: 1,
    name: 'Ana Gómez',
    xp: 900,
    mandatoryProgress: 100,
    livesLost: 0,
    tags: [{ label: 'P90', tone: 'success' }],
  },
  { id: 'b', rank: 2, name: 'Bruno Pérez', xp: 700, mandatoryProgress: 80, livesLost: 2 },
  { id: 'c', rank: 3, name: 'Carla Ruiz', xp: 500, mandatoryProgress: 40, livesLost: 5 },
  { id: 'd', rank: 4, name: 'Dante Silva', xp: 300, mandatoryProgress: 10, livesLost: 1 },
];

describe('GenericRankingLeaderboard', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericRankingLeaderboard);
    fixture.componentRef.setInput('items', ROWS);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const sorts: GenericRankingSort[] = [];
    fixture.componentInstance.sortChange.subscribe(s => sorts.push(s));
    const heads = () => Array.from(el.querySelectorAll<HTMLElement>('thead th'));
    const names = () =>
      Array.from(el.querySelectorAll('tbody .student-name')).map(n => n.textContent?.trim());
    const press = (index: number) => {
      (heads()[index].querySelector('button') as HTMLButtonElement).click();
      fixture.detectChanges();
    };
    return { fixture, el, sorts, heads, names, press };
  }

  it('is a semantic table with a caption and scoped column headers', () => {
    const { el, heads } = setup({ caption: 'Course ranking' });
    expect(el.querySelector('table caption')?.textContent?.trim()).toBe('Course ranking');
    expect(heads().every(th => th.getAttribute('scope') === 'col')).toBe(true);
    expect(heads().map(th => th.textContent?.trim())).toEqual([
      'Puesto',
      'Estudiante',
      'XP',
      'Obligatorias',
    ]);
  });

  it('lists every student in rank order with avatar, tags and the XP value', () => {
    const { el, names } = setup();
    expect(names()).toEqual(['Ana Gómez', 'Bruno Pérez', 'Carla Ruiz', 'Dante Silva']);
    const first = el.querySelector('tbody tr') as HTMLElement;
    expect(first.querySelector('generic-avatar')).toBeTruthy();
    expect(first.querySelector('generic-badge')?.textContent).toContain('P90');
    expect(first.textContent).toContain('900');
    expect(first.querySelector('generic-progress')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('draws the podium second-first-third and hides it from assistive technology', () => {
    const { el } = setup();
    const podium = el.querySelector('.podium') as HTMLElement;
    expect(podium.getAttribute('aria-hidden')).toBe('true');
    const places = Array.from(podium.querySelectorAll('.place')).map(
      p => p.querySelector('.place-name')?.textContent,
    );
    expect(places).toEqual(['Bruno Pérez', 'Ana Gómez', 'Carla Ruiz']);
    expect(podium.querySelector('.place-1 .medal')?.textContent?.trim()).toBe('1');
  });

  it('omits the podium when asked or when there are no rows', () => {
    expect(setup({ podium: false }).el.querySelector('.podium')).toBeNull();
    expect(setup({ items: [] }).el.querySelector('.podium')).toBeNull();
  });

  it('highlights the current user with aria-current and a visible badge', () => {
    const { el } = setup({ currentUserId: 'b' });
    const rows = el.querySelectorAll('tbody tr');
    expect(rows[1].classList).toContain('is-me');
    expect(rows[1].getAttribute('aria-current')).toBe('true');
    expect(rows[1].textContent).toContain('Vos');
    expect(rows[0].hasAttribute('aria-current')).toBe(false);
    expect(el.querySelector('.place.is-me .place-name')?.textContent).toBe('Bruno Pérez');
  });

  it('falls back to the rank order when the sorted column disappears', () => {
    const { fixture, press, names, heads } = setup({ canManage: true });
    press(4);
    press(4);
    expect(names()[0]).toBe('Carla Ruiz');
    fixture.componentRef.setInput('canManage', false);
    fixture.detectChanges();
    expect(names()).toEqual(['Ana Gómez', 'Bruno Pérez', 'Carla Ruiz', 'Dante Silva']);
    expect(heads()[0].getAttribute('aria-sort')).toBe('ascending');
  });

  it('shows the lives column only with canManage and mandatory only with data', () => {
    expect(setup().heads().length).toBe(4);
    expect(
      setup({ canManage: true })
        .heads()
        .map(th => th.textContent?.trim()),
    ).toContain('Vidas perdidas');
    const noMandatory = setup({
      items: ROWS.map(row => ({ ...row, mandatoryProgress: undefined })),
    });
    expect(noMandatory.heads().map(th => th.textContent?.trim())).not.toContain('Obligatorias');
  });

  it('sorts by a column, flips on repeat, sets aria-sort, emits and announces', () => {
    const { el, heads, names, press, sorts } = setup();
    press(2);
    expect(names()).toEqual(['Dante Silva', 'Carla Ruiz', 'Bruno Pérez', 'Ana Gómez']);
    expect(heads()[2].getAttribute('aria-sort')).toBe('ascending');
    expect(heads()[0].hasAttribute('aria-sort')).toBe(false);
    press(2);
    expect(names()[0]).toBe('Ana Gómez');
    expect(heads()[2].getAttribute('aria-sort')).toBe('descending');
    expect(sorts).toEqual([
      { key: 'xp', direction: 'asc' },
      { key: 'xp', direction: 'desc' },
    ]);
    expect(el.querySelector('[role=status]')?.textContent).toContain(
      'Ordenado por XP, descendente',
    );
  });

  it('sorts by name alphabetically and keeps the podium by rank', () => {
    const { el, names, press } = setup();
    press(1);
    press(1);
    expect(names()[0]).toBe('Dante Silva');
    expect(el.querySelector('.podium .place-1 .place-name')?.textContent).toBe('Ana Gómez');
  });

  it('accepts partial label overrides', () => {
    const { heads } = setup({ labels: { student: 'Student', you: 'You' } });
    expect(heads()[1].textContent?.trim()).toBe('Student');
    expect(heads()[0].textContent?.trim()).toBe('Puesto');
  });

  it('shows an empty row without items', () => {
    const { el } = setup({ items: [] });
    expect(el.querySelector('tbody td.empty')).toBeTruthy();
  });

  it('draws a partial podium for fewer than three students and handles tied ranks', () => {
    const { el } = setup({
      items: [
        { id: 'a', rank: 1, name: 'Ana', xp: 900 },
        { id: 'b', rank: 1, name: 'Bruno', xp: 900 },
      ],
    });
    const places = el.querySelectorAll('.podium .place');
    expect(places).toHaveLength(2);
    expect(places[0].querySelector('.medal')?.textContent?.trim()).toBe('1');
    expect(places[1].querySelector('.medal')?.textContent?.trim()).toBe('1');
  });
});
