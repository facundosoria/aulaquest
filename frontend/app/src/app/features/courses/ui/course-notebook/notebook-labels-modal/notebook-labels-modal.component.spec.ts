import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { NotebookLabel, NotebookSource } from '../../../data-access/notebook.models';
import {
  NOTEBOOK_LABEL_NAME_MAX,
  NotebookLabelRename,
  NotebookLabelsModalComponent,
  labelNameProblem,
} from './notebook-labels-modal.component';

const labels: NotebookLabel[] = [
  { id: 'l1', name: 'Parcial', color: null },
  { id: 'l2', name: 'TP 2', color: null },
];

const own = (id: string, labelNames: string[]): NotebookSource => ({
  id,
  name: id,
  origin: 'own',
  kind: 'file',
  unit: null,
  state: 'ready',
  labels: labelNames,
  failure: null,
});

describe('labelNameProblem', () => {
  it('refuses empty, too long and repeated names, case and spaces aside', () => {
    expect(labelNameProblem('   ', labels)).toBe('empty');
    expect(labelNameProblem('x'.repeat(NOTEBOOK_LABEL_NAME_MAX + 1), labels)).toBe('tooLong');
    expect(labelNameProblem('  parcial ', labels)).toBe('duplicate');
    expect(labelNameProblem('Final', labels)).toBeNull();
  });

  it('lets a label keep its own name while renaming it', () => {
    expect(labelNameProblem('Parcial', labels, 'l1')).toBeNull();
    expect(labelNameProblem('TP 2', labels, 'l1')).toBe('duplicate');
  });
});

describe('NotebookLabelsModalComponent', () => {
  let fixture: ComponentFixture<NotebookLabelsModalComponent>;
  const root = (): HTMLElement => document.body;
  const text = (): string => (root().textContent ?? '').replace(/\s+/g, ' ');
  const button = (label: string): HTMLButtonElement | undefined =>
    [...root().querySelectorAll<HTMLButtonElement>('.body button, .actions button')].find(
      b => b.textContent?.trim() === label,
    );
  const input = (): HTMLInputElement => root().querySelector<HTMLInputElement>('.new-label input')!;
  const type = (value: string): void => {
    const field = input();
    field.value = value;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  function render(list: readonly NotebookLabel[] = labels): void {
    fixture = TestBed.createComponent(NotebookLabelsModalComponent);
    fixture.componentRef.setInput('labels', list);
    fixture.componentRef.setInput('sources', [
      own('a', ['Parcial']),
      own('b', ['Parcial', 'TP 2']),
    ]);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  }

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [NotebookLabelsModalComponent],
      providers: [provideSpanishI18n()],
    }),
  );

  afterEach(() => fixture?.destroy());

  it('lists the labels with how many own sources use each', () => {
    render();
    expect(text()).toContain('Parcial');
    expect(text()).toContain('Fuentes con esta etiqueta: 2');
    expect(text()).toContain('Fuentes con esta etiqueta: 1');
  });

  it('creates a label, and refuses a repeated name before sending it', () => {
    render();
    const created: string[] = [];
    fixture.componentInstance.created.subscribe(name => created.push(name));
    type('parcial');
    expect(text()).toContain('Ya tenés una etiqueta con ese nombre.');
    expect(button('Crear')?.disabled).toBe(true);
    type('  Final  ');
    button('Crear')?.click();
    expect(created).toEqual(['Final']);
  });

  it('keeps the typed name until the backend takes it', () => {
    render();
    type('Final');
    button('Crear')?.click();
    // It failed: the labels did not change, so the name is still there to try again.
    fixture.componentRef.setInput('failed', true);
    fixture.detectChanges();
    expect(input().value).toBe('Final');

    fixture.componentRef.setInput('labels', [...labels, { id: 'l3', name: 'Final', color: null }]);
    fixture.componentRef.setInput('failed', false);
    fixture.detectChanges();
    expect(input().value).toBe('');
  });

  it('clears the name also when the backend writes it another way', () => {
    render();
    type('final');
    button('Crear')?.click();
    fixture.componentRef.setInput('labels', [...labels, { id: 'l3', name: 'Final', color: null }]);
    fixture.detectChanges();
    expect(input().value).toBe('');
  });

  it('renames a label in its row', () => {
    render();
    const renamed: NotebookLabelRename[] = [];
    fixture.componentInstance.renamed.subscribe(change => renamed.push(change));
    root().querySelector<HTMLElement>('[aria-label="Renombrar la etiqueta TP 2"]')!.click();
    fixture.detectChanges();
    const field = root().querySelector<HTMLInputElement>('.row input')!;
    field.value = 'TP 3';
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    button('Guardar')?.click();
    expect(renamed).toEqual([{ id: 'l2', name: 'TP 3' }]);
    // Until the labels say the new name, the row keeps what was typed.
    fixture.detectChanges();
    expect(root().querySelector<HTMLInputElement>('.row input')?.value).toBe('TP 3');
    fixture.componentRef.setInput('labels', [labels[0], { ...labels[1], name: 'TP 3' }]);
    fixture.detectChanges();
    expect(root().querySelector('.row input')).toBeNull();
  });

  it('asks before deleting, saying the sources stay', () => {
    render();
    const removed: NotebookLabel[] = [];
    fixture.componentInstance.removed.subscribe(label => removed.push(label));
    root().querySelector<HTMLElement>('[aria-label="Borrar la etiqueta Parcial"]')!.click();
    fixture.detectChanges();
    const confirm = fixture.debugElement.query(By.directive(GenericConfirmModal))
      .componentInstance as GenericConfirmModal;
    expect(confirm.open()).toBe(true);
    expect(confirm.destructive()).toBe(true);
    expect(confirm.title()).toBe('¿Borrar «Parcial»?');
    expect(confirm.message()).toContain('en uso: 2');
    expect(confirm.message()).toContain('las fuentes no se borran');
    expect(removed).toEqual([]);
    confirm.confirmed.emit();
    expect(removed.map(label => label.id)).toEqual(['l1']);
  });

  it('invites to create the first label when there are none', () => {
    render([]);
    expect(text()).toContain('Todavía no tenés etiquetas');
  });
});
