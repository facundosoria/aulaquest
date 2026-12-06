import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { CatalogParam, CriterionParamValue } from '../../data-access/rubric-document.models';
import { RubricParamFieldComponent } from './rubric-param-field.component';

describe('RubricParamFieldComponent', () => {
  let fixture: ComponentFixture<RubricParamFieldComponent>;
  let emitted: CriterionParamValue[];
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const render = (param: CatalogParam, value?: CriterionParamValue): void => {
    fixture = TestBed.createComponent(RubricParamFieldComponent);
    fixture.componentRef.setInput('param', param);
    fixture.componentRef.setInput('value', value);
    emitted = [];
    fixture.componentInstance.valueChange.subscribe(next => emitted.push(next));
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('shows a number field with the help and the limits for an integer', () => {
    render(
      {
        id: 'max_statements',
        type: 'INTEGER',
        name: 'Máximo',
        help: 'Sentencias',
        min: 5,
        max: 200,
      },
      25,
    );

    expect(host().querySelector('generic-input')).not.toBeNull();
    expect(host().querySelector('input')?.value).toBe('25');
    expect(host().textContent).toContain('Entre 5 y 200');
  });

  it('emits a number for an integer and keeps text that is not one', () => {
    render({ id: 'max', type: 'INTEGER', name: 'Máximo', help: '' }, 25);

    fixture.componentInstance.changeNumber('30');
    fixture.componentInstance.changeNumber('3x');

    expect(emitted).toEqual([30, '3x']);
  });

  it('uses a checkbox for yes/no', () => {
    render({ id: 'check', type: 'BOOLEAN', name: 'Revisar', help: 'Ayuda' }, true);

    expect(host().querySelector('generic-checkbox')).not.toBeNull();
  });

  it('uses a select for a closed list of texts', () => {
    render({ id: 'mode', type: 'TEXT', name: 'Modo', help: '', allowed: ['a', 'b'] }, 'a');

    expect(host().querySelector('generic-select')).not.toBeNull();
  });

  it('writes a list one item per line and keeps a line break while it is typed', () => {
    render({ id: 'files', type: 'TEXT_LIST', name: 'Archivos', help: '', max: 30 }, ['README.md']);
    expect(host().querySelector('textarea')?.value).toBe('README.md');

    fixture.componentInstance.changeList('README.md\n');

    expect(emitted).toEqual([['README.md']]);
    expect(fixture.componentInstance.listText()).toBe('README.md\n');

    fixture.componentInstance.changeList('README.md\n  docs/ \n\n');

    expect(emitted.at(-1)).toEqual(['README.md', 'docs/']);
  });

  describe('clamping on blur', () => {
    const param: CatalogParam = {
      id: 'max_statements',
      type: 'INTEGER',
      name: 'Máximo',
      help: '',
      min: 5,
      max: 200,
    };
    const leave = (text: string): HTMLInputElement => {
      const input = host().querySelector('input')!;
      input.value = text;
      input.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
      return input;
    };

    it('brings a number out of the range to the nearest limit when asked', () => {
      render(param, 30);
      fixture.componentRef.setInput('clampOnBlur', true);
      fixture.detectChanges();

      expect(leave('999').value).toBe('200');
      expect(leave('2').value).toBe('5');
      expect(leave('0009184').value).toBe('200');
      expect(emitted).toEqual([200, 5, 200]);
    });

    it('keeps text that is not a number, so its error can say what is wrong', () => {
      render(param, 30);
      fixture.componentRef.setInput('clampOnBlur', true);
      fixture.detectChanges();
      leave('abc');
      expect(emitted).toEqual([]);
    });

    it('does not clamp for the editors that did not ask for it', () => {
      render(param, 30);
      expect(leave('999').value).toBe('999');
      expect(emitted).toEqual([]);
    });
  });
});
