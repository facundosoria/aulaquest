import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { RankingRow } from '../../data-access/ranking.models';
import type { RankedGroup } from '../../domain/ranking.rules';
import { RankingGroupDetailComponent } from './ranking-group-detail.component';

function member(position: number, over: Partial<RankingRow> = {}): RankingRow {
  return {
    studentId: `s${position}`,
    position,
    name: 'Ana',
    lastName: `N${position}`,
    fileNumber: '',
    avatar: {} as RankingRow['avatar'],
    xpTotal: 500 - position,
    levelProgressPct: null,
    nodeLevel: 1,
    percentile: 0,
    zone: 'none',
    badges: 0,
    lives: 3,
    coins: 0,
    lostLives: 0,
    completedExercises: 0,
    mandatoryPassedPct: 0,
    avgScore: null,
    ...over,
  };
}

describe('RankingGroupDetailComponent', () => {
  it('shows the averages of the group and each member with their place in the course', () => {
    const group: RankedGroup = {
      id: 'g1',
      name: 'Equipo 1',
      position: 2,
      size: 2,
      avgXp: 300,
      avgScore: 80,
      members: [member(3, { avgScore: 80 }), member(9)],
    };
    TestBed.configureTestingModule({
      imports: [RankingGroupDetailComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(RankingGroupDetailComponent);
    fixture.componentRef.setInput('group', group);
    fixture.componentRef.setInput('total', 8);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const members = [...el.querySelectorAll('.member')].map(m =>
      [...m.querySelectorAll('span')].map(span => span.textContent?.trim()).join(' '),
    );

    expect(el.textContent).toContain('Equipo 1');
    expect(el.textContent).toContain('Puesto 2 de 8 grupos');
    expect(el.textContent).toContain('XP promedio');
    expect(members).toEqual(['#3 Ana N3 497 XP 80', '#9 Ana N9 491 XP Sin nota']);
    // Only what a group has: no lives, streak or promotion here.
    expect(el.textContent).not.toContain('Vidas');
    expect(el.textContent).not.toContain('Racha');
  });
});
