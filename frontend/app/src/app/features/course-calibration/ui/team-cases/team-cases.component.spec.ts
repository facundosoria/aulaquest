import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TeamAttemptView, TeamCriterionView } from '../../data-access/calibration-team-view';
import { TeamCasesComponent } from './team-cases.component';

const criterion = (overrides: Partial<TeamCriterionView> = {}): TeamCriterionView => ({
  key: 'AUTONOMY',
  criterion: 'Autonomía',
  resolution: 'AGREED',
  doubt: false,
  arbitrated: false,
  teacherLevel: 'medium',
  teamLevel: 'medium',
  matches: true,
  a: { level: 'medium', score: 60, turn: 1, citation: 'Usaría while y aumentaría el contador' },
  b: { level: 'medium', score: 62, turn: 1, citation: 'Aumento el contador en cada vuelta' },
  arbiter: null,
  ...overrides,
});

describe('TeamCasesComponent', () => {
  let fixture: ComponentFixture<TeamCasesComponent>;
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const show = (team: TeamAttemptView): void => {
    fixture.componentRef.setInput('team', team);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TeamCasesComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(TeamCasesComponent);
  });

  it('shows the levels of the teacher, A and B with their quotes when they agree', () => {
    show({
      incomplete: false,
      doubtfulCases: 0,
      cases: [{ caseId: '1', label: 'Caso 1', doubt: false, criteria: [criterion()] }],
    });
    expect(text()).toContain('Caso 1');
    expect(text()).toContain('Medio');
    expect(text()).toContain('Usaría while y aumentaría el contador');
    expect(text()).toContain('Los dos evaluadores eligieron el mismo nivel');
    expect(text()).not.toContain('Duda');
  });

  it('shows the arbiter and its rule when it settles a disagreement', () => {
    show({
      incomplete: false,
      doubtfulCases: 0,
      cases: [
        {
          caseId: '1',
          label: 'Caso 1',
          doubt: false,
          criteria: [
            criterion({
              resolution: 'ARBITER_B',
              arbitrated: true,
              teamLevel: 'high',
              teacherLevel: 'high',
              arbiter: { decision: 'CHOSEN', side: 'B', rule: 'skill:bloom' },
            }),
          ],
        },
      ],
    });
    expect(text()).toContain('Árbitro');
    expect(text()).not.toContain('skill:bloom');
    expect(text()).toContain('Se quedó con: Segundo evaluador.');
  });

  it('marks a case in doubt as a doubt and not as a hit', () => {
    show({
      incomplete: false,
      doubtfulCases: 1,
      cases: [
        {
          caseId: '1',
          label: 'Caso 1',
          doubt: true,
          criteria: [
            criterion({
              resolution: 'DOUBT',
              doubt: true,
              teamLevel: null,
              matches: null,
              arbitrated: true,
              arbiter: { decision: 'DOUBT', reason: 'ninguna regla lo resuelve' },
            }),
          ],
        },
      ],
    });
    expect(text()).toContain('Duda');
    expect(text()).toContain('1 caso(s) quedaron en duda');
    expect(text()).toContain('ninguna regla lo resuelve');
  });

  it('warns that the team is incomplete', () => {
    show({ incomplete: true, doubtfulCases: 0, cases: [] });
    expect(text()).toContain('Equipo incompleto');
    expect(text()).toContain('solo con el evaluador principal');
  });
});
