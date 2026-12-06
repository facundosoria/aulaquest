import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import {
  GradeChallengeProgress,
  isChallengeNotDelivered,
  splitGradeChallenges,
} from '../../data-access/student-progress.view';
import { StudentGradeChallengesComponent } from './student-grade-challenges.component';

const challenge = (overrides: Partial<GradeChallengeProgress> = {}): GradeChallengeProgress => ({
  challengeId: 'c1',
  title: 'Proyecto integrador',
  mandatory: true,
  countedScore: 80,
  verdict: 'PASSED',
  status: 'COMPLETED',
  attemptsUsed: 1,
  attemptsLeft: 2,
  pendingCorrection: false,
  ...overrides,
});

const passed = challenge({ challengeId: 'passed', title: 'Aprobado uno' });
const failed = challenge({
  challengeId: 'failed',
  title: 'Desaprobado uno',
  verdict: 'FAILED',
  countedScore: 30,
});
const pending = challenge({
  challengeId: 'pending',
  title: 'Pendiente uno',
  verdict: 'PENDING',
  countedScore: null,
  pendingCorrection: true,
});
const withoutVerdict = challenge({
  challengeId: 'none',
  title: 'Entregado sin nota',
  verdict: null,
  countedScore: null,
});
const notDelivered = challenge({
  challengeId: 'missing',
  title: 'Nunca entregado',
  verdict: null,
  countedScore: null,
  attemptsUsed: 0,
});

describe('splitGradeChallenges', () => {
  it('puts passed and failed with the graded and the rest with the ones not graded', () => {
    const groups = splitGradeChallenges([passed, pending, failed, withoutVerdict, notDelivered]);

    expect(groups.graded.map(item => item.challengeId)).toEqual(['passed', 'failed']);
    expect(groups.ungraded.map(item => item.challengeId)).toEqual(['pending', 'none', 'missing']);
  });

  it('loses no challenge', () => {
    const all = [passed, failed, pending, withoutVerdict, notDelivered];
    const groups = splitGradeChallenges(all);

    expect(groups.graded.length + groups.ungraded.length).toBe(all.length);
  });

  it('gives two empty lists for no challenges', () => {
    expect(splitGradeChallenges([])).toEqual({ graded: [], ungraded: [] });
  });
});

describe('isChallengeNotDelivered', () => {
  it('is true only without a verdict and with no attempt counted', () => {
    expect(isChallengeNotDelivered(notDelivered)).toBe(true);
    expect(isChallengeNotDelivered(withoutVerdict)).toBe(false);
    expect(isChallengeNotDelivered(pending)).toBe(false);
  });

  it('does not guess when Motor did not report the attempts', () => {
    expect(isChallengeNotDelivered(challenge({ verdict: null, attemptsUsed: null }))).toBe(false);
  });
});

describe('StudentGradeChallengesComponent', () => {
  let fixture: ComponentFixture<StudentGradeChallengesComponent>;

  const render = (challenges: readonly GradeChallengeProgress[]): HTMLElement => {
    fixture.componentRef.setInput('challenges', challenges);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const buttons = (root: HTMLElement): HTMLButtonElement[] =>
    Array.from(root.querySelectorAll<HTMLButtonElement>('generic-button button'));
  const clean = (element: Element | null): string =>
    (element?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const rows = (root: HTMLElement): string[] =>
    Array.from(root.querySelectorAll('li.challenge')).map(item => clean(item));

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [StudentGradeChallengesComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(StudentGradeChallengesComponent);
  });

  it('shows two buttons with the count of each list and no list in the card', () => {
    const root = render([passed, failed, pending, withoutVerdict]);

    expect(buttons(root).map(clean)).toEqual(['Corregidos (2)', 'Sin corregir (2)']);
    expect(root.querySelector('.actions li.challenge')).toBeNull();
  });

  it('opens the graded challenges in the drawer', () => {
    const root = render([passed, failed, pending]);

    buttons(root)[0].click();
    fixture.detectChanges();

    expect(clean(root.querySelector('generic-drawer'))).toContain('Desafíos corregidos');
    expect(rows(root).length).toBe(2);
    expect(rows(root)[0]).toContain('Aprobado uno');
    expect(rows(root)[0]).toContain('Aprobado');
    expect(rows(root)[1]).toContain('Desaprobado');
  });

  it('opens the challenges that are not graded, and tells a delivery from a missing one', () => {
    const root = render([passed, pending, withoutVerdict, notDelivered]);

    buttons(root)[1].click();
    fixture.detectChanges();

    const [pendingRow, noneRow, missingRow] = rows(root);
    expect(clean(root.querySelector('generic-drawer'))).toContain('Desafíos sin corregir');
    expect(pendingRow).toContain('Pendiente');
    expect(noneRow).toContain('Sin corregir');
    expect(missingRow).toContain('Sin entrega');
  });

  it('names a challenge without a title and flags the one waiting for a correction', () => {
    const root = render([
      challenge({ challengeId: 'untitled', title: null, verdict: 'FAILED' }),
      pending,
    ]);

    buttons(root)[0].click();
    fixture.detectChanges();
    expect(rows(root)[0]).toContain('Desafío sin título');

    buttons(root)[1].click();
    fixture.detectChanges();
    expect(rows(root)[0]).toContain('Corrección pendiente');
  });

  it('switches the list when the other button is pressed', () => {
    const root = render([passed, pending]);

    buttons(root)[0].click();
    fixture.detectChanges();
    expect(rows(root).join(' ')).toContain('Aprobado uno');

    buttons(root)[1].click();
    fixture.detectChanges();
    expect(rows(root).join(' ')).toContain('Pendiente uno');
    expect(rows(root).join(' ')).not.toContain('Aprobado uno');
  });

  it('disables the button of a list with nothing in it', () => {
    const root = render([passed, failed]);

    expect(buttons(root)[0].disabled).toBe(false);
    expect(buttons(root)[1].disabled).toBe(true);
    expect(clean(buttons(root)[1])).toBe('Sin corregir (0)');
  });

  it('keeps the same card size when the course has many challenges', () => {
    const many = Array.from({ length: 40 }, (_, index) =>
      challenge({ challengeId: `c${index}`, title: `Desafío ${index}` }),
    );
    const root = render(many);

    expect(root.querySelectorAll('li.challenge').length).toBe(0);
    expect(buttons(root).map(clean)).toEqual(['Corregidos (40)', 'Sin corregir (0)']);
  });
});
