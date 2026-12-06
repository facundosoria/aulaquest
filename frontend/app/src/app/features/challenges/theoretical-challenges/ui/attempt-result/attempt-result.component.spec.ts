import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttemptResult, AttemptResultStatus } from '../../data-access/student-attempt.models';

import { AttemptResultComponent } from './attempt-result.component';

describe('AttemptResultComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  let fixture: ComponentFixture<AttemptResultComponent>;

  const result = (
    status: AttemptResultStatus,
    overrides: Partial<AttemptResult> = {},
  ): AttemptResult => ({
    attemptId: 'a-1',
    status,
    submitted: status !== 'OPEN' && status !== 'DEADLINE_PASSED',
    correction: 'IMMEDIATE',
    grade: null,
    submittedAt: null,
    items: [],
    manuallyAdjusted: false,
    ...overrides,
  });

  const render = (value: AttemptResult): HTMLElement => {
    fixture = TestBed.createComponent(AttemptResultComponent);
    fixture.componentRef.setInput('result', value);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const text = (host: HTMLElement): string => host.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  describe('states without a grade (CA3)', () => {
    it('shows nothing while the attempt is open', () => {
      expect(text(render(result('OPEN')))).toBe('');
    });

    it('shows "Pendiente de corrección" once the deadline passed, and that it can still be submitted', () => {
      const shown = text(render(result('DEADLINE_PASSED')));

      expect(shown).toContain('Pendiente de corrección');
      expect(shown).toContain('entregá ahora');
      expect(shown).not.toContain('Tu nota');
    });

    it('says the engine hands it in when the challenge submits at the time limit', () => {
      fixture = TestBed.createComponent(AttemptResultComponent);
      fixture.componentRef.setInput('result', result('DEADLINE_PASSED'));
      fixture.componentRef.setInput('onTimeLimit', 'SUBMIT');
      fixture.detectChanges();

      expect(text(fixture.nativeElement as HTMLElement)).toContain('Se está entregando');
    });

    it('shows only the notice while a professor grades it, with no per-question rows', () => {
      const host = render(
        result('UNDER_REVIEW', {
          correction: 'DEFERRED',
          items: [
            { itemVersionId: 10, pointsObtained: 25, pointsPossible: 25 },
            { itemVersionId: 20, pointsObtained: null, pointsPossible: 25 },
          ],
        }),
      );

      expect(text(host)).toContain('En corrección por el profesor');
      expect(text(host)).not.toContain('Tu nota');
      expect(host.querySelector('generic-card')).toBeNull();
      expect(host.querySelector('ol')).toBeNull();
    });

    it('counts the closed answers right and the open ones left, as the arcade sign does (H-27)', () => {
      const host = render(
        result('UNDER_REVIEW', {
          correction: 'DEFERRED',
          items: [
            { itemVersionId: 10, pointsObtained: 25, pointsPossible: 25 },
            { itemVersionId: 20, pointsObtained: 0, pointsPossible: 25 },
            { itemVersionId: 30, pointsObtained: null, pointsPossible: 25 },
          ],
        }),
      );

      expect(text(host)).toContain('1 de 2 correctas');
      expect(text(host)).toContain('Falta corregir 1 respuesta abierta');
    });

    it('drops the notice once the professor grades it (HU33): the summary takes over', () => {
      const host = render(result('UNDER_REVIEW', { correction: 'DEFERRED' }));

      fixture.componentRef.setInput('result', result('GRADED', { grade: 75 }));
      fixture.detectChanges();

      expect(text(host)).toBe('');
    });

    it('tells an attempt submitted without answers apart, without a grade', () => {
      const shown = text(render(result('NO_ANSWERS')));

      expect(shown).toContain('Entregado sin respuestas');
      expect(shown).not.toContain('Tu nota');
    });

    it('HU82 CA8: explains that the professor did not grade in time and the attempt closed without a grade', () => {
      const shown = text(render(result('CORRECTION_EXPIRED', { correction: 'DEFERRED' })));

      expect(shown).toContain('Venció el plazo de corrección');
      expect(shown).toContain('sin nota');
      expect(shown).not.toContain('Tu nota');
    });
  });
});
