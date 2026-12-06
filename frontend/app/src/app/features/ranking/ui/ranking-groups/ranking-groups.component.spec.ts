import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { RankedGroup } from '../../domain/ranking.rules';
import { RankingGroupsComponent } from './ranking-groups.component';

function group(position: number, over: Partial<RankedGroup> = {}): RankedGroup {
  return {
    id: `g${position}`,
    name: `Equipo ${position}`,
    position,
    size: 5,
    avgXp: 1000 - position * 100,
    avgScore: null,
    members: [],
    ...over,
  };
}

function render(
  groups: RankedGroup[],
  order: 'XP' | 'SCORE' = 'XP',
): {
  el: HTMLElement;
  component: RankingGroupsComponent;
} {
  TestBed.configureTestingModule({
    imports: [RankingGroupsComponent],
    providers: [provideSpanishI18n()],
  });
  const fixture = TestBed.createComponent(RankingGroupsComponent);
  fixture.componentRef.setInput('groups', groups);
  fixture.componentRef.setInput('order', order);
  fixture.detectChanges();
  return { el: fixture.nativeElement as HTMLElement, component: fixture.componentInstance };
}

describe('RankingGroupsComponent', () => {
  it('lists each group with its place, its members and its averages', () => {
    const { el } = render([group(1, { size: 1, avgScore: 72.5 }), group(2)]);
    const rows = [...el.querySelectorAll('.group-card')];

    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('#1');
    expect(rows[0].textContent).toContain('Equipo 1');
    expect(rows[0].textContent).toContain('1 integrante');
    expect(rows[0].textContent).toContain('900');
    expect(rows[0].textContent).toContain('72.5');
    expect(rows[1].textContent).toContain('5 integrantes');
    expect(rows[1].textContent).toContain('Sin nota');
  });

  it('puts the average that ranks first: the grade in grade mode', () => {
    const { el } = render([group(1)], 'SCORE');
    const lead = el.querySelector('.metric.lead dt');

    expect(lead?.textContent).toContain('Nota promedio');
  });

  it('opens a group from its name', () => {
    const { el, component } = render([group(1)]);
    const opened: RankedGroup[] = [];
    component.opened.subscribe(g => opened.push(g));

    el.querySelector<HTMLButtonElement>('.group-name')!.click();

    expect(opened.map(g => g.id)).toEqual(['g1']);
  });

  it('says there is nothing to compare without groups', () => {
    const { el } = render([]);

    expect(el.textContent).toContain('No hay grupos para comparar');
  });
});
