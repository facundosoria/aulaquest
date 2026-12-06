import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GradebookRow } from '../../data-access/cohort-grades.models';
import { CohortGradesCardsComponent } from './cohort-grades-cards.component';

const row = (overrides: Partial<GradebookRow>): GradebookRow => ({
  student: { userId: 'u1', fullName: 'Pérez, Ana', studentNumber: '41200', groupIds: [] },
  finalScore: 80,
  status: 'APPROVED',
  cells: [],
  passedChallenges: 2,
  pendingCorrections: 0,
  ...overrides,
});

describe('CohortGradesCardsComponent', () => {
  let fixture: ComponentFixture<CohortGradesCardsComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortGradesCardsComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortGradesCardsComponent);
    fixture.componentRef.setInput('rows', [
      row({}),
      row({
        student: { userId: 'u2', fullName: 'Gómez, Luis', studentNumber: null, groupIds: [] },
        finalScore: null,
        status: 'IN_PROGRESS',
        passedChallenges: 0,
        pendingCorrections: 1,
      }),
    ]);
    fixture.componentRef.setInput('challengeCount', 3);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
  });

  it('renders one headed card per student with the current/final grade, status and progress', () => {
    const cards = Array.from(host.querySelectorAll('ul.cards > li')).map(card =>
      (card.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );
    expect(host.querySelectorAll('h3')).toHaveLength(2);
    expect(cards[0]).toContain('Pérez, Ana');
    expect(cards[0]).toContain('Legajo 41200');
    expect(cards[0]).toContain('Nota final');
    expect(cards[0]).toContain('80');
    expect(cards[0]).toContain('Aprobado');
    expect(cards[0]).toContain('2 de 3 desafíos aprobados');
    expect(cards[0]).toContain('Sin correcciones pendientes');
    expect(cards[1]).not.toContain('Sin legajo');
    expect(cards[1]).toContain('Nota actual');
    expect(cards[1]).toContain('En curso');
    expect(cards[1]).toContain('1 pendientes de corrección');
  });

  it('asks for the drawer from the card action and never grows the card in place', () => {
    const picked: string[] = [];
    fixture.componentInstance.selectionChange.subscribe(id => picked.push(id));
    const action = (): HTMLButtonElement | null =>
      host.querySelector<HTMLButtonElement>('li button.open');

    expect((action()?.textContent ?? '').replace(/\s+/g, ' ').trim()).toBe('Ver desglose');
    expect(action()?.getAttribute('aria-label')).toBe('Ver desglose de Pérez, Ana');
    expect(action()?.getAttribute('aria-haspopup')).toBe('dialog');
    expect(action()?.hasAttribute('aria-expanded')).toBe(false);

    action()?.click();
    expect(picked).toEqual(['u1']);
    expect(host.querySelector('app-cohort-grade-breakdown')).toBeNull();
    expect(host.querySelector('.expanded')).toBeNull();
    expect(host.querySelectorAll('ul.cards > li')).toHaveLength(2);
  });

  it('displays challenge score and badge instead of progress when challengeCount is 1', () => {
    fixture.componentRef.setInput('challengeCount', 1);
    fixture.componentRef.setInput('singleChallengeFiltered', true);
    fixture.componentRef.setInput('rows', [
      row({
        cells: [{ challengeId: 'c1', score: 85, state: 'passed' }],
      }),
    ]);
    fixture.detectChanges();

    const card = (host.querySelector('ul.cards > li')?.textContent ?? '')
      .replace(/\s+/g, ' ')
      .trim();
    expect(card).toContain('Desafío');
    expect(card).toContain('85');
    expect(card).toContain('Aprobado');
    expect(card).not.toContain('desafíos aprobados');
  });
});
