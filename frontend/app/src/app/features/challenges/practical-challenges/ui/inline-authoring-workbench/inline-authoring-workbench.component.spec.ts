import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { AnswerKeyDraft, emptyAnswerKey } from '../../data-access/inline-answer-key';
import { ChallengeType } from '../../data-access/practical-challenges.models';

import { InlineAuthoringWorkbenchComponent } from './inline-authoring-workbench.component';

const BUG_SOURCE =
  'public class Main {\n  static int suma(int a, int b) {\n    return a - b;\n  }\n}\n';
const COMPLETION_SOURCE = 'int total = sumar(8, 3);\nSystem.out.println(total);\n';

describe('InlineAuthoringWorkbenchComponent', () => {
  let fixture: ComponentFixture<InlineAuthoringWorkbenchComponent>;
  let keys: AnswerKeyDraft[];
  let sources: string[];
  let statements: string[];
  let saves: number;

  const render = (type: ChallengeType, source: string, key = emptyAnswerKey(type)): void => {
    fixture.componentRef.setInput('type', type);
    fixture.componentRef.setInput('source', source);
    fixture.componentRef.setInput('keyDraft', key);
    fixture.detectChanges();
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [InlineAuthoringWorkbenchComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
    fixture = TestBed.createComponent(InlineAuthoringWorkbenchComponent);
    fixture.componentRef.setInput('challengeTitle', 'Cuando las cuentas no cierran');
    fixture.componentRef.setInput('statement', 'El método suma resta.');
    fixture.componentRef.setInput('languageLabel', 'Java');
    fixture.componentRef.setInput('fileName', 'Main.java');
    keys = [];
    sources = [];
    statements = [];
    saves = 0;
    fixture.componentInstance.keyChange.subscribe(key => {
      keys.push(key);
      fixture.componentRef.setInput('keyDraft', key);
    });
    fixture.componentInstance.sourceChange.subscribe(source => {
      sources.push(source);
      fixture.componentRef.setInput('source', source);
    });
    fixture.componentInstance.statementSave.subscribe(statement => statements.push(statement));
    fixture.componentInstance.save.subscribe(() => saves++);
  });

  const buttonWithText = (text: string): HTMLButtonElement => {
    const button = Array.from(elementOf(fixture).querySelectorAll('button')).find(candidate =>
      candidate.textContent?.includes(text),
    );
    if (!button) throw new Error(`No button with text ${text}`);
    return button;
  };

  const tab = (text: string): HTMLButtonElement => {
    const found = Array.from(
      elementOf(fixture).querySelectorAll<HTMLButtonElement>('[role="tab"]'),
    ).find(candidate => candidate.textContent?.trim() === text);
    if (!found) throw new Error('No tab ' + text);
    return found;
  };

  const exactButton = (text: string): HTMLButtonElement => {
    const found = Array.from(elementOf(fixture).querySelectorAll('button')).find(
      candidate => candidate.textContent?.trim() === text,
    );
    if (!found) throw new Error('No button ' + text);
    return found;
  };

  const lineButtons = (): HTMLButtonElement[] =>
    Array.from(elementOf(fixture).querySelectorAll<HTMLButtonElement>('button[data-line]'));

  it('starts on the code when there is none, and on the answer once there is', () => {
    render(ChallengeType.BugHunting, '');
    expect(fixture.componentInstance.phase()).toBe('code');
    expect(textOf(fixture)).toContain('Escribí el código con los bugs.');

    // Code that arrives on its own (the repository read) moves the setup on to the answer.
    fixture.componentRef.setInput('source', BUG_SOURCE);
    fixture.detectChanges();
    expect(fixture.componentInstance.phase()).toBe('answer');
  });

  it('holds a repository notice in place of the code editor while the repository is not ready', () => {
    fixture.componentRef.setInput('editorWait', 'loading');
    render(ChallengeType.BugHunting, '');
    const wait = (): HTMLElement | null =>
      elementOf(fixture).querySelector('[data-testid="editor-repository-wait"]');

    expect(fixture.componentInstance.phase()).toBe('code');
    expect(wait()?.textContent).toContain('Cargando repositorio');
    expect(wait()?.getAttribute('aria-busy')).toBe('true');
    expect(wait()?.querySelector('h2, [role="heading"][aria-level="2"]')?.textContent).toContain(
      'Cargando repositorio',
    );
    expect(elementOf(fixture).querySelector('.monaco app-monaco-editor')).toBeNull();
    // The rest of the workbench stays on screen.
    expect(textOf(fixture)).toContain('Cuando las cuentas no cierran');

    fixture.componentRef.setInput('editorWait', 'unavailable');
    fixture.detectChanges();
    expect(wait()?.textContent).toContain('aviso de arriba');
    expect(wait()?.hasAttribute('aria-busy')).toBe(false);

    fixture.componentRef.setInput('editorWait', null);
    fixture.detectChanges();
    expect(wait()).toBeNull();
  });

  it('stays on the code while the professor writes the first lines', () => {
    render(ChallengeType.BugHunting, '');

    fixture.componentInstance.onCodeEdited('public class Main {');
    fixture.detectChanges();

    expect(sources).toEqual(['public class Main {']);
    expect(fixture.componentInstance.phase()).toBe('code');
  });

  const stepButton = (label: string): HTMLButtonElement => {
    const found = elementOf(fixture).querySelector<HTMLButtonElement>(
      `.head-main generic-stepper button[aria-label="${label}"]`,
    );
    if (!found) throw new Error('No step ' + label);
    return found;
  };

  it('switches between the code and the bugs from the stepper beside the title', () => {
    render(ChallengeType.BugHunting, BUG_SOURCE);

    stepButton('Código').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.phase()).toBe('code');

    stepButton('Respuesta').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.phase()).toBe('answer');
    expect(lineButtons().length).toBeGreaterThan(0);
  });

  it('switches between the code and the blanks from the stepper beside the title', () => {
    render(ChallengeType.CodeCompletion, COMPLETION_SOURCE);

    stepButton('Código').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.phase()).toBe('code');

    stepButton('Respuesta').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.phase()).toBe('answer');
    expect(fixture.componentInstance.tab()).toBe('answer');
  });

  it('keeps the stepper beside the title while the editor is expanded', () => {
    render(ChallengeType.BugHunting, BUG_SOURCE);

    fixture.componentInstance.focusMode.set(true);
    fixture.detectChanges();

    expect(stepButton('Código')).toBeTruthy();
  });

  it('toggles between the code and the answer from the editor tools', () => {
    render(ChallengeType.BugHunting, BUG_SOURCE);
    expect(() => exactButton('Marcar bugs')).toThrow();

    exactButton('Editar código').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.phase()).toBe('code');
    expect(() => exactButton('Editar código')).toThrow();

    exactButton('Marcar bugs').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.phase()).toBe('answer');
  });

  it('leaves moving between the steps out of the bar at the bottom', () => {
    render(ChallengeType.BugHunting, '');
    const bar = (): HTMLElement => elementOf(fixture).querySelector<HTMLElement>('.actions-bar')!;

    expect(bar().textContent).not.toContain('Definir respuesta');
    fixture.componentInstance.goTo('answer');
    fixture.detectChanges();
    expect(bar().textContent).not.toContain('Anterior');
  });

  it('marks the reference lines of a bug hunting on the code, as blocks', () => {
    render(ChallengeType.BugHunting, BUG_SOURCE);

    expect(fixture.componentInstance.phase()).toBe('answer');
    expect(textOf(fixture)).toContain('Encontrar el bug · Configuración');
    expect(textOf(fixture)).toContain(
      'Para marcar un bloque, hacé clic en su primera línea y después en la última. ' +
        'Para marcar una sola línea, hacé doble clic sobre ella.',
    );
    lineButtons()[2].click();
    fixture.detectChanges();
    expect(keys).toEqual([]);
    expect(textOf(fixture)).toContain('Inicio del bloque');
    lineButtons()[3].click();
    fixture.detectChanges();

    expect(keys.at(-1)?.bugs).toEqual([{ id: 'bug-1', lines: { from: 3, to: 4 } }]);
    expect(textOf(fixture)).toContain('Referencia');
    tab('Respuesta').click();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Líneas de referencia');
    expect(textOf(fixture)).toContain('Líneas 3–4');
  });

  it('lists what is pending and takes the professor to each problem', () => {
    render(ChallengeType.BugHunting, BUG_SOURCE);

    expect(textOf(fixture)).toContain('Pendientes: 1');
    buttonWithText('Guardar desafío').click();
    fixture.detectChanges();

    expect(saves).toBe(0);
    expect(fixture.componentInstance.warningsOpen()).toBe(true);
    fixture.componentInstance.fixIssue({ kind: 'noBugs' });
    expect(fixture.componentInstance.phase()).toBe('answer');
  });

  it('saves a ready challenge right from the answer, with no review step', () => {
    render(ChallengeType.BugHunting, BUG_SOURCE, {
      ...emptyAnswerKey(ChallengeType.BugHunting),
      bugs: [{ id: 'bug-1', lines: { from: 3, to: 3 } }],
    });

    expect(fixture.componentInstance.steps().map(step => step.label)).toEqual([
      'Código',
      'Respuesta',
    ]);
    const text = textOf(fixture);
    expect(text).toContain('Listo para guardar');
    expect(text).not.toContain('Revisar desafío');
    expect(text).not.toContain('Vista del alumno');

    buttonWithText('Guardar desafío').click();
    expect(saves).toBe(1);

    fixture.componentRef.setInput('saved', true);
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('.save-state-saved')?.textContent).toContain(
      'Cambios guardados.',
    );
  });

  it('saves from the code step too, and moves on to the answer', () => {
    render(ChallengeType.BugHunting, '');

    expect(fixture.componentInstance.phase()).toBe('code');
    expect(buttonWithText('Guardar desafío')).toBeTruthy();
    exactButton('Marcar bugs').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.phase()).toBe('answer');
  });

  it('names its save after where the page goes once saved', () => {
    render(ChallengeType.BugHunting, BUG_SOURCE, {
      ...emptyAnswerKey(ChallengeType.BugHunting),
      bugs: [{ id: 'bug-1', lines: { from: 3, to: 3 } }],
    });

    fixture.componentRef.setInput('saveLabel', 'Guardar y volver al curso');
    fixture.detectChanges();

    expect(textOf(fixture)).not.toContain('Guardar desafío');
    buttonWithText('Guardar y volver al curso').click();
    expect(saves).toBe(1);

    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();
    expect(buttonWithText('Guardando').disabled).toBe(true);
  });

  it('opens the configuration of a blank just marked when the student writes the answer too', () => {
    render(ChallengeType.CodeCompletion, COMPLETION_SOURCE, {
      ...emptyAnswerKey(ChallengeType.CodeCompletion),
      answerMode: 'FREE_TEXT',
    });

    fixture.componentInstance.markFragment({ start: 12, end: 23 });
    fixture.detectChanges();

    expect(fixture.componentInstance.editingBlank()).toBe('blank-1');
    expect(textOf(fixture)).toContain('Configurar el hueco 1');
    expect(textOf(fixture)).toContain('Otras respuestas aceptadas');
  });

  it('turns a selected fragment into a blank and opens its configuration', () => {
    render(ChallengeType.CodeCompletion, COMPLETION_SOURCE);

    fixture.componentInstance.markFragment({ start: 12, end: 23 });
    fixture.detectChanges();

    expect(sources.at(-1)).toBe(
      'int total = /*@blank id=blank-1@*/;\nSystem.out.println(total);\n',
    );
    expect(keys.at(-1)?.blanks).toEqual([
      { id: 'blank-1', options: ['sumar(8, 3)'], correct: 'sumar(8, 3)', accepted: [] },
    ]);
    expect(textOf(fixture)).toContain('Configurar el hueco 1');
    expect(textOf(fixture)).toContain('Solo lo ves vos · línea 1');

    fixture.componentInstance.saveBlank({
      correct: 'sumar(8, 3)',
      alternatives: ['restar(8, 3)', 'sumar(3)'],
    });
    fixture.detectChanges();
    expect(keys.at(-1)?.blanks[0].options).toEqual(['sumar(8, 3)', 'restar(8, 3)', 'sumar(3)']);
    expect(fixture.componentInstance.editingBlank()).toBeNull();
    expect(fixture.componentInstance.issues()).toEqual([]);
  });

  it('removes a blank from its configuration, putting its answer back in the code', () => {
    render(ChallengeType.CodeCompletion, 'int total = /*@blank id=blank-1@*/;\n', {
      ...emptyAnswerKey(ChallengeType.CodeCompletion),
      blanks: [{ id: 'blank-1', options: ['x', 'y'], correct: 'x', accepted: [] }],
    });

    fixture.componentInstance.openBlank('blank-1');
    fixture.componentInstance.deleteBlank();
    fixture.detectChanges();

    expect(sources.at(-1)).toBe('int total = x;\n');
    expect(keys.at(-1)?.blanks).toEqual([]);
  });

  it('switches how the student answers from its settings', () => {
    render(ChallengeType.CodeCompletion, COMPLETION_SOURCE);
    tab('Respuesta').click();
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Cómo responde el alumno');
    fixture.componentInstance.setAnswerMode('FREE_TEXT');
    fixture.componentInstance.setScoringMode('PROPORTIONAL');

    expect(keys.map(key => [key.answerMode, key.scoringMode])).toEqual([
      ['FREE_TEXT', 'ALL_OR_NOTHING'],
      ['FREE_TEXT', 'PROPORTIONAL'],
    ]);
  });

  it('saves the statement from its dialog and closes it once the page saved it', () => {
    render(ChallengeType.BugHunting, BUG_SOURCE);

    exactButton('Editar').click();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Qué tiene que resolver el alumno');
    fixture.componentInstance.submitStatement('Nueva consigna');
    expect(statements).toEqual(['Nueva consigna']);

    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();
    expect(fixture.componentInstance.statementOpen()).toBe(true);
    // A save with nothing to send ends at once: only the count of saves tells it.
    fixture.componentRef.setInput('saving', false);
    fixture.componentRef.setInput('statementSaves', 1);
    fixture.detectChanges();
    expect(fixture.componentInstance.statementOpen()).toBe(false);
    expect(textOf(fixture)).toContain('Guardaste la consigna.');
  });

  it('keeps the statement dialog open when its save fails', () => {
    render(ChallengeType.BugHunting, BUG_SOURCE);
    fixture.componentInstance.openStatement();
    fixture.componentInstance.submitStatement('');
    fixture.componentRef.setInput('statementError', 'La consigna no puede quedar vacía.');
    fixture.detectChanges();

    expect(fixture.componentInstance.statementOpen()).toBe(true);
    expect(textOf(fixture)).toContain('La consigna no puede quedar vacía.');
  });
});
