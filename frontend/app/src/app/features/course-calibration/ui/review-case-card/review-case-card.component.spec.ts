import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ReviewCase } from '../../data-access/bundle-review';
import { ReviewCaseCardComponent } from './review-case-card.component';

const DIMENSIONS = [
  { key: 'claridad', name: 'Claridad' },
  { key: 'autonomia', name: 'Autonomía' },
];

const CASE: ReviewCase = {
  id: 'a1',
  order: 0,
  transcript: [
    { role: 'TUTOR', content: '¿Qué probaste?', position: 1 },
    { role: 'STUDENT', content: 'No sé por dónde empezar', position: 0 },
  ],
  reference_scores: { claridad: 80, autonomia: 60 },
  score_sources: { claridad: 'TARGET', autonomia: 'MODEL_ACCEPTED' },
};

describe('ReviewCaseCardComponent', () => {
  let fixture: ComponentFixture<ReviewCaseCardComponent>;

  function render(item: ReviewCase): HTMLElement {
    TestBed.configureTestingModule({
      imports: [ReviewCaseCardComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(ReviewCaseCardComponent);
    fixture.componentRef.setInput('item', item);
    fixture.componentRef.setInput('number', 3);
    fixture.componentRef.setInput('dimensions', DIMENSIONS);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the conversation in order and each score with where it comes from', () => {
    const element = render(CASE);
    const chat = [...element.querySelectorAll('.chat li')].map(li => li.textContent);
    expect(chat[0]).toContain('No sé por dónde empezar');
    expect(chat[1]).toContain('¿Qué probaste?');
    const rows = element.querySelectorAll('.scores li');
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('80');
    expect(rows[0].textContent).toContain('calibrationFlow.review.source.TARGET');
    expect(rows[1].textContent).toContain('calibrationFlow.review.source.MODEL_ACCEPTED');
  });

  it('shows a level only when the score exactly matches an anchor', () => {
    const element = render(CASE);
    fixture.componentRef.setInput('dimensions', [
      { key: 'claridad', name: 'Claridad', levels: [{ level: 'high', score: 80 }] },
      { key: 'autonomia', name: 'Autonomía', levels: [{ level: 'medium', score: 50 }] },
    ]);
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.review.level.high');
    expect(element.textContent).not.toContain('calibrationFlow.review.level.medium');
  });

  it('shows no rehearsal column and no highlight when the case came without one', () => {
    const element = render(CASE);
    expect(element.textContent).not.toContain('calibrationFlow.review.rehearsal');
    expect(element.querySelector('.doubtful')).toBeNull();
  });

  it('shows the rehearsal only as a comparison and highlights a big gap', () => {
    const element = render({ ...CASE, rehearsal_scores: { claridad: 50, autonomia: 58 } });
    expect(element.textContent).toContain('calibrationFlow.review.rehearsalHint');
    expect(element.textContent).toContain('calibrationFlow.review.bigGap');
    expect(element.querySelectorAll('.doubtful-row')).toHaveLength(1);
    expect(element.querySelector('.card.doubtful')).not.toBeNull();
  });

  it('says the rule the arbiter cited inside a sentence, never loose', () => {
    const element = render({
      ...CASE,
      rehearsal_team: {
        has_differences: true,
        dimensions: [
          {
            key: 'claridad',
            outcome: 'ARBITER_RESOLVED',
            primary: 60,
            secondary: 75,
            chosen: 'SECONDARY',
            rule: 'R3',
            final: 75,
          },
        ],
      },
    } as unknown as ReviewCase);
    expect(element.textContent).toContain('calibrationFlow.team.byRule');
    expect(element.textContent).not.toMatch(/·\s*R3/);
  });

  it('flags an unstable case', () => {
    const element = render({ ...CASE, unstable: true });
    expect(element.textContent).toContain('calibrationFlow.review.unstable');
    expect(element.querySelector('.card.doubtful')).not.toBeNull();
  });
});
