import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { SuggestionView } from '../../data-access/correction-suggestion.rules';
import { CorrectionSuggestionComponent } from './correction-suggestion.component';

describe('CorrectionSuggestionComponent (HU123)', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  const render = (
    view: SuggestionView,
    suspect = false,
    max = '10,00',
  ): ComponentFixture<CorrectionSuggestionComponent> => {
    const fixture = TestBed.createComponent(CorrectionSuggestionComponent);
    fixture.componentRef.setInput('view', view);
    fixture.componentRef.setInput('max', max);
    fixture.componentRef.setInput('suspect', suspect);
    fixture.detectChanges();
    return fixture;
  };

  const text = (fixture: ComponentFixture<CorrectionSuggestionComponent>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';

  it('shows the rubric verdict as text, the points on the scale and the whole justification, in sight', () => {
    const fixture = render({
      kind: 'rubric',
      met: false,
      points: '1,00',
      percent: 10,
      justification: 'Menciona el orden pero no la búsqueda.',
      criteria: [],
      penalties: null,
    });

    expect(text(fixture)).toContain('La IA, con tu rúbrica:');
    expect(text(fixture)).toContain('No cumple la rúbrica');
    expect(text(fixture)).toContain('sugiere 1,00 / 10,00');
    expect(text(fixture)).toContain('Menciona el orden pero no la búsqueda.');
    expect(text(fixture)).toContain('Solo la ves vos');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-disclosure')).toBeNull();
  });

  describe('breakdown by criterion (D24 T-R3)', () => {
    const withCriteria = (): Extract<SuggestionView, { kind: 'rubric' }> => ({
      kind: 'rubric',
      met: true,
      points: '6,00',
      percent: 60,
      justification: 'Define bien, sin ejemplo.',
      criteria: [
        {
          key: 'concepto',
          name: 'Concepto',
          weight: '60',
          score: '100',
          percent: 100,
          points: null,
          max: null,
          justification: 'Lo define.',
        },
        {
          key: 'ejemplo',
          name: 'Ejemplo',
          weight: '40',
          score: '0',
          percent: 0,
          points: null,
          max: null,
          justification: 'No da uno.',
        },
      ],
      penalties: null,
    });

    const rowsOf = (host: HTMLElement): string[] =>
      Array.from(host.querySelectorAll('.criterion')).map(
        row => row.textContent?.replace(/\s+/g, ' ').trim() ?? '',
      );

    it('keeps the breakdown closed under "Ver desglose de evaluación", with its rows in the page', () => {
      const host = render(withCriteria()).nativeElement as HTMLElement;
      const toggle = host.querySelector('.breakdown button');

      expect(toggle?.textContent).toContain('Ver desglose de evaluación');
      expect(toggle?.getAttribute('aria-expanded')).toBe('false');
      expect(rowsOf(host)).toHaveLength(2);
    });

    it('shows what each criterion gave of the most it gives, with a bar of its share', () => {
      const view = withCriteria();
      const host = render({
        ...view,
        criteria: [
          { ...view.criteria[0], points: '6,00', max: '6,00' },
          { ...view.criteria[1], points: '0,00', max: '4,00' },
        ],
      }).nativeElement as HTMLElement;
      const bars = Array.from(
        host.querySelectorAll('.criterion generic-progress [role="progressbar"]'),
      );

      expect(rowsOf(host)).toEqual([
        'Concepto 6,00 / 6,00 Logra el 100 % del criterio Lo define.',
        'Ejemplo 0,00 / 4,00 Logra el 0 % del criterio No da uno.',
      ]);
      expect(bars.map(bar => bar.getAttribute('aria-valuenow'))).toEqual(['100', '0']);
      expect(bars[0]?.getAttribute('aria-label')).toBe('Concepto');
    });

    it('writes the weight and the score when the points of the question are not known', () => {
      const host = render(withCriteria()).nativeElement as HTMLElement;

      expect(host.querySelector('.criteria-title')?.textContent).toContain('Desglose por criterio');
      expect(rowsOf(host)).toEqual([
        'Concepto peso 60 % · logra 100 % Lo define.',
        'Ejemplo peso 40 % · logra 0 % No da uno.',
      ]);
    });

    it('heads the criteria with the total the service suggested, without adding the rows again', () => {
      const host = render(withCriteria()).nativeElement as HTMLElement;

      expect(host.querySelector('.subtotal')?.textContent?.trim()).toBe('6,00 / 10,00');
      expect(text(render(withCriteria()))).toContain('sugiere 6,00 / 10,00');
      // Without penalties the subtotal already is the final points: no second total.
      expect(host.querySelector('.final')).toBeNull();
    });

    it('names the list by its title, for screen readers', () => {
      const host = render(withCriteria()).nativeElement as HTMLElement;
      const section = host.querySelector('section.criteria');
      const title = host.querySelector('.criteria-title');

      expect(section?.getAttribute('aria-labelledby')).toBe(title?.id);
      expect(title?.id).toBeTruthy();
    });

    it('shows no breakdown for a rubric of one text without penalties', () => {
      const host = render({ ...withCriteria(), criteria: [] }).nativeElement as HTMLElement;

      expect(host.querySelector('.criteria')).toBeNull();
      expect(host.querySelector('.breakdown')).toBeNull();
    });

    it('in the queue layout, shows the points on a bar, and why beside the score of each criterion folded', () => {
      const fixture = TestBed.createComponent(CorrectionSuggestionComponent);
      fixture.componentRef.setInput('view', withCriteria());
      fixture.componentRef.setInput('max', '10,00');
      fixture.componentRef.setInput('layout', 'panels');
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelector('.score-value')?.textContent).toContain('6,00');
      expect(
        host.querySelector('.score-strip [role="progressbar"]')?.getAttribute('aria-valuenow'),
      ).toBe('60');
      // Why and the score by criterion wait together, closed, behind one toggle.
      const breakdown = host.querySelector('generic-disclosure.breakdown')!;
      const toggle = breakdown.querySelector<HTMLButtonElement>('button.toggle')!;
      expect(host.querySelectorAll('generic-disclosure').length).toBe(1);
      expect(toggle.textContent).toContain('Ver desglose de evaluación');
      expect(toggle.getAttribute('aria-expanded')).toBe('false');
      expect(breakdown.querySelector('.panel.why')).not.toBeNull();
      expect(breakdown.querySelector('.panel.score')).not.toBeNull();
      expect(host.querySelector('.score-strip')?.closest('generic-disclosure')).toBeNull();
      toggle.click();
      fixture.detectChanges();
      expect(toggle.getAttribute('aria-expanded')).toBe('true');
      const why = host.querySelector('.panel.why')!;
      expect(why.textContent).toContain('Por qué');
      expect(why.textContent).toContain('Define bien, sin ejemplo.');
      expect(why.querySelector('.why-label.good')?.textContent).toContain('Bien');
      expect(why.textContent).toContain('Concepto: Lo define.');
      expect(why.querySelector('.why-label.missing')?.textContent).toContain('Falta');
      expect(why.textContent).toContain('Ejemplo: No da uno.');
      const score = host.querySelector('.panel.score')!;
      expect(score.textContent).toContain('Puntaje por criterio');
      expect(score.querySelectorAll('.criterion').length).toBe(2);
      expect(score.querySelector('.total-row')?.textContent).toContain('Total');
      expect(score.querySelector('.total-row')?.textContent).toContain('6,00 / 10,00');
      // The queue says it once, in the header of its card.
      expect(host.textContent).not.toContain('el alumno no ve esta sugerencia');
    });
  });

  describe('penalties', () => {
    const withPenalties = (floored = false): Extract<SuggestionView, { kind: 'rubric' }> => ({
      kind: 'rubric',
      met: false,
      points: floored ? '0,00' : '4,00',
      percent: floored ? 0 : 40,
      justification: 'Explica bien, pero pega código.',
      criteria: [],
      penalties: {
        rubricPoints: floored ? '2,00' : '7,00',
        taken: '3,00',
        closes: !floored,
        floored,
        rows: [
          {
            key: 'sin_codigo',
            name: 'Sin código',
            weight: '30',
            breach: '100',
            points: '3,00',
            max: '3,00',
            applied: true,
            justification: 'Pega un bloque de código.',
          },
          {
            key: 'extension',
            name: 'Extensión',
            weight: '10',
            breach: '0',
            points: '0,00',
            max: '1,00',
            applied: false,
            justification: 'Es breve.',
          },
        ],
      },
    });

    const flat = (element: Element | null | undefined): string =>
      element?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

    it('shows how much each penalty takes off, their total and the final subtraction', () => {
      const host = render(withPenalties()).nativeElement as HTMLElement;
      const section = host.querySelector('section.penalties');
      const rows = Array.from(section?.querySelectorAll('.criterion') ?? []).map(flat);

      expect(rows).toEqual([
        'Sin código −3,00 Incumple el 100 % · descuenta hasta 3,00 Pega un bloque de código.',
        'Extensión No descuenta Cumple la regla · podía descontar hasta 1,00 Es breve.',
      ]);
      expect(flat(section?.querySelector('.taken'))).toBe('Total descontado −3,00');
      expect(flat(host.querySelector('.final .block-head'))).toBe(
        'Puntaje final sugerido 4,00 / 10,00',
      );
      expect(flat(host.querySelector('.final-sum'))).toBe('7,00 − 3,00 = 4,00');
      expect(text(render(withPenalties()))).not.toContain('no baja de 0');
    });

    it('heads the breakdown with the rubric subtotal, before the penalties', () => {
      const host = render(withPenalties()).nativeElement as HTMLElement;
      const subtotal = host.querySelector('section.criteria .block-head');
      const section = host.querySelector('section.penalties');

      // A rubric of one text has no rows by criterion: the head names it as the subtotal.
      expect(flat(subtotal)).toBe('Subtotal de la rúbrica 7,00 / 10,00');
      expect(
        subtotal &&
          section &&
          subtotal.compareDocumentPosition(section) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });

    it('marks the final points as met only when the rubric is met', () => {
      const host = render(withPenalties()).nativeElement as HTMLElement;
      const met = render({ ...withPenalties(), met: true }).nativeElement as HTMLElement;

      expect(host.querySelector('.final-points')?.classList).not.toContain('met');
      expect(met.querySelector('.final-points')?.classList).toContain('met');
    });

    it('shows only the final points when the rounded numbers do not add up', () => {
      const view = withPenalties();
      const host = render({
        ...view,
        penalties: view.penalties && { ...view.penalties, closes: false },
      }).nativeElement as HTMLElement;

      expect(flat(host.querySelector('.final .block-head'))).toBe(
        'Puntaje final sugerido 4,00 / 10,00',
      );
      expect(host.querySelector('.final-sum')).toBeNull();
    });

    it('writes the most a penalty takes off on 100 when the question points are not known', () => {
      const view = withPenalties();
      const penalties = view.penalties;
      const host = render({
        ...view,
        penalties: penalties && {
          ...penalties,
          rows: penalties.rows.map(row => ({ ...row, max: null })),
        },
      }).nativeElement as HTMLElement;

      expect(flat(host.querySelector('section.penalties .criterion'))).toContain(
        'descuenta hasta el 30 % de la pregunta',
      );
    });

    it('says the score does not go below 0 when the penalties take off more than the rubric gave', () => {
      const host = render(withPenalties(true)).nativeElement as HTMLElement;

      expect(flat(host.querySelector('.final .block-head'))).toBe(
        'Puntaje final sugerido 0,00 / 10,00',
      );
      expect(host.querySelector('.final-sum')).toBeNull();
      expect(text(render(withPenalties(true)))).toContain('el puntaje no baja de 0');
    });

    it('names the penalties by their title, for screen readers', () => {
      const host = render(withPenalties()).nativeElement as HTMLElement;
      const section = host.querySelector('section.penalties');
      const title = section?.querySelector('.criteria-title');

      expect(title?.textContent).toContain('Penalizaciones');
      expect(section?.getAttribute('aria-labelledby')).toBe(title?.id);
    });

    it('shows no penalties when the question has none', () => {
      const host = render({ ...withPenalties(), penalties: null }).nativeElement as HTMLElement;

      expect(host.querySelector('.penalties')).toBeNull();
    });
  });

  it('shows the found and the missing terms of a suggestion by key terms', () => {
    const fixture = render({
      kind: 'terms',
      correct: true,
      points: '2,50',
      matchedTerms: ['pila'],
      missingTerms: ['cola'],
      aiFailed: false,
      aiFailedReason: null,
    });

    expect(text(fixture)).toContain('Por términos clave:');
    expect(text(fixture)).toContain('Correcta');
    expect(text(fixture)).toContain('Encontrados:');
    expect(text(fixture)).toContain('pila');
    expect(text(fixture)).toContain('Faltan:');
    expect(text(fixture)).toContain('cola');
    expect(text(fixture)).not.toContain('La IA no pudo corregir');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout')).toBeNull();
  });

  it('warns that the AI failed above a suggestion by key terms that is a fallback', () => {
    const fixture = render({
      kind: 'terms',
      correct: false,
      points: '1,00',
      matchedTerms: [],
      missingTerms: ['cola'],
      aiFailed: true,
      aiFailedReason: null,
    });
    const callout = (fixture.nativeElement as HTMLElement).querySelector('generic-callout');

    expect(callout?.textContent).toContain(
      'La IA no pudo corregir esta respuesta. Esta sugerencia es por términos clave: revisala antes de poner la nota.',
    );
    expect(callout?.getAttribute('tone')).toBe('warning');
    expect(text(fixture)).toContain('Por términos clave:');
    expect(text(fixture)).toContain('Incorrecta');
  });

  it('says in one line why there is no usable suggestion', () => {
    expect(text(render({ kind: 'unavailable', reason: null }))).toContain(
      'La IA no pudo corregir esta respuesta. Corregila a mano.',
    );
    expect(text(render({ kind: 'requested' }))).toContain('todavía se está preparando');
    expect(text(render({ kind: 'noMaterial' }))).toContain('Sin material para sugerir');
    expect(text(render({ kind: 'review' }))).toContain('La IA no pudo decidir: revisala vos.');
  });

  it('says why the AI could not grade it, then to grade it by hand', () => {
    const fixture = render({ kind: 'unavailable', reason: 'TEACHER_KEY_NO_BALANCE' });
    const callout = (fixture.nativeElement as HTMLElement).querySelector('generic-callout');

    expect(callout?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'Tu clave de IA no tiene crédito. Corregila a mano.',
    );
  });

  it('says only that the student did not answer for a blank answer', () => {
    const shown = text(render({ kind: 'unavailable', reason: 'BLANK_ANSWER' }));

    expect(shown).toContain('El alumno no respondió.');
    expect(shown).not.toContain('Corregila a mano');
  });

  it('says why the AI failed above a fallback by key terms', () => {
    const fixture = render({
      kind: 'terms',
      correct: true,
      points: '1,00',
      matchedTerms: ['pila'],
      missingTerms: [],
      aiFailed: true,
      aiFailedReason: 'USAGE_CAP',
    });
    const notice = (fixture.nativeElement as HTMLElement).querySelector('[data-ai-unavailable]');

    expect(notice?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'Se alcanzó el límite de uso de IA. Revisá la sugerencia por términos clave.',
    );
  });

  describe('denominator is the maximum of the question (not the scale)', () => {
    // The back sends the suggested points already in the question's points: 33,34 of 50.
    const rubric = (points: string): SuggestionView => ({
      kind: 'rubric',
      met: true,
      points,
      percent: 67,
      justification: null,
      criteria: [],
      penalties: null,
    });

    it('divides a 50-point question by 50,00, not by the scale', () => {
      const text50 = text(render(rubric('33,34'), false, '50,00'));

      expect(text50).toContain('sugiere 33,34 / 50,00');
      expect(text50).not.toContain('/ 100');
    });

    it('keeps the maximum of a 100-point question', () => {
      expect(text(render(rubric('33,34'), false, '100,00'))).toContain('sugiere 33,34 / 100,00');
    });

    it('divides the penalties and the final points by the same maximum', () => {
      const fixture = render(
        {
          kind: 'rubric',
          met: false,
          points: '20,00',
          percent: 40,
          justification: null,
          criteria: [],
          penalties: {
            rubricPoints: '30,00',
            taken: '10,00',
            closes: true,
            floored: false,
            rows: [],
          },
        },
        false,
        '50,00',
      );
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelector('.subtotal')?.textContent).toContain('30,00 / 50,00');
      expect(host.querySelector('.final-points')?.textContent).toContain('20,00 / 50,00');
    });
  });

  it('shows nothing for an answer without a suggestion', () => {
    expect(text(render({ kind: 'none' })).trim()).toBe('');
  });

  it('warns about a suspicious answer on top of the suggestion', () => {
    const fixture = render({ kind: 'review' }, true);

    expect(text(fixture)).toContain('Respuesta sospechosa');
    expect(text(fixture)).toContain('La IA no pudo decidir');
  });
});
