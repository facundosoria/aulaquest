import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseGradeChallenge } from '../../data-access/cohort-grades.models';
import { StudentAttemptsTableComponent } from './student-attempts-table.component';

const challenge = (
  id: string,
  changes: Partial<CourseGradeChallenge> = {},
): CourseGradeChallenge => ({
  challengeId: id,
  title: `Desafío ${id}`,
  contentType: 'THEORETICAL',
  mandatory: true,
  weight: null,
  approvalThreshold: null,
  bestScore: null,
  countedScore: null,
  countedAttemptId: null,
  verdict: null,
  status: 'IN_PROGRESS',
  attemptsUsed: 1,
  attemptsLeft: 2,
  pendingCorrection: false,
  attempts: [],
  ...changes,
});

describe('StudentAttemptsTableComponent', () => {
  let fixture: ComponentFixture<StudentAttemptsTableComponent>;
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const component = (): StudentAttemptsTableComponent => fixture.componentInstance;

  const render = (challenges: CourseGradeChallenge[], cards = false): void => {
    fixture.componentRef.setInput('challenges', challenges);
    fixture.componentRef.setInput('cards', cards);
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [StudentAttemptsTableComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(StudentAttemptsTableComponent);
  });

  it('renders one table row per challenge', () => {
    render([challenge('a'), challenge('b'), challenge('c')]);
    expect(root().querySelectorAll('tbody tr')).toHaveLength(3);
  });

  it('labels the columns like the gradebook, with experience and coins', () => {
    render([challenge('a')]);
    const headers = Array.from(root().querySelectorAll('th')).map(th => th.textContent?.trim());
    expect(headers.join(' | ')).toContain('Desafío');
    expect(headers.join(' | ')).toContain('Nota que cuenta');
    expect(headers.join(' | ')).toContain('XP');
    expect(headers.join(' | ')).toContain('Monedas');
    expect(headers.join(' | ')).toContain('Intentos');
  });

  it('describes the type and whether the challenge is mandatory', () => {
    render([challenge('a'), challenge('b', { contentType: 'PRACTICAL', mandatory: false })]);
    expect(
      component()
        .rows()
        .map(row => row.meta),
    ).toEqual(['Teórico · Obligatorio', 'Práctico · Optativo']);
  });

  it('omits the mandatory part when the course does not say it', () => {
    render([challenge('a', { mandatory: null })]);
    expect(component().rows()[0].meta).toBe('Teórico');
  });

  it('picks the book icon for theory and the swords for practice', () => {
    render([
      challenge('t'),
      challenge('p', { contentType: 'PRACTICAL' }),
      challenge('n', { contentType: null as unknown as 'PRACTICAL' }),
    ]);
    expect(
      component()
        .rows()
        .map(row => row.icon),
    ).toEqual(['book', 'swords', null]);
  });

  it('shows the counted score out of one hundred', () => {
    render([challenge('a', { countedScore: 75, verdict: 'PASSED', status: 'COMPLETED' })]);
    expect(component().rows()[0].scoreLabel).toContain('75');
    expect(component().rows()[0].scoreLabel).toContain('100');
  });

  it('paints a passed score green and a failed score red', () => {
    render([
      challenge('a', { countedScore: 90, verdict: 'PASSED', status: 'COMPLETED' }),
      challenge('b', { countedScore: 10, verdict: 'FAILED', status: 'FAILED' }),
    ]);
    expect(root().querySelector('.score.passed')).not.toBeNull();
    expect(root().querySelector('.score.failed')).not.toBeNull();
  });

  it('shows a dash while no score counts yet', () => {
    render([challenge('a')]);
    expect(component().rows()[0].scoreLabel).toBeNull();
    expect(root().querySelector('.score')?.textContent?.trim()).toBe('—');
  });

  it('shows used attempts out of the allowed ones', () => {
    render([challenge('a', { attemptsUsed: 2, attemptsLeft: 1 })]);
    expect(component().rows()[0].attemptsLabel).toBe('2 de 3');
  });

  it('shows recovery attempts separately from the regular allowance', () => {
    const extra = { category: 'RECOVERY' } as CourseGradeChallenge['attempts'][number];
    render([challenge('a', { attemptsUsed: 0, attemptsLeft: 2, attempts: [extra] })]);
    expect(component().rows()[0].attemptsLabel).toBe('1 extra');
    render([challenge('a', { attemptsUsed: 1, attemptsLeft: 1, attempts: [extra] })]);
    expect(component().rows()[0].attemptsLabel).toBe('1 de 2 · 1 extra');
  });

  it('falls back to the attempt list when the count is missing', () => {
    render([
      challenge('a', {
        attemptsUsed: null as unknown as number,
        attemptsLeft: null,
        attempts: [{} as CourseGradeChallenge['attempts'][number]],
      }),
    ]);
    expect(component().rows()[0].attemptsLabel).toBe('1 de 1');
  });

  it('shows the experience and coins earned in each challenge', () => {
    render([challenge('a', { xp: 120, coins: 15 })]);
    expect(component().rows()[0].xp).toBe(120);
    expect(component().rows()[0].coins).toBe(15);
    expect(root().textContent).toContain('120');
  });

  it('prefers the reward snapshot over the plain amounts', () => {
    render([challenge('a', { xp: 1, coins: 1, xpReward: 80, coinsReward: 9 })]);
    expect(component().rows()[0].xp).toBe(80);
    expect(component().rows()[0].coins).toBe(9);
  });

  it('leaves zero or missing rewards empty', () => {
    render([challenge('a', { xp: 0, coins: null })]);
    expect(component().rows()[0].xp).toBeNull();
    expect(component().rows()[0].coins).toBeNull();
  });

  it('names an untitled challenge instead of leaving the cell blank', () => {
    render([challenge('a', { title: '   ' })]);
    expect(component().rows()[0].title).toBe('Desafío sin título disponible');
  });

  it('marks a failed challenge with a danger badge', () => {
    render([challenge('a', { countedScore: 10, verdict: 'FAILED', status: 'FAILED' })]);
    expect(root().querySelector('generic-badge')?.textContent).toContain('Desaprobado');
  });

  it('asks the page to open the drawer when a row is clicked', () => {
    render([challenge('a'), challenge('b')]);
    const opened: string[] = [];
    component().selectionChange.subscribe(id => opened.push(id));
    root().querySelectorAll<HTMLElement>('tbody tr')[1].click();
    expect(opened).toEqual(['b']);
  });

  it('asks the page to open the drawer from the eye button', () => {
    render([challenge('a')]);
    const opened: string[] = [];
    component().selectionChange.subscribe(id => opened.push(id));
    root().querySelector<HTMLButtonElement>('button.row-detail')!.click();
    expect(opened).toContain('a');
  });

  it('names the eye button after its challenge for screen readers', () => {
    render([challenge('a')]);
    expect(root().querySelector('button.row-detail')?.getAttribute('aria-label')).toBe(
      'Ver los intentos de Desafío a',
    );
  });

  it('renders cards instead of the table when asked', () => {
    render([challenge('a'), challenge('b')], true);
    expect(root().querySelector('table')).toBeNull();
    expect(root().querySelectorAll('ul.cards > li')).toHaveLength(2);
  });

  it('shows the rewards and attempts on each card', () => {
    render([challenge('a', { xp: 40, coins: 3, attemptsUsed: 1, attemptsLeft: 0 })], true);
    const card = root().querySelector('ul.cards > li')!;
    expect(card.textContent).toContain('40');
    expect(card.textContent).toContain('Intentos: 1 de 1');
  });

  it('opens the drawer from the card button', () => {
    render([challenge('a')], true);
    const opened: string[] = [];
    component().selectionChange.subscribe(id => opened.push(id));
    root().querySelector<HTMLButtonElement>('button.card-detail')!.click();
    expect(opened).toEqual(['a']);
  });

  it('highlights the card whose attempts are open', () => {
    render([challenge('a'), challenge('b')], true);
    fixture.componentRef.setInput('selectedChallengeId', 'b');
    fixture.detectChanges();
    const selected = root().querySelectorAll('.card.selected');
    expect(selected).toHaveLength(1);
    expect(selected[0].textContent).toContain('Desafío b');
  });

  it('ignores a selection without an id', () => {
    render([challenge('a')]);
    const opened: string[] = [];
    component().selectionChange.subscribe(id => opened.push(id));
    component().select({ id: '' });
    expect(opened).toEqual([]);
  });
});
