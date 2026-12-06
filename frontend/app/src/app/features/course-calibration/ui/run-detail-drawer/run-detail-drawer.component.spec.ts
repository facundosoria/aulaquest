import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericButton, GenericDataList, GenericDrawer } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ScoreEditRow } from '../../data-access/score-edits';
import { RunAttempt, RunDetail, RunDetailDrawerComponent } from './run-detail-drawer.component';

const attempt = (id: string, overrides: Partial<RunAttempt> = {}): RunAttempt => ({
  id,
  status: 'notPassed',
  difference: 7.4,
  maxError: 15,
  byCriterion: [],
  rows: [],
  ...overrides,
});

const detail = (overrides: Partial<RunDetail> = {}): RunDetail => ({
  id: 'r1',
  status: 'notPassed',
  rubric: 'Entrega TP1 · v2',
  date: '31/10 12:00',
  difference: 7.4,
  progress: 100,
  caseCount: 3,
  criteria: ['Claridad', 'Corrección'],
  runs: [attempt('r1')],
  ...overrides,
});

describe('RunDetailDrawerComponent', () => {
  let fixture: ComponentFixture<RunDetailDrawerComponent>;
  const text = (): string => document.body.textContent ?? '';
  const buttons = (): GenericButton[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .map(item => item.componentInstance as GenericButton);
  const label = (button: GenericButton): string =>
    (
      fixture.debugElement
        .queryAll(By.directive(GenericButton))
        .find(item => item.componentInstance === button)?.nativeElement as HTMLElement
    ).textContent?.trim() ?? '';

  const show = (value: RunDetail, inputs: Record<string, unknown> = {}): void => {
    fixture.componentRef.setInput('detail', value);
    for (const [key, input] of Object.entries(inputs)) fixture.componentRef.setInput(key, input);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [RunDetailDrawerComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
    fixture = TestBed.createComponent(RunDetailDrawerComponent);
    fixture.componentRef.setInput('open', true);
    show(detail());
  });

  it('opens on the right with the rubric and the state in plain words', () => {
    const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
      .componentInstance as GenericDrawer;
    expect(drawer.side()).toBe('right');
    expect(drawer.title()).toBe('Entrega TP1 · v2');
    expect(text()).toContain('No aprobó');
    expect(text()).toContain('más de 5 puntos en promedio');
  });

  it('lists the facts, with the two limits and the criteria by name', () => {
    const facts = fixture.debugElement.query(By.directive(GenericDataList))
      .componentInstance as GenericDataList;
    expect(facts.items().map(item => [item.label, item.value])).toEqual([
      ['Diferencia con tus notas', '7,4 puntos'],
      ['Máximo para aprobar', '5 puntos'],
      ['Error individual máximo permitido', '10 puntos'],
      ['Casos de prueba', 3],
      ['Criterios', 'Claridad, Corrección'],
    ]);
  });

  it('uses the singular only for exactly one point', () => {
    show(detail({ difference: 1 }));
    expect(text()).toContain('1 punto');
    expect(text()).not.toContain('1 puntos');
    show(detail({ difference: 1.5 }));
    expect(text()).toContain('1,5 puntos');
  });

  it('shows every run supplied with its own difference', () => {
    show(
      detail({
        runs: [
          attempt('a', { status: 'passed', difference: 2 }),
          attempt('b', { status: 'running', difference: null }),
          attempt('c', { difference: 7.4 }),
        ],
      }),
    );
    expect(text()).toContain('Las 3 corridas');
    expect(text()).toContain('Corrida 1 de 3');
    expect(text()).toContain('Corrida 2 de 3');
    expect(text()).toContain('Corrida 3 de 3');
    expect(text()).toContain('2 puntos');
    expect(text()).toContain('Diferencia promedio de las corridas');
  });

  it('names a single run as such', () => {
    expect(text()).toContain('La corrida');
    expect(text()).toContain('Corrida única');
  });

  it('says the case by case numbers are missing and asks again on retry', () => {
    const retry = vi.fn();
    fixture.componentInstance.retryMetrics.subscribe(retry);
    expect(text()).not.toContain('No pudimos cargar las notas caso por caso');
    show(detail(), { metricsError: true });
    expect(text()).toContain('No pudimos cargar las notas caso por caso de esta calibración.');
    const button = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(item => (item.nativeElement as HTMLElement).textContent?.trim() === 'Reintentar');
    (button!.nativeElement as HTMLElement).querySelector('button')!.click();
    expect(retry).toHaveBeenCalledTimes(1);
  });

  it('never reads a server failure as the rubric failing, and offers to launch it again', () => {
    const relaunch = vi.fn();
    fixture.componentInstance.relaunch.subscribe(relaunch);
    show(detail({ status: 'serverFailed', difference: null }), { canRelaunch: true });
    expect(text()).toContain('No fue por tu rúbrica');
    expect(text()).toContain('Sin resultado');
    const again = buttons().find(button => label(button) === 'Volver a lanzar');
    expect(again).toBeDefined();
    (
      fixture.debugElement
        .queryAll(By.directive(GenericButton))
        .find(item => item.componentInstance === again)!.nativeElement as HTMLElement
    )
      .querySelector('button')!
      .click();
    expect(relaunch).toHaveBeenCalledTimes(1);
  });

  describe('modifying the scores', () => {
    const rows: ScoreEditRow[] = [
      {
        key: 'c1|claridad',
        caseId: 'c1',
        caseLabel: 'Caso 1',
        dimension: 'claridad',
        criterion: 'Claridad',
        evaluator: 62,
        original: 80,
      },
      {
        key: 'c1|autonomia',
        caseId: 'c1',
        caseLabel: 'Caso 1',
        dimension: 'autonomia',
        criterion: 'Autonomía',
        evaluator: 71,
        original: 70,
      },
    ];
    const editable = { canEditScores: true, editRows: rows };

    const clickText = (text: string): void => {
      const button = [...document.body.querySelectorAll<HTMLButtonElement>('button')].find(
        item => item.textContent?.trim() === text,
      );
      expect(button, text).toBeDefined();
      button!.click();
      fixture.detectChanges();
    };
    const hasButton = (text: string): boolean =>
      [...document.body.querySelectorAll<HTMLButtonElement>('button')].some(
        item => item.textContent?.trim() === text,
      );
    const buttonNamed = (text: string): HTMLButtonElement | undefined =>
      [...document.body.querySelectorAll<HTMLButtonElement>('button')].find(
        item => item.textContent?.trim() === text,
      );
    const scoreInputs = (): HTMLInputElement[] => [
      ...document.body.querySelectorAll<HTMLInputElement>('app-score-editor input'),
    ];
    const typeScore = (index: number, value: string): void => {
      const input = scoreInputs()[index];
      input.value = value;
      input.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    };

    it('does not offer "Cambiar esta rúbrica" nor "Ajustar puntajes y recalibrar" any more', () => {
      show(detail(), editable);
      expect(hasButton('Cambiar esta rúbrica')).toBe(false);
      expect(hasButton('Ajustar puntajes y recalibrar')).toBe(false);
    });

    it('offers "Modificar puntaje" on a run that ended, and opens the editor above the runs', () => {
      show(detail(), editable);
      expect(buttonNamed('Modificar puntaje')?.disabled).toBe(false);
      expect(document.body.querySelector('app-score-editor')).toBeNull();
      clickText('Modificar puntaje');
      expect(document.body.querySelector('app-score-editor')).not.toBeNull();
      // The detail stays, and the button is off while the editor is open.
      expect(text()).toContain('Corrida única');
      expect(buttonNamed('Modificar puntaje')?.disabled).toBe(true);
    });

    it('offers it on a passed run too: the platform activates a passed run by itself', () => {
      show(detail({ status: 'passed' }), { ...editable });
      expect(hasButton('Modificar puntaje')).toBe(true);
      // No manual "Activar en el curso": a passed run that is approved is activated by the server.
      expect(hasButton('Activar en el curso')).toBe(false);
    });

    it('does not offer it on a run that is going or failed, nor without permission', () => {
      show(detail({ status: 'running', runs: [] }), editable);
      expect(hasButton('Modificar puntaje')).toBe(false);
      show(detail({ status: 'serverFailed' }), editable);
      expect(hasButton('Modificar puntaje')).toBe(false);
      show(detail(), { canEditScores: false, editRows: rows });
      expect(hasButton('Modificar puntaje')).toBe(false);
    });

    it('keeps it off, with the reason under the footer, when the scores cannot be read', () => {
      show(detail(), {
        canEditScores: true,
        editRows: [],
        editNote: 'El servidor no los entrega.',
      });
      expect(buttonNamed('Modificar puntaje')?.disabled).toBe(true);
      expect(text()).toContain('El servidor no los entrega.');
      show(detail(), { ...editable, editNote: '', metricsError: true });
      expect(buttonNamed('Modificar puntaje')?.disabled).toBe(true);
    });

    it('turns into "Lanzar calibración" and "Revisar cambios" once changes are accepted', () => {
      show(detail(), editable);
      clickText('Modificar puntaje');
      typeScore(0, '62');
      clickText('Aceptar');

      expect(document.body.querySelector('app-score-editor')).toBeNull();
      expect(fixture.componentInstance.accepted()).toEqual({
        'c1|claridad': 62,
        'c1|autonomia': 70,
      });
      expect(text()).toContain('1 puntaje cambiado');
      expect(hasButton('Revisar cambios')).toBe(true);
      expect(hasButton('Lanzar calibración')).toBe(true);
      expect(hasButton('Modificar puntaje')).toBe(false);
    });

    it('reopens on the accepted scores with "Revisar cambios"', () => {
      show(detail(), { ...editable, accepted: { 'c1|claridad': 62, 'c1|autonomia': 70 } });
      clickText('Revisar cambios');
      expect(scoreInputs().map(input => input.value)).toEqual(['62', '70']);
    });

    it('goes back to "Modificar puntaje" when the accepted scores are all the originals', () => {
      show(detail(), { ...editable, accepted: { 'c1|claridad': 62, 'c1|autonomia': 70 } });
      clickText('Revisar cambios');
      typeScore(0, '80');
      clickText('Aceptar');
      expect(hasButton('Lanzar calibración')).toBe(false);
      expect(hasButton('Modificar puntaje')).toBe(true);
    });

    it('launches the accepted changes as corrections with an automatic reason', () => {
      const launched = vi.fn();
      fixture.componentInstance.launchEdits.subscribe(launched);
      show(detail(), { ...editable, accepted: { 'c1|claridad': 62, 'c1|autonomia': 70 } });
      clickText('Lanzar calibración');
      expect(launched).toHaveBeenCalledWith([
        {
          case_id: 'c1',
          dimension: 'claridad',
          from: 80,
          to: 62,
          reason: 'Ajustado tras la calibración del 31/10 12:00: de 80 a 62',
        },
      ]);
    });

    it('shows "Lanzando…" with everything off, and no second launch', () => {
      const launched = vi.fn();
      fixture.componentInstance.launchEdits.subscribe(launched);
      show(detail(), {
        ...editable,
        launchingEdits: true,
        accepted: { 'c1|claridad': 62, 'c1|autonomia': 70 },
      });
      expect(buttonNamed('Lanzando…')?.disabled).toBe(true);
      expect(buttonNamed('Cerrar')?.disabled).toBe(true);
      expect(document.body.querySelector('generic-spinner')).toBeNull();
      buttonNamed('Lanzando…')!.click();
      expect(launched).not.toHaveBeenCalled();
    });

    it('keeps the launch disabled while the scores are launched', () => {
      show(detail({ status: 'passed' }), {
        ...editable,
        accepted: { 'c1|claridad': 62, 'c1|autonomia': 70 },
      });
      expect(buttonNamed('Lanzar calibración')?.disabled).toBe(false);
      show(detail({ status: 'passed' }), {
        ...editable,
        launchingEdits: true,
        accepted: { 'c1|claridad': 62, 'c1|autonomia': 70 },
      });
      expect(buttonNamed('Lanzando…')?.disabled).toBe(true);
    });

    it('asks before the drawer is closed with a different draft, and closes on "Descartar"', () => {
      show(detail(), editable);
      clickText('Modificar puntaje');
      typeScore(0, '62');
      clickText('Cerrar');
      expect(fixture.componentInstance.open()).toBe(true);
      expect(document.body.textContent).toContain('¿Descartar los cambios?');
      clickText('Descartar');
      expect(fixture.componentInstance.open()).toBe(false);
      expect(document.body.querySelector('app-score-editor')).toBeNull();
    });

    it('stays open on "Seguir editando"', () => {
      show(detail(), editable);
      clickText('Modificar puntaje');
      typeScore(0, '62');
      clickText('Cerrar');
      clickText('Seguir editando');
      expect(fixture.componentInstance.open()).toBe(true);
      expect(scoreInputs()[0].value).toBe('62');
    });

    it('closes right away when the editor holds no different draft', () => {
      show(detail(), editable);
      clickText('Modificar puntaje');
      clickText('Cerrar');
      expect(fixture.componentInstance.open()).toBe(false);
    });

    it('tells the page about a draft, and that it is gone with the editor', () => {
      const states: boolean[] = [];
      fixture.componentInstance.dirtyChange.subscribe(value => states.push(value));
      show(detail(), editable);
      clickText('Modificar puntaje');
      typeScore(0, '62');
      expect(states).toContain(true);
      clickText('Cancelar');
      clickText('Descartar');
      expect(states[states.length - 1]).toBe(false);
    });

    it('says nothing was saved when publishing failed', () => {
      show(detail(), { ...editable, editsError: { kind: 'publish', detail: 'Probá de nuevo.' } });
      expect(text()).toContain('No se pudieron guardar los puntajes');
      expect(text()).toContain('Probá de nuevo.');
      expect(hasButton('Reintentar lanzamiento')).toBe(false);
    });

    it('says the cases were saved when only the launch failed, and retries just the launch', () => {
      const retry = vi.fn();
      fixture.componentInstance.retryLaunch.subscribe(retry);
      show(detail(), {
        ...editable,
        editsError: { kind: 'launch', detail: 'Falló el servidor.', version: 4 },
      });
      expect(text()).toContain('Se guardaron los puntajes (casos v4) pero no se pudo lanzar');
      clickText('Reintentar lanzamiento');
      expect(retry).toHaveBeenCalledTimes(1);
    });

    it('drops the editor when another run is opened', () => {
      show(detail(), editable);
      clickText('Modificar puntaje');
      expect(document.body.querySelector('app-score-editor')).not.toBeNull();
      show(detail({ id: 'r2' }), editable);
      expect(document.body.querySelector('app-score-editor')).toBeNull();
    });
  });

  it('shows the progress while it runs and the way to the run page only where there is one', () => {
    show(detail({ status: 'running', difference: null, progress: 40, runs: [] }));
    expect(text()).toContain('Corriendo… 40 % hecho.');
    expect(text()).toContain('Todavía no hay resultado');
    show(detail({ status: 'passed' }));
    // Activation lives in this drawer: there is no link to another run page.
    expect(document.body.querySelector('a[genericButton]')).toBeNull();
  });
  it('shows what the package does to the evaluator only when the run measured it', () => {
    show(detail());
    expect(text()).not.toContain('Qué cambia tu paquete');

    show(
      detail({
        runs: [
          attempt('r1', {
            effect: {
              verdict: 'SIN_EFECTO',
              warns: true,
              withPackage: { distance: 6, agreementPercent: 50 },
              withoutPackage: { distance: 6, agreementPercent: 50 },
              gain: 0,
            },
          }),
        ],
      }),
    );
    expect(text()).toContain('Qué cambia tu paquete');
    expect(text()).toContain('Tu paquete no está cambiando al evaluador');
  });
});
