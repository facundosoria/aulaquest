import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { PackDimension } from '../../data-access/catalogs.models';
import { CustomDimensionsEditorComponent } from './custom-dimensions-editor.component';

const dimension = (key: string, weight: number | null): PackDimension => ({
  key,
  label: `Dimensión ${key}`,
  criterion: 'Qué mira',
  weight,
  anchors: {
    low: { behavior: 'bajo', reference_score: 30, example: 'ej' },
    medium: { behavior: 'medio', reference_score: 60, example: 'ej' },
    high: { behavior: 'alto', reference_score: 90, example: 'ej' },
  },
});

describe('CustomDimensionsEditorComponent', () => {
  let fixture: ComponentFixture<CustomDimensionsEditorComponent>;
  let editor: CustomDimensionsEditorComponent;
  let emitted: PackDimension[][];

  /** Mirrors the owning page: every change becomes the new input. */
  function render(dimensions: PackDimension[], busy = false): HTMLElement {
    TestBed.configureTestingModule({
      imports: [CustomDimensionsEditorComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(CustomDimensionsEditorComponent);
    editor = fixture.componentInstance;
    emitted = [];
    editor.dimensionsChange.subscribe(next => {
      emitted.push(next);
      fixture.componentRef.setInput('dimensions', next);
    });
    fixture.componentRef.setInput('dimensions', dimensions);
    fixture.componentRef.setInput('editable', true);
    fixture.componentRef.setInput('busy', busy);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('keepsEachDimensionsIdAcrossEditsAndMovesThemUpOnRemoval', () => {
    render([dimension('a', 40), dimension('b', 30), dimension('c', 30)]);
    const [a, b, c] = [editor.idAt(0), editor.idAt(1), editor.idAt(2)];
    expect(new Set([a, b, c]).size).toBe(3);

    editor.setField(1, 'key', 'b2');
    expect([editor.idAt(0), editor.idAt(1), editor.idAt(2)]).toEqual([a, b, c]);

    editor.remove(0);
    expect([editor.idAt(0), editor.idAt(1)]).toEqual([b, c]);

    editor.add();
    expect(editor.idAt(0)).toBe(b);
    expect(editor.idAt(1)).toBe(c);
    expect([a, b, c]).not.toContain(editor.idAt(2));
  });

  it('givesFreshIdsWhenTheWholeListIsReplaced', () => {
    render([dimension('a', 100)]);
    const first = editor.idAt(0);

    fixture.componentRef.setInput('dimensions', [
      dimension('x', 50),
      dimension('y', 50),
      dimension('z', 0),
    ]);

    expect([editor.idAt(0), editor.idAt(1), editor.idAt(2)]).not.toContain(first);
    expect(emitted).toHaveLength(0);
  });

  it('blocksRemovingAndAddingWhileASaveIsRunning', () => {
    const element = render([dimension('a', 100)], true);

    const buttons = [...element.querySelectorAll('generic-button')];
    const remove = buttons.find(button =>
      button.textContent?.includes('courses.calibration.packs.editor.removeDimension'),
    );
    const add = buttons.find(button =>
      button.textContent?.includes('courses.calibration.packs.editor.addDimension'),
    );
    expect(remove?.querySelector('button')?.disabled).toBe(true);
    expect(add?.querySelector('button')?.disabled).toBe(true);
  });
});
