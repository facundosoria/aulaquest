import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { GenericCheckbox, GenericInput, GenericSearchField } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { GenerationMaterialDocument } from '../../data-access/question-generator.models';
import { GenerationFormDocument } from '../../data-access/question-generator.rules';
import { GenerationMaterialPickerComponent } from './generation-material-picker.component';

const doc = (id: string, name: string, pageCount = 10): GenerationMaterialDocument => ({
  id,
  name,
  pageCount,
});

const chosen = (documentId: string): GenerationFormDocument => ({
  documentId,
  pageFrom: null,
  pageTo: null,
});

const SHORT = [doc('notes', 'Apuntes.pdf', 12), doc('guide', 'Guia.pdf', 1)];
/** One more than the threshold, so the search field shows. */
const LONG = [
  doc('trees', 'Árboles binarios.pdf', 30),
  ...Array.from({ length: 8 }, (_, index) => doc(`unit-${index}`, `Unidad ${index + 1}.pdf`)),
];

describe('GenerationMaterialPickerComponent (HU120)', () => {
  let fixture: ComponentFixture<GenerationMaterialPickerComponent>;

  const render = (
    material: GenerationMaterialDocument[],
    documents: GenerationFormDocument[] = [],
  ): void => {
    fixture.componentRef.setInput('material', material);
    fixture.componentRef.setInput('documents', documents);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [GenerationMaterialPickerComponent],
    });
    fixture = TestBed.createComponent(GenerationMaterialPickerComponent);
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';
  const documents = (): GenerationFormDocument[] => fixture.componentInstance.documents();
  const all = <T>(type: new (...args: never[]) => T): T[] =>
    fixture.debugElement
      .queryAll(By.directive(type))
      .map(element => element.componentInstance as T);
  const checkbox = (name: string): GenericCheckbox =>
    all(GenericCheckbox).find(candidate => candidate.label() === name)!;
  const pagesOf = (name: string): HTMLElement | null =>
    host().querySelector<HTMLElement>(`.pages[aria-label="${name}"]`);
  const pageField = (name: string, label: string): GenericInput =>
    fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .filter(element => pagesOf(name)?.contains(element.nativeElement as Node))
      .map(element => element.componentInstance as GenericInput)
      .find(input => input.label() === label)!;
  const search = (query: string): void => {
    all(GenericSearchField)[0].value.set(query);
    fixture.detectChanges();
  };

  it('lists the material with its pages, one line per document', () => {
    render(SHORT);

    expect(all(GenericCheckbox).map(box => box.label())).toEqual(['Apuntes.pdf', 'Guia.pdf']);
    expect(text()).toContain('12 páginas');
    expect(text()).toContain('1 página');
  });

  it('a checked document joins the chosen ones and shows its pages on the same line', () => {
    render(SHORT);

    checkbox('Apuntes.pdf').checked.set(true);
    fixture.detectChanges();

    expect(documents()).toEqual([chosen('notes')]);
    expect(pagesOf('Apuntes.pdf')).not.toBeNull();
    expect(pagesOf('Guia.pdf')).toBeNull();
  });

  it('offers no page range for a one-page document: the whole document is used', () => {
    render(SHORT);

    checkbox('Guia.pdf').checked.set(true);
    fixture.detectChanges();

    // It is chosen, but there is nothing to range over.
    expect(documents()).toEqual([chosen('guide')]);
    expect(pagesOf('Guia.pdf')).toBeNull();
  });

  it('edits the page range of a chosen document, named by the document for assistive tech', () => {
    render(SHORT, [chosen('notes')]);

    expect(pagesOf('Apuntes.pdf')?.getAttribute('role')).toBe('group');
    pageField('Apuntes.pdf', 'Hasta pág.').value.set('6');
    fixture.detectChanges();

    expect(documents()).toEqual([{ documentId: 'notes', pageFrom: null, pageTo: 6 }]);
  });

  it('unchecking a document drops it and its range', () => {
    render(SHORT, [{ documentId: 'notes', pageFrom: 2, pageTo: 3 }, chosen('guide')]);

    checkbox('Apuntes.pdf').checked.set(false);
    fixture.detectChanges();

    expect(documents()).toEqual([chosen('guide')]);
  });

  it('a short list has no search field', () => {
    render(SHORT);

    expect(all(GenericSearchField)).toHaveLength(0);
  });

  it('a long list is searched by name, ignoring accents, and says how many match', () => {
    render(LONG);

    search('arbol');

    expect(all(GenericCheckbox).map(box => box.label())).toEqual(['Árboles binarios.pdf']);
    expect(host().querySelector('[role="status"]')?.textContent).toContain('Mostrando 1 de 9');
  });

  it('says when no document matches', () => {
    render(LONG);

    search('hashing');

    expect(all(GenericCheckbox)).toHaveLength(0);
    expect(text()).toContain('Ningún documento coincide con «hashing».');
  });

  it('a chosen document stays chosen while the search hides it', () => {
    render(LONG, [chosen('trees')]);

    search('unidad 1');

    expect(documents()).toEqual([chosen('trees')]);
  });

  it('at the limit, the unchosen documents cannot be checked and the reason is said', () => {
    render(
      LONG,
      LONG.slice(0, 5).map(document => chosen(document.id)),
    );

    const boxes = all(GenericCheckbox);
    expect(boxes.filter(box => box.checked()).every(box => !box.disabled())).toBe(true);
    expect(boxes.filter(box => !box.checked()).every(box => box.disabled())).toBe(true);
    expect(text()).toContain('Llegaste al máximo de 5 documentos. Quitá uno para elegir otro.');
  });

  it('the catalog is a named, keyboard-reachable region that scrolls on its own', () => {
    render(LONG);

    const catalog = host().querySelector<HTMLElement>('.catalog')!;
    expect(catalog.getAttribute('role')).toBe('region');
    expect(catalog.getAttribute('aria-label')).toBe('Material disponible');
    expect(catalog.getAttribute('tabindex')).toBe('0');
  });

  it('turns every control off while the request is being sent', () => {
    render(LONG, [chosen('trees')]);
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    expect(all(GenericCheckbox).every(box => box.disabled())).toBe(true);
    expect(all(GenericSearchField)[0].disabled()).toBe(true);
    expect(all(GenericInput).every(input => input.disabled())).toBe(true);
  });
});
