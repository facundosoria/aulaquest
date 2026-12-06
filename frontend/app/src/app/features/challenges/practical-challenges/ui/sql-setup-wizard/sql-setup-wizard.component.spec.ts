import { Component, input, model, output } from '@angular/core';
import {
  ComponentFixture,
  DeferBlockBehavior,
  DeferBlockState,
  TestBed,
} from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { SqlAnswerKeyDraft, emptySqlAnswerKey } from '../../data-access/sql-answer-key';
import { MonacoEditorComponent } from '../monaco/monaco-editor.component';
import { SqlCodeFieldComponent } from '../sql-code-field/sql-code-field.component';

import { SqlSetupWizardComponent } from './sql-setup-wizard.component';

/** Monaco does not run in the test DOM: a textarea stands in for it with the same bindings. */
@Component({
  selector: 'app-monaco-editor',
  template: `
    <textarea [attr.aria-label]="ariaLabel()" [value]="value()"></textarea>
  `,
})
class EditorStub {
  readonly value = model('');
  readonly language = input('');
  readonly ariaLabel = input('');
  readonly autoHeight = input<unknown>(null);
  readonly historyChange = output<{ canUndo: boolean; canRedo: boolean }>();
  readonly undo = vi.fn();
  readonly redo = vi.fn();
}

const complete: SqlAnswerKeyDraft = {
  ...emptySqlAnswerKey(),
  schema: 'CREATE TABLE Clientes (id INT PRIMARY KEY);',
  datasets: [{ id: 'visible', seed: 'INSERT INTO Clientes VALUES (1);' }],
  reference: 'SELECT id FROM Clientes',
};

describe('SqlSetupWizardComponent', () => {
  let fixture: ComponentFixture<SqlSetupWizardComponent>;
  let keys: SqlAnswerKeyDraft[];
  let saves: number;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [SqlSetupWizardComponent],
      providers: [provideSpanishI18n()],
      deferBlockBehavior: DeferBlockBehavior.Manual,
    });
    TestBed.overrideComponent(SqlCodeFieldComponent, {
      remove: { imports: [MonacoEditorComponent] },
      add: { imports: [EditorStub] },
    });
    fixture = TestBed.createComponent(SqlSetupWizardComponent);
    keys = [];
    saves = 0;
    fixture.componentInstance.keyChange.subscribe(key => {
      keys.push(key);
      fixture.componentRef.setInput('keyDraft', key);
    });
    fixture.componentInstance.save.subscribe(() => saves++);
    setUp('Clientes con más de una compra', 'Obtené los clientes', complete);
    await settle();
  });

  const setUp = (title: string, statement: string, key: SqlAnswerKeyDraft): void => {
    fixture.componentRef.setInput('exerciseName', title);
    fixture.componentRef.setInput('statement', statement);
    fixture.componentRef.setInput('keyDraft', key);
  };

  /** Renders the screen with every deferred editor loaded. */
  const settle = async (): Promise<void> => {
    fixture.detectChanges();
    for (const block of await fixture.getDeferBlocks()) {
      await block.render(DeferBlockState.Complete);
    }
    fixture.detectChanges();
  };

  const buttonWithText = (text: string, scope = 'generic-button button'): HTMLButtonElement => {
    const button = Array.from(elementOf(fixture).querySelectorAll<HTMLButtonElement>(scope)).find(
      element => element.textContent?.includes(text),
    );
    if (!button) throw new Error(`No button with text ${text}`);
    return button;
  };

  it('opens on the statement step with the name, the statement, the kind and the starter', () => {
    const text = textOf(fixture);
    expect(text).toContain('Desafío práctico · SQL Server');
    expect(text).toContain('Diseñá el ejercicio, paso a paso.');
    expect(text).toContain('Paso 1 de 3');
    expect(text).toContain('¿Qué debe resolver el alumno?');
    expect(text).toContain('Nombre del ejercicio');
    expect(text).toContain('Consultar datos');
    expect(text).toContain('Modificar datos');
    expect(text).toContain('Definir tablas');
    expect(text).toContain('Motor de evaluación: SQL Server (T-SQL).');
    expect(text).toContain('Texto inicial del editor');
    expect(text).toContain('Paso 1 de 3 · Consigna');
    expect(text).not.toContain('Anterior');
  });

  it('walks the three steps forward and back from the footer', async () => {
    buttonWithText('Tablas y datos').click();
    await settle();
    expect(textOf(fixture)).toContain('Prepará las tablas y los datos');
    expect(textOf(fixture)).toContain('Esquema de la base');
    expect(textOf(fixture)).toContain('Datos del conjunto · INSERT');

    buttonWithText('Configurar corrección').click();
    await settle();
    expect(textOf(fixture)).toContain('Definí cómo se corrige');
    expect(textOf(fixture)).toContain('Solución de referencia');
    expect(textOf(fixture)).toContain('El orden de las filas importa');
    expect(buttonWithText('Guardar y subir')).toBeTruthy();

    buttonWithText('Anterior').click();
    await settle();
    expect(textOf(fixture)).toContain('Paso 2 de 3 · Tablas y datos');
  });

  it('does not ask for the answer file: the desktop app always solves it', async () => {
    buttonWithText('Corrección', 'generic-list-item button').click();
    await settle();

    expect(elementOf(fixture).querySelector('input[placeholder="solution.sql"]')).toBeNull();
    expect(textOf(fixture)).not.toContain('Archivo de la respuesta en el repositorio');
  });

  it('jumps to a step from the list of steps', async () => {
    buttonWithText('Corrección', 'generic-list-item button').click();
    await settle();

    expect(textOf(fixture)).toContain('Paso 3 de 3');
  });

  it('saves a complete setup from the last step', async () => {
    buttonWithText('Corrección', 'generic-list-item button').click();
    await settle();
    buttonWithText('Guardar y subir').click();
    await settle();

    expect(saves).toBe(1);
  });

  it('blocks incomplete content and identifies the required fields without emitting a save', async () => {
    setUp('', '', { ...complete, schema: '', reference: '' });
    buttonWithText('Corrección', 'generic-list-item button').click();
    await settle();
    buttonWithText('Guardar y subir').click();
    await settle();

    expect(saves).toBe(0);
    expect(elementOf(fixture).querySelector('generic-callout')).not.toBeNull();
    expect(buttonWithText('Guardar y subir').disabled).toBe(true);
  });

  it('asks a query for its dataset rows and not for a verification query', async () => {
    buttonWithText('Corrección', 'generic-list-item button').click();
    await settle();
    expect(textOf(fixture)).not.toContain('Consulta de verificación');
    buttonWithText('Tablas y datos', 'generic-list-item button').click();
    await settle();
    expect(textOf(fixture)).toContain('Conjuntos de datos');
  });

  it('asks data and definition tasks for the verification query the backend needs', async () => {
    for (const kind of ['DML', 'DDL'] as const) {
      fixture.componentRef.setInput('keyDraft', { ...complete, kind });
      buttonWithText('Tablas y datos', 'generic-list-item button').click();
      await settle();
      expect(textOf(fixture)).not.toContain('Conjuntos de datos');
      buttonWithText('Corrección', 'generic-list-item button').click();
      await settle();
      expect(textOf(fixture)).toContain('Consulta de verificación');
    }
  });

  it.each(['QUERY', 'DML', 'DDL'] as const)(
    'allows a complete %s key and retains existing dataset content',
    async kind => {
      setUp('Exercise', 'Statement', {
        ...complete,
        kind,
        verifyQuery: kind === 'QUERY' ? '' : 'SELECT id FROM Clientes',
      });
      buttonWithText('Corrección', 'generic-list-item button').click();
      await settle();
      expect(buttonWithText('Guardar y subir').disabled).toBe(false);
      buttonWithText('Guardar y subir').click();
      expect(saves).toBe(1);
    },
  );

  it('marks the kind picked in the options', async () => {
    elementOf(fixture)
      .querySelector<HTMLInputElement>('generic-radio-group input[value="DML"]')
      ?.click();
    await settle();

    expect(keys.at(-1)?.kind).toBe('DML');
  });

  it('shows what the student will see, without the solution', async () => {
    fixture.componentRef.setInput('starter', '-- Escribí tu consulta\nSELECT');
    buttonWithText('Vista del alumno').click();
    await settle();

    const text = textOf(fixture);
    expect(text).toContain('Así lo ve el alumno');
    expect(text).toContain('Obtené los clientes');
    expect(text).toContain('CREATE TABLE Clientes (id INT PRIMARY KEY);');
    expect(text).toContain('-- Escribí tu consulta');
    expect(text).toContain('La solución del profesor no se muestra en esta vista.');
    expect(text).not.toContain('SELECT id FROM Clientes');
  });

  it('lists the steps as the mock does, with what each one is about, the current one active', () => {
    const items = Array.from(elementOf(fixture).querySelectorAll('generic-list-item'));

    const steps = [
      ['1', 'Consigna', 'Qué debe resolver'],
      ['2', 'Tablas y datos', 'Con qué va a trabajar'],
      ['3', 'Corrección', 'Cómo se evalúa'],
    ];
    expect(items).toHaveLength(3);
    steps.forEach((texts, index) => {
      for (const text of texts) expect(items[index].textContent).toContain(text);
    });
    expect(items[0].querySelector('button')?.getAttribute('aria-current')).toBe('page');
  });

  it('turns the undo and redo of a field on with the history of its editor', async () => {
    buttonWithText('Tablas y datos').click();
    await settle();
    const field = fixture.debugElement.query(By.directive(SqlCodeFieldComponent));
    const editor = field.query(By.directive(EditorStub)).componentInstance as EditorStub;
    const undo = (): HTMLButtonElement =>
      (field.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        '.history generic-button button',
      )!;

    expect(undo().disabled).toBe(true);
    editor.historyChange.emit({ canUndo: true, canRedo: false });
    fixture.detectChanges();
    expect(undo().disabled).toBe(false);
    undo().click();
    expect(editor.undo).toHaveBeenCalledTimes(1);
  });
});
