import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { EditImpactPreview, ImpactSummary } from '../../data-access/theory-bank.models';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { RecalculationConfirmComponent } from './recalculation-confirm.component';

describe('RecalculationConfirmComponent (HU51)', () => {
  let fixture: ComponentFixture<RecalculationConfirmComponent>;
  let events: string[];

  const IMPACT: ImpactSummary = {
    submissions: 20,
    requeuedAnswers: 0,
    contents: [{ contentId: 'c-1', courseCohortId: null, submissions: 20 }],
    questions: [{ label: '', submissions: 20 }],
  };

  const render = (impact: ImpactSummary): HTMLElement => {
    fixture = TestBed.createComponent(RecalculationConfirmComponent);
    fixture.componentRef.setInput('impact', impact);
    fixture.componentInstance.open.set(true);
    events = [];
    fixture.componentInstance.confirmed.subscribe(() => events.push('confirmed'));
    fixture.componentInstance.cancelled.subscribe(() => events.push('cancelled'));
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const button = (host: HTMLElement, text: string): HTMLButtonElement =>
    Array.from(host.querySelectorAll('button')).find(candidate =>
      candidate.textContent?.includes(text),
    )!;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('is a side panel named by its title that reads the warning with the count (CI-66)', () => {
    const host = render(IMPACT);

    const dialog = host.querySelector('[role="dialog"]')!;
    expect(dialog.textContent).toContain('Confirmar el recálculo');
    expect(dialog.textContent).toContain(
      'Esto recalcula 20 entregas; algunas notas pueden cambiar.',
    );
  });

  it('says how many answers go back to the queue only when there are some', () => {
    expect(render(IMPACT).querySelector('.impact-queue')).toBeNull();

    const host = render({ ...IMPACT, requeuedAnswers: 3 });
    expect(host.querySelector('.impact-queue')?.textContent).toContain(
      '3 respuestas vuelven a tu cola de corrección.',
    );
  });

  it('reads one submission, one answer and one recalculation in singular', () => {
    const one: ImpactSummary = {
      submissions: 1,
      requeuedAnswers: 1,
      contents: [{ contentId: 'c-1', courseCohortId: null, submissions: 1 }],
      questions: [{ label: '', submissions: 1 }],
    };
    const host = render(one);
    expect(host.textContent).toContain('Esto recalcula 1 entrega; algunas notas pueden cambiar.');
    expect(host.querySelector('.impact-queue')?.textContent).toContain(
      '1 respuesta vuelve a tu cola de corrección.',
    );
    expect(host.querySelector('.impact-content-count')?.textContent?.trim()).toBe('1 entrega');

    const composition = render({
      ...one,
      questions: [
        { label: 'Pregunta 1: A', submissions: 1 },
        { label: 'Pregunta 2: B', submissions: 0 },
      ],
    });
    const counts = Array.from(composition.querySelectorAll('.impact-content-count')).map(count =>
      count.textContent?.trim(),
    );
    expect(counts).toEqual(['1 entrega', '0 entregas', '1 recálculo']);
  });

  it('hides the list of contents when no content has submissions', () => {
    expect(
      render({ submissions: 0, requeuedAnswers: 0, contents: [], questions: [] }).querySelector(
        'ul',
      ),
    ).toBeNull();
  });

  it('confirms with its button and cancels with the other one', () => {
    let host = render(IMPACT);
    button(host, 'Recalcular y guardar').click();
    expect(events).toEqual(['confirmed']);

    host = render(IMPACT);
    button(host, 'Cancelar').click();
    expect(events).toEqual(['cancelled']);
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('keeps the reason the professor types', () => {
    const host = render(IMPACT);
    const textarea = host.querySelector('textarea')!;
    textarea.value = 'la correcta era la B';
    textarea.dispatchEvent(new Event('input'));

    expect(fixture.componentInstance.reason()).toBe('la correcta era la B');
    expect(textarea.maxLength).toBe(500);
  });

  describe('course of each affected content (UUID-008)', () => {
    const COHORT = '1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d';
    const withContents = (contents: ImpactSummary['contents']): ImpactSummary => ({
      ...IMPACT,
      contents,
    });
    const labels = (host: HTMLElement): string[] =>
      Array.from(host.querySelectorAll('.impact-content-name')).map(
        node => node.textContent?.trim() ?? '',
      );

    it('never shows the cohort id, not even shortened', () => {
      const host = render(
        withContents([{ contentId: 'c-1', courseCohortId: COHORT, submissions: 5 }]),
      );
      expect(host.textContent).not.toContain(COHORT.slice(0, 8));
      expect(host.textContent).not.toContain(COHORT);
    });

    it('says the course is not identified when its name is not known', () => {
      const host = render(
        withContents([{ contentId: 'c-1', courseCohortId: COHORT, submissions: 5 }]),
      );
      expect(labels(host)).toEqual(['Contenido 1 · curso sin identificar']);
    });

    it('names the course when the page knows it', () => {
      fixture = TestBed.createComponent(RecalculationConfirmComponent);
      fixture.componentRef.setInput(
        'impact',
        withContents([{ contentId: 'c-1', courseCohortId: COHORT, submissions: 5 }]),
      );
      fixture.componentRef.setInput('courseNames', new Map([[COHORT, 'Programación IV']]));
      fixture.componentInstance.open.set(true);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      expect(labels(host)).toEqual(['Contenido 1 · curso Programación IV']);
      expect(host.textContent).not.toContain(COHORT.slice(0, 8));
    });

    it('keeps the label of a content without a course', () => {
      const host = render(
        withContents([{ contentId: 'c-1', courseCohortId: null, submissions: 5 }]),
      );
      expect(labels(host)).toEqual(['Contenido 1 · curso sin identificar']);
    });

    it('treats a blank course name as not identified', () => {
      fixture = TestBed.createComponent(RecalculationConfirmComponent);
      fixture.componentRef.setInput(
        'impact',
        withContents([{ contentId: 'c-1', courseCohortId: COHORT, submissions: 5 }]),
      );
      fixture.componentRef.setInput('courseNames', new Map([[COHORT, '  ']]));
      fixture.componentInstance.open.set(true);
      fixture.detectChanges();
      expect(labels(fixture.nativeElement as HTMLElement)).toEqual([
        'Contenido 1 · curso sin identificar',
      ]);
    });

    it('names each content by its own course and position', () => {
      const other = '9f8e7d6c-5b4a-4392-8170-6f5e4d3c2b1a';
      fixture = TestBed.createComponent(RecalculationConfirmComponent);
      fixture.componentRef.setInput(
        'impact',
        withContents([
          { contentId: 'c-1', courseCohortId: COHORT, submissions: 5 },
          { contentId: 'c-2', courseCohortId: other, submissions: 3 },
        ]),
      );
      fixture.componentRef.setInput('courseNames', new Map([[COHORT, 'Programación IV']]));
      fixture.componentInstance.open.set(true);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      expect(labels(host)).toEqual([
        'Contenido 1 · curso Programación IV',
        'Contenido 2 · curso sin identificar',
      ]);
      expect(host.textContent).not.toContain(other.slice(0, 8));
    });
  });

  describe('deliveries the quiz edit changes (fase 5.3.6)', () => {
    const preview = (overrides: Partial<EditImpactPreview> = {}): EditImpactPreview => ({
      increased: 2,
      decreased: 1,
      unchanged: 4,
      passedToFailed: null,
      failedToPassed: null,
      incompatibleCount: 0,
      manualTotalCount: 0,
      students: [],
      ...overrides,
    });

    const renderWith = (
      studentImpact: EditImpactPreview | null,
      confirmKey?: string,
    ): HTMLElement => {
      fixture = TestBed.createComponent(RecalculationConfirmComponent);
      fixture.componentRef.setInput('impact', IMPACT);
      fixture.componentRef.setInput('studentImpact', studentImpact);
      if (confirmKey) fixture.componentRef.setInput('confirmKey', confirmKey);
      fixture.componentInstance.open.set(true);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };

    it('says how many deliveries go up, down and stay the same', () => {
      const host = renderWith(preview());

      expect(host.querySelector('.impact-students-counts')?.textContent).toContain(
        'Suben 2 entregas.',
      );
      expect(host.querySelector('.impact-students-counts')?.textContent).toContain(
        'Baja 1 entrega.',
      );
      expect(host.querySelector('.impact-students-counts')?.textContent).toContain(
        'Quedan igual 4 entregas.',
      );
    });

    it('counts apart the deliveries with a total grade set by hand', () => {
      const host = renderWith(preview({ manualTotalCount: 1 }));

      expect(host.querySelector('.impact-students-counts')?.textContent).toContain(
        '1 entrega tiene la nota total fijada a mano',
      );
    });

    it('shows the pass changes only when the request sent a passing grade', () => {
      expect(renderWith(preview()).textContent).not.toContain('Pasan de');

      const host = renderWith(preview({ passedToFailed: 1, failedToPassed: 0 }));
      expect(host.querySelector('.impact-students-counts')?.textContent).toContain(
        'Pasa de aprobado a desaprobado: 1.',
      );
      expect(host.querySelector('.impact-students-counts')?.textContent).toContain(
        'Pasan de desaprobado a aprobado: 0.',
      );
    });

    it('never lists a delivery or a student, only the totals', () => {
      const host = renderWith(
        preview({
          students: [
            { deliveryId: 'delivery-7f3a9c10-aaaa', previousGrade: 60, newGrade: 70, status: 'X' },
          ],
        }),
      );

      expect(host.querySelector('table')).toBeNull();
      expect(host.textContent).not.toContain('delivery');
    });

    it('is absent when the page has no preview of the deliveries (question editor)', () => {
      const host = renderWith(null);

      expect(host.querySelector('.impact-students')).toBeNull();
    });

    it('names the confirm button by the key the page gives it', () => {
      const host = renderWith(null, 'theoryBankUi.impact.confirmQuiz');

      expect(button(host, 'Confirmar y recalcular')).toBeDefined();
    });
  });
});
