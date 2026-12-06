import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericTooltip } from '@2026-p4-fe/ui';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { OpenAnswerGradingCriterion } from '../../data-access/theory-bank.models';
import { OpenAnswerCriteriaEditorComponent } from './open-answer-criteria-editor.component';

describe('OpenAnswerCriteriaEditorComponent (D24)', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  const render = (
    criteria: OpenAnswerGradingCriterion[] = [],
    generalInstructions = '',
  ): ComponentFixture<OpenAnswerCriteriaEditorComponent> => {
    const fixture = TestBed.createComponent(OpenAnswerCriteriaEditorComponent);
    fixture.componentRef.setInput('criteria', criteria);
    fixture.componentRef.setInput('generalInstructions', generalInstructions);
    fixture.detectChanges();
    return fixture;
  };

  const element = (fixture: ComponentFixture<OpenAnswerCriteriaEditorComponent>): HTMLElement =>
    fixture.nativeElement as HTMLElement;

  const text = (fixture: ComponentFixture<OpenAnswerCriteriaEditorComponent>): string =>
    element(fixture).textContent?.replace(/\s+/g, ' ') ?? '';

  const row = (key: string, weight: number, name = key): OpenAnswerGradingCriterion => ({
    key,
    name,
    description: `About ${name}`,
    weight,
  });

  it('is optional: it offers "Agregar criterios", which starts with one row worth 100', () => {
    const fixture = render();
    const add = element(fixture).querySelector<HTMLButtonElement>('.add-criterion');

    expect(add?.textContent).toContain('Agregar criterios');
    add?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.criteria()).toEqual([
      { key: '', name: '', description: '', weight: 100 },
    ]);
    expect(element(fixture).querySelectorAll('.criterion-row')).toHaveLength(1);
    expect(text(fixture)).toContain('Suma: 100 / 100');
  });

  it('keeps the note about optional criteria with no rows, as when the last one is removed', () => {
    const fixture = render();

    expect(element(fixture).querySelector('.optional-note')?.textContent).toContain(
      'Los criterios son opcionales, pero te sugerimos agregarlos',
    );
    expect(text(fixture)).not.toContain('Opcional: repartí la nota');
  });

  it('makes the key from the name without repeating it', () => {
    const fixture = render();
    const editor = fixture.componentInstance;

    editor.add();
    editor.rename(0, 'Claridad Conceptual');
    editor.add();
    editor.rename(1, 'Claridad conceptual');

    expect(editor.criteria().map(each => each.key)).toEqual([
      'claridad_conceptual',
      'claridad_conceptual_2',
    ]);
  });

  it('keeps the key of a saved criterion when it is renamed', () => {
    const fixture = render([row('concept', 100, 'Concept')]);
    const editor = fixture.componentInstance;

    editor.rename(0, 'Main idea');

    expect(editor.criteria()[0]).toMatchObject({ key: 'concept', name: 'Main idea' });
  });

  it('locks "Agregar" at 10 rows, so the 11th cannot be added', () => {
    const ten = Array.from({ length: 10 }, (_, i) => row(`c${i}`, 10));
    const fixture = render(ten);
    const add = element(fixture).querySelector<HTMLButtonElement>('.add-criterion');

    expect(add?.disabled).toBe(true);
    expect(text(fixture)).toContain('Llegaste al máximo de 10 criterios.');
    fixture.componentInstance.add();

    expect(fixture.componentInstance.criteria()).toHaveLength(10);
  });

  it('accepts 33,3 + 33,3 + 33,4 as 100, in any order', () => {
    // 33.4 + 33.3 + 33.3 is 99.99999999999999 in plain floating point.
    const fixture = render([row('a', 33.4), row('b', 33.3), row('c', 33.3)]);

    expect(text(fixture)).toContain('Suma: 100 / 100');
    expect(text(fixture)).not.toContain('Los pesos tienen que sumar 100');
  });

  it('accepts three shares of 33,33 as 100, within the 0,05 tolerance', () => {
    const fixture = render([row('a', 33.33), row('b', 33.33), row('c', 33.33)]);

    expect(text(fixture)).toContain('Suma: 100 / 100');
    expect(text(fixture)).not.toContain('99,99');
    expect(text(fixture)).not.toContain('Los pesos tienen que sumar 100');
    // Within the tolerance the label reads 100, not the raw 99,99.
    expect(text(fixture)).toContain('Suma: 100 / 100');
    expect(text(fixture)).not.toContain('99,99');
  });

  it('warns while the sum is 99,9', () => {
    const fixture = render([row('a', 50), row('b', 49.9)]);

    expect(text(fixture)).toContain('Suma: 99,9 / 100');
    expect(text(fixture)).toContain('Los pesos tienen que sumar 100');
  });

  it('keeps a typed weight with its decimals, and warns about one out of range', () => {
    const fixture = render([row('a', 100)]);
    const editor = fixture.componentInstance;

    editor.weigh(0, '33.33');
    expect(editor.criteria()[0].weight).toBe(33.33);

    editor.weigh(0, '33,33');
    expect(editor.criteria()[0].weight).toBe(33.33);

    editor.weigh(0, '0');
    fixture.detectChanges();
    expect(element(fixture).querySelector('.criterion-row')?.textContent).toContain(
      'El peso tiene que ser mayor que 0 y hasta 100',
    );
  });

  it('counts an emoji as one character in the total text', () => {
    // 1 (emoji) + 2 + 3195 = 3198, not 3199 as UTF-16 would count it; shown from 3200 on.
    const filler = 'x'.repeat(3195);
    const fixture = render([{ key: 'a', name: '🙂', description: 'ab', weight: 100 }], filler);
    expect(text(fixture)).not.toContain('Texto total');

    fixture.componentRef.setInput('generalInstructions', filler + 'xx');
    fixture.detectChanges();
    expect(text(fixture)).toContain('Texto total: 3200 / 4000');
  });

  it('shows the total text only from 80% of the limit, and always when over it', () => {
    const rows = [{ key: 'a', name: 'a', description: 'b', weight: 100 }];
    expect(text(render(rows, 'x'.repeat(100)))).not.toContain('Texto total');
    expect(text(render(rows, 'x'.repeat(3197)))).not.toContain('Texto total');
    expect(text(render(rows, 'x'.repeat(3198)))).toContain('Texto total: 3200 / 4000');
    const over = text(render(rows, 'x'.repeat(4000)));
    expect(over).toContain('Texto total: 4002 / 4000');
    expect(over).toContain('se pasan de 4000 caracteres');
  });

  it('splits 100 into the same rounded share for every row', () => {
    const fixture = render([row('a', 10), row('b', 20), row('c', 30)]);
    element(fixture).querySelector<HTMLButtonElement>('.split-evenly')?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.criteria().map(each => each.weight)).toEqual([
      33.33, 33.33, 33.33,
    ]);
    expect(text(fixture)).toContain('Suma: 100 / 100');

    const four = render([row('a', 1), row('b', 1), row('c', 1), row('d', 1)]);
    four.componentInstance.splitEvenly();
    expect(four.componentInstance.criteria().map(each => each.weight)).toEqual([25, 25, 25, 25]);

    const seven = render(Array.from({ length: 7 }, (_, i) => row(String(i), 1)));
    seven.componentInstance.splitEvenly();
    expect(seven.componentInstance.criteria().map(each => each.weight)).toEqual(
      Array.from({ length: 7 }, () => 14.29),
    );
  });

  it('starts a new criterion with the even share when the sum still adds up', () => {
    const fixture = render([row('a', 33.33), row('b', 33.33)]);
    fixture.componentInstance.add();

    expect(fixture.componentInstance.criteria().map(each => each.weight)).toEqual([
      33.33, 33.33, 33.33,
    ]);
  });

  it('starts a new criterion with what is missing when the even share does not fit', () => {
    const fixture = render([row('a', 60)]);
    fixture.componentInstance.add();

    expect(fixture.componentInstance.criteria().map(each => each.weight)).toEqual([60, 40]);
  });

  it('says how much is missing or over next to the sum', () => {
    expect(text(render([row('a', 60), row('b', 30)]))).toContain('Suma: 90 / 100 · faltan 10');
    expect(text(render([row('a', 60), row('b', 50)]))).toContain('Suma: 110 / 100 · sobran 10');
  });

  it('numbers the rows instead of heading each with an uppercase label', () => {
    const fixture = render([row('a', 50), row('b', 50)]);
    const ranks = [...element(fixture).querySelectorAll('.criterion-rank')].map(each =>
      each.textContent?.trim(),
    );

    expect(ranks).toEqual(['1.', '2.']);
    expect(element(fixture).querySelector('.criterion-row .criterion-row')).toBeNull();
  });

  it('keeps icons only on the buttons without text, each with a tooltip saying what it does', () => {
    const fixture = render([row('a', 100)]);
    fixture.componentRef.setInput('library', true);
    fixture.detectChanges();

    expect(element(fixture).querySelector('.split-evenly generic-icon')).toBeNull();
    const tips = fixture.debugElement
      .queryAll(By.directive(GenericTooltip))
      .map(tip => (tip.componentInstance as GenericTooltip).text());
    const labels = [...element(fixture).querySelectorAll('.criterion-tools button')].map(button =>
      button.getAttribute('aria-label'),
    );
    expect(labels).toHaveLength(2);
    expect(tips).toEqual(labels);
  });

  it('keeps the explanation of the criteria behind an info button beside the heading', () => {
    const fixture = render([row('a', 100)]);
    const hint = element(fixture).querySelector('.criteria-title-row app-help-hint button');

    expect(hint?.getAttribute('aria-label')).toBe('Ayuda: Criterios con peso');
    expect(element(fixture).querySelector('.criteria-title app-help-hint')).toBeNull();
    expect(text(fixture)).not.toContain('Repartí la nota en criterios.');
  });

  it('says the criteria are optional but suggested, since they give the AI more context', () => {
    const fixture = render([row('a', 100)]);

    expect(element(fixture).querySelector('.optional-note')?.textContent).toContain(
      'Los criterios son opcionales, pero te sugerimos agregarlos',
    );
  });

  it('labels the name and weight columns with visible headers above the rows', () => {
    const fixture = render([row('a', 100)]);
    const headers = [...element(fixture).querySelectorAll('.criteria-columns > span')]
      .map(each => each.textContent?.trim())
      .filter(Boolean);

    expect(headers).toEqual(['Criterio', 'Peso']);
    expect(element(render()).querySelector('.criteria-columns')).toBeNull();
  });

  it('keeps one toolbar in the header in both states, so the host actions do not move', () => {
    const empty = render();
    expect(
      element(empty).querySelector('.criteria-header .criteria-actions .add-criterion'),
    ).not.toBeNull();

    const filled = render([row('a', 100)]);
    expect(
      element(filled).querySelector('.criteria-header .criteria-actions .split-evenly'),
    ).not.toBeNull();
    expect(element(filled).querySelector('.criteria-footer .add-criterion')).not.toBeNull();
  });

  it('shows the actions the host projects beside "Agregar criterios" and in the header', () => {
    @Component({
      imports: [OpenAnswerCriteriaEditorComponent],
      template: `
        <app-open-answer-criteria-editor [(criteria)]="rows">
          <button criteriaActions class="from-host" type="button">Host action</button>
        </app-open-answer-criteria-editor>
      `,
    })
    class HostComponent {
      readonly rows = signal<OpenAnswerGradingCriterion[]>([]);
    }
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.criteria-empty .from-host')).not.toBeNull();

    fixture.componentInstance.rows.set([row('a', 100)]);
    fixture.detectChanges();
    expect(el.querySelector('.criteria-header .from-host')).not.toBeNull();
    expect(el.querySelectorAll('.from-host')).toHaveLength(1);
  });

  it('warns when names, descriptions and the general instruction go over 4000', () => {
    const fixture = render([row('a', 100)], 'x'.repeat(4000));

    expect(text(fixture)).toContain('se pasan de 4000 caracteres');
  });

  it('shows a back problem of a criterion on its own row (index from 0)', () => {
    const fixture = render([row('a', 50), row('b', 50)]);
    fixture.componentRef.setInput('errors', {
      'criterion.criteria[1].weight': 'El peso tiene que ser mayor que 0 y hasta 100',
    });
    fixture.detectChanges();

    const rows = element(fixture).querySelectorAll('.criterion-row');
    expect(rows[0].textContent).not.toContain('El peso tiene que ser');
    expect(rows[1].textContent).toContain('El peso tiene que ser mayor que 0 y hasta 100');
  });

  it.each([
    ['name', '.criterion-name', 'Poné un nombre al criterio'],
    ['description', 'generic-textarea', 'Describí el criterio'],
    ['weight', '.criterion-weight', 'El peso admite hasta 2 decimales'],
  ])('reads criterion.criteria[i].%s under its own box', (field, box, message) => {
    const fixture = render([row('a', 50), row('b', 50)]);
    fixture.componentRef.setInput('errors', { [`criterion.criteria[0].${field}`]: message });
    fixture.detectChanges();

    const [first, second] = Array.from(element(fixture).querySelectorAll('.criterion-row'));
    expect(first.querySelector(box)?.textContent).toContain(message);
    expect(second.textContent).not.toContain(message);
  });

  it('shows a problem of the key under the name, which the key comes from', () => {
    const fixture = render([row('a', 50), row('b', 50)]);
    fixture.componentRef.setInput('errors', {
      'criterion.criteria[1].key': 'Hay dos criterios con la misma clave',
    });
    fixture.detectChanges();

    const second = element(fixture).querySelectorAll('.criterion-row')[1];
    expect(second.querySelector('.criterion-name')?.textContent).toContain(
      'Hay dos criterios con la misma clave',
    );
  });

  it('warns about a weight with more than 2 decimals before sending', () => {
    const fixture = render([row('a', 100)]);

    fixture.componentInstance.weigh(0, '33.333');
    fixture.detectChanges();

    expect(element(fixture).querySelector('.criterion-weight')?.textContent).toContain(
      'El peso admite hasta 2 decimales',
    );
  });

  it('chooses the weight of a row from a select with the even shares, and keeps it', () => {
    const fixture = render([row('a', 33.33), row('b', 33.33), row('c', 33.34)]);
    const select = fixture.debugElement.query(By.css('generic-select.criterion-weight'));
    const options = fixture.componentInstance.weightOptions(33.33);

    expect(select).not.toBeNull();
    expect(options).toEqual(
      expect.arrayContaining([expect.objectContaining({ value: '33.33', label: '33,33 %' })]),
    );
    expect(options.find(option => option.value === '0')).toBeUndefined();

    select.triggerEventHandler('valueChange', '25');
    fixture.detectChanges();

    expect(fixture.componentInstance.criteria()[0].weight).toBe(25);
    expect(fixture.componentInstance.criteria()[1].weight).toBe(33.33);
  });

  describe('course library (T-R4)', () => {
    it('appends a criterion from elsewhere with its own key, and stops at 10', () => {
      const fixture = render([row('a', 100)]);
      const editor = fixture.componentInstance;

      expect(
        editor.append({ ...row('claridad', 0), savedCriterionRef: { id: 'sc-1', version: 2 } }),
      ).toBe(true);
      fixture.detectChanges();

      expect(editor.criteria().map(each => each.key)).toEqual(['a', 'claridad']);
      expect(text(fixture)).toContain('De la biblioteca · v2');

      const full = render(Array.from({ length: 10 }, (_, i) => row(`c${i}`, 10)));
      expect(full.componentInstance.append(row('extra', 0))).toBe(false);
      expect(full.componentInstance.criteria()).toHaveLength(10);
    });

    it('offers saving each row only when the library is available, and says which one', () => {
      const fixture = render([
        row('a', 50),
        { ...row('b', 50), savedCriterionRef: { id: 'x', version: 1 } },
      ]);
      expect(element(fixture).querySelector('.save-criterion')).toBeNull();

      fixture.componentRef.setInput('library', true);
      fixture.detectChanges();
      const saved: number[] = [];
      fixture.componentInstance.saveRow.subscribe(index => saved.push(index));
      const buttons = element(fixture).querySelectorAll<HTMLButtonElement>('.save-criterion');

      expect(buttons[0].getAttribute('aria-label')).toBe('Guardar el criterio 1 en la biblioteca');
      expect(buttons[1].getAttribute('aria-label')).toBe(
        'Actualizar el criterio 2 en la biblioteca',
      );
      buttons[1].click();
      expect(saved).toEqual([1]);
    });

    it('shows a bad library reference of a row under its name', () => {
      const fixture = render([row('a', 100)]);
      fixture.componentRef.setInput('errors', {
        'criterion.criteria[0].saved_criterion_ref': 'El criterio de la biblioteca no es válido',
      });
      fixture.detectChanges();

      expect(element(fixture).querySelector('.criterion-name')?.textContent).toContain(
        'El criterio de la biblioteca no es válido',
      );
    });
  });

  it('removes a row with a button named after it', () => {
    const fixture = render([row('a', 50), row('b', 50)]);

    element(fixture)
      .querySelector<HTMLButtonElement>('[aria-label="Quitar el criterio 2"]')
      ?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.criteria().map(each => each.key)).toEqual(['a']);
  });
  describe('penalties', () => {
    const renderPenalties = (
      penalties: OpenAnswerGradingCriterion[] = [],
      otherRows: OpenAnswerGradingCriterion[] = [],
    ): ComponentFixture<OpenAnswerCriteriaEditorComponent> => {
      const fixture = TestBed.createComponent(OpenAnswerCriteriaEditorComponent);
      fixture.componentRef.setInput('kind', 'penalties');
      fixture.componentRef.setInput('criteria', penalties);
      fixture.componentRef.setInput('otherRows', otherRows);
      fixture.detectChanges();
      return fixture;
    };

    it('is optional: "Agregar penalizaciones" starts with one row that takes off 10 %', () => {
      const fixture = renderPenalties();
      const add = element(fixture).querySelector<HTMLButtonElement>('.add-criterion');

      expect(add?.textContent).toContain('Agregar penalizaciones');
      add?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.criteria()).toEqual([
        { key: '', name: '', description: '', weight: 10 },
      ]);
      expect(text(fixture)).toContain('Descuenta hasta 10 % de la pregunta');
    });

    it('says the penalties are optional but suggested, in their own words', () => {
      const fixture = renderPenalties([{ key: '', name: '', description: '', weight: 10 }]);
      const note = element(fixture).querySelector('.optional-note')?.textContent;

      expect(note).toContain('Las penalizaciones son opcionales, pero te sugerimos agregarlas');
      expect(note).not.toContain('Los criterios');
    });

    it('accepts weights under 100 and offers no even split', () => {
      const fixture = renderPenalties([row('a', 30), row('b', 30)]);
      const sum = fixture.debugElement.query(By.css('.criteria-sum'));

      expect((sum.componentInstance as { tone: () => string }).tone()).toBe('danger');

      expect(text(fixture)).toContain('Descuenta hasta 60 % de la pregunta');
      expect(text(fixture)).not.toContain('Las penalizaciones pueden descontar hasta 100');
      expect(element(fixture).querySelector('.split-evenly')).toBeNull();
    });

    it('warns when the penalties take off more than 100', () => {
      const fixture = renderPenalties([row('a', 60), row('b', 50)]);

      expect(text(fixture)).toContain('Descuentan 110 % de la pregunta: sobran 10');
      expect(text(fixture)).toContain('Las penalizaciones pueden descontar hasta 100 en total');
    });

    it('makes a key that repeats neither another penalty nor a criterion', () => {
      const fixture = renderPenalties([row('', 10)], [row('extension', 100)]);

      fixture.componentInstance.rename(0, 'Extensión');

      expect(fixture.componentInstance.criteria()[0].key).toBe('extension_2');
    });

    it('reads criterion.penalties[i] problems of the back on their own row', () => {
      const fixture = renderPenalties([row('a', 10), row('b', 10)]);
      fixture.componentRef.setInput('errors', {
        'criterion.penalties[1].key': 'La clave de la penalización coincide con la de un criterio',
        'criterion.criteria[0].weight': 'No es de esta lista',
      });
      fixture.detectChanges();

      const rows = element(fixture).querySelectorAll('.criterion-row');
      expect(rows[1].querySelector('.criterion-name')?.textContent).toContain(
        'coincide con la de un criterio',
      );
      expect(text(fixture)).not.toContain('No es de esta lista');
    });

    it('warns about a weight out of range with the penalty code', () => {
      const fixture = renderPenalties([row('a', 10)]);

      fixture.componentInstance.weigh(0, '0');
      fixture.detectChanges();

      expect(element(fixture).querySelector('.criterion-weight')?.textContent).toContain(
        'El descuento tiene que ser mayor que 0 y hasta 100',
      );
    });

    it('counts the criteria towards the 4000 characters of the whole text', () => {
      const long = { ...row('c', 100), description: 'x'.repeat(1000) };
      const fixture = renderPenalties(
        [{ ...row('a', 10), description: 'y'.repeat(1000) }],
        [long, long, long],
      );

      expect(text(fixture)).toContain(
        'Entre criterios, penalizaciones e instrucción general se pasan de 4000 caracteres',
      );
    });

    it('shows where a penalty from the library came from', () => {
      const fixture = renderPenalties([
        {
          ...row('a', 10),
          savedPenaltyRef: { id: 'sp-1', version: 2 },
        } as OpenAnswerGradingCriterion,
      ]);
      fixture.componentRef.setInput('library', true);
      fixture.detectChanges();

      expect(text(fixture)).toContain('De la biblioteca · v2');
      expect(
        element(fixture).querySelector(
          '[aria-label="Actualizar la penalización 1 en la biblioteca"]',
        ),
      ).not.toBeNull();
    });
  });
});
