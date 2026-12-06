import { ComponentFixture, TestBed } from '@angular/core/testing';
import { expect, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ScoreCorrection } from '../../data-access/calibration.models';
import { ScoreReviewModalComponent, ScoreReviewTarget } from './score-review-modal.component';

const TARGET: ScoreReviewTarget = {
  case_id: 'a1',
  case_number: 2,
  dimension: 'AUTONOMY',
  dimension_label: 'Autonomía',
  human_score: 80,
  model_score: 66,
};

describe('ScoreReviewModalComponent', () => {
  let fixture: ComponentFixture<ScoreReviewModalComponent>;
  let modal: ScoreReviewModalComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ScoreReviewModalComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(ScoreReviewModalComponent);
    modal = fixture.componentInstance;
    fixture.componentRef.setInput('target', TARGET);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  });

  it('starts from the current score and needs a different valid score and a reason', () => {
    expect(modal.score()).toBe('80');
    expect(modal.canConfirm()).toBe(false);

    modal.score.set('101');
    modal.reason.set('el alumno pidió la solución');
    expect(modal.scoreInvalid()).toBe(true);
    expect(modal.canConfirm()).toBe(false);

    modal.score.set('65');
    modal.reason.set('corto');
    expect(modal.canConfirm()).toBe(false);

    modal.reason.set('el alumno pidió la solución');
    expect(modal.canConfirm()).toBe(true);
  });

  it('refuses a score with leading zeros, a sign or decimals', () => {
    for (const value of ['007', '+65', '65.5', '-1', '']) {
      modal.score.set(value);
      expect(modal.scoreInvalid()).toBe(true);
    }
    modal.score.set('0');
    expect(modal.scoreInvalid()).toBe(false);
  });

  it('reopens a pending correction with its score and reason', () => {
    fixture.componentRef.setInput('target', {
      ...TARGET,
      pending: { to: 65, reason: 'el alumno pidió la solución' },
    });
    fixture.detectChanges();

    expect(modal.score()).toBe('65');
    expect(modal.reason()).toBe('el alumno pidió la solución');
    expect(modal.canConfirm()).toBe(true);
  });

  it('drops a pending correction when the original score is set back', () => {
    const emitted = vi.fn<(value: ScoreCorrection) => void>();
    modal.confirmed.subscribe(emitted);
    fixture.componentRef.setInput('target', {
      ...TARGET,
      pending: { to: 65, reason: 'el alumno pidió la solución' },
    });
    fixture.detectChanges();

    modal.score.set('80');
    expect(modal.dropsPending()).toBe(true);
    expect(modal.canConfirm()).toBe(true);
    modal.confirm();

    expect(emitted).toHaveBeenCalledWith(expect.objectContaining({ from: 80, to: 80 }));
  });

  it('emits the correction and closes', () => {
    const emitted = vi.fn<(value: ScoreCorrection) => void>();
    modal.confirmed.subscribe(emitted);
    modal.score.set('65');
    modal.reason.set('  el alumno pidió la solución  ');

    modal.confirm();

    expect(emitted).toHaveBeenCalledWith({
      case_id: 'a1',
      dimension: 'AUTONOMY',
      from: 80,
      to: 65,
      reason: 'el alumno pidió la solución',
    });
    expect(modal.open()).toBe(false);
  });

  it('does not emit an incomplete correction', () => {
    const emitted = vi.fn();
    modal.confirmed.subscribe(emitted);

    modal.confirm();

    expect(emitted).not.toHaveBeenCalled();
  });

  it('shows the anchors that have a behavior and the conversation', () => {
    fixture.componentRef.setInput('anchors', {
      low: { behavior: 'Pide la solución', reference_score: 20, example: null },
      medium: null,
      high: { behavior: 'Resuelve solo', reference_score: 90, example: null },
    });
    fixture.componentRef.setInput('transcript', [
      { role: 'STUDENT', content: 'No sé', position: 0 },
      { role: 'TUTOR', content: '¿Qué probaste?', position: 1 },
    ]);
    fixture.detectChanges();

    expect(modal.levels().map(item => item.level)).toEqual(['low', 'high']);
  });

  it('resets the reason when another result is reviewed', () => {
    modal.reason.set('algo escrito antes');
    fixture.componentRef.setInput('target', { ...TARGET, case_id: 'a2', human_score: 50 });

    expect(modal.reason()).toBe('');
    expect(modal.score()).toBe('50');
  });
});
