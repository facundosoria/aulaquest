import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { CardErrors } from '../../data-access/cards/card-validation';
import { TestCardPatch } from '../../data-access/cards/cards.store-slice';
import { TestCard } from '../../data-access/cards/test-card.model';
import {
  CardServerErrorField,
  ServerFieldError,
} from '../../data-access/validation/grading-validation.models';
import { provideLangTaggedI18n } from '../../testing/lang-tagged-i18n';
import { TestCardComponent } from './test-card.component';

const CARD: TestCard = {
  uid: 'uid-1',
  typeId: 'methods',
  name: 'Casos base',
  id: 'casos-base',
  idEdited: false,
  points: 30,
  scoring: 'proportional',
  visibility: 'tests',
  className: 'ar.edu.utn.FooTest',
  methods: ['testUno'],
  collapsed: false,
};

describe('TestCardComponent', () => {
  let fixture: ComponentFixture<TestCardComponent>;
  let host: HTMLElement;
  let patches: TestCardPatch[];
  let toggles: number;
  let duplicates: number;
  let deletes: number;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TestCardComponent],
      providers: [provideFakeI18n(spanishSubset('autoGrading', 'grading', 'core.helpHint'))],
    });
    fixture = TestBed.createComponent(TestCardComponent);
    host = fixture.nativeElement as HTMLElement;
    patches = [];
    toggles = 0;
    duplicates = 0;
    deletes = 0;
    fixture.componentInstance.patch.subscribe(patch => patches.push(patch));
    fixture.componentInstance.toggleCollapsed.subscribe(() => toggles++);
    fixture.componentInstance.duplicate.subscribe(() => duplicates++);
    fixture.componentInstance.remove.subscribe(() => deletes++);
  });

  function render(
    options: {
      card?: Partial<TestCard>;
      position?: number;
      total?: number;
      errors?: CardErrors;
      allTouched?: boolean;
    } = {},
  ): void {
    fixture.componentRef.setInput('card', { ...CARD, ...options.card });
    fixture.componentRef.setInput('position', options.position ?? 1);
    fixture.componentRef.setInput('total', options.total ?? 1);
    fixture.componentRef.setInput('typeLabel', 'Métodos específicos');
    fixture.componentRef.setInput('errors', options.errors ?? {});
    fixture.componentRef.setInput('treeStatus', 'manual');
    fixture.componentRef.setInput('classes', []);
    fixture.componentRef.setInput('allTouched', options.allTouched ?? false);
    fixture.detectChanges();
  }

  const button = (testId: string): HTMLButtonElement | null =>
    host.querySelector<HTMLButtonElement>(`[data-testid="${testId}"]`);
  const inputByLabel = (label: string): HTMLInputElement | null => {
    const field = Array.from(host.querySelectorAll('generic-input')).find(
      element => element.querySelector('label')?.textContent?.trim() === label,
    );
    return field?.querySelector('input') ?? null;
  };

  it('says in the header which type of test the card is, open or collapsed', () => {
    render();
    const typeBadge = (): string | undefined =>
      host.querySelector('[data-testid="card-type"]')?.textContent?.trim();
    expect(typeBadge()).toBe('Métodos específicos');

    fixture.componentRef.setInput('card', { ...CARD, collapsed: true });
    fixture.detectChanges();
    expect(typeBadge()).toBe('Métodos específicos');
  });

  it('shows the errors its badge counted once a collapsed card is opened', () => {
    render({ card: { collapsed: true, methods: [] } });
    expect(host.querySelector('.test-card-meta generic-badge')?.textContent?.trim()).toBe(
      '1 error',
    );

    button('toggle')?.click();
    fixture.componentRef.setInput('card', { ...CARD, methods: [], collapsed: false });
    fixture.detectChanges();

    expect(host.textContent).toContain('Elegí al menos un método');
  });

  it('shows the local errors as text under their fields when touched', () => {
    render({
      errors: { name: 'required', points: 'min' },
      allTouched: true,
    });

    expect(host.textContent).toContain('Escribí un nombre.');
    expect(host.textContent).toContain('El peso mínimo es 1 %.');
  });

  it('does not show required errors prematurely on a fresh untouched card and keeps emphasis="none"', () => {
    render({
      card: { name: 'Prueba 1', id: 'prueba-1', points: null, className: '', methods: [] },
      errors: { points: 'required' },
    });

    const cardElement = host.querySelector('generic-card');
    expect(
      cardElement?.getAttribute('emphasis') ?? cardElement?.getAttribute('ng-reflect-emphasis'),
    ).toBe('none');
    expect(host.textContent).not.toContain('Escribí un puntaje.');
    expect(host.textContent).not.toContain('Elegí una clase.');
  });

  it('reveals a required error when the field is blurred', () => {
    render({
      card: { points: null },
      errors: { points: 'required' },
    });
    expect(host.textContent).not.toContain('Indicá el peso.');

    const pointsInput = inputByLabel('Peso (%)');
    pointsInput?.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    fixture.detectChanges();

    expect(host.textContent).toContain('Indicá el peso.');
  });

  it('reveals all required errors when allTouched is true', () => {
    render({
      card: { name: '', id: '', points: null },
      errors: { name: 'required', points: 'required' },
      allTouched: true,
    });

    expect(host.textContent).toContain('Escribí un nombre.');
    expect(host.textContent).toContain('Indicá el peso.');
  });

  it('shows the type not available error', () => {
    render({ errors: { typeId: 'unavailable' } });

    expect(host.textContent).toContain('Tipo no disponible');
  });

  it('does not render move buttons', () => {
    render({ position: 1, total: 3 });
    expect(button('move-up')).toBeNull();
    expect(button('move-down')).toBeNull();
  });

  it('showsTheClassPathOnTheSameLineAsTheNameAndNotInTheMeta', () => {
    render({ card: { collapsed: false, className: 'ar.edu.utn.SumaTest' } });

    const row = host.querySelector('.test-card-title-row');
    expect(row?.querySelector('.card-name')?.textContent?.trim()).toBe('Casos base');
    expect(row?.querySelector('[data-testid="class-name"]')?.textContent?.trim()).toBe('SumaTest');
    expect(host.querySelector('.test-card-meta')).toBeNull();
  });

  it('shows the simple class name and the component after the card name, like "SumaTest · api"', () => {
    render({ card: { className: 'ar.edu.utn.SumaTest' } });
    fixture.componentRef.setInput('treeStatus', 'tree');
    fixture.componentRef.setInput('classes', [
      { name: 'ar.edu.utn.SumaTest', methods: ['testUno'], component: 'api' },
    ]);
    fixture.detectChanges();

    const row = host.querySelector('.test-card-title-row');
    expect(row?.querySelector('[data-testid="class-name"]')?.textContent?.trim()).toBe('SumaTest');
    expect(row?.querySelector('[data-testid="component-name"]')?.textContent?.trim()).toBe('· api');
  });

  it('shows no component after the class name when the class has none', () => {
    render({ card: { className: 'ar.edu.utn.SumaTest' } });

    expect(host.querySelector('[data-testid="component-name"]')).toBeNull();
  });

  it('describes the chosen scoring mode under the select', () => {
    render({ card: { scoring: 'proportional' } });
    const select = (): string => host.querySelector('generic-select')?.textContent ?? '';
    expect(select()).toContain('Suma según las pruebas que pasan.');

    render({ card: { scoring: 'all_or_nothing' } });
    expect(select()).toContain('Suma solo si pasan todos los métodos.');
    expect(select()).not.toContain('Suma según las pruebas que pasan.');
  });

  it('shows "Qué ve el alumno" and its three options in one fieldset row', () => {
    render();

    const fieldset = host.querySelector('fieldset.field-visibility');
    expect(fieldset?.querySelector('legend')?.textContent?.trim()).toBe('Qué ve el alumno');
    const labels = Array.from(fieldset?.querySelectorAll('generic-radio-group label') ?? []).map(
      label => label.textContent?.trim(),
    );
    expect(labels).toEqual(['Todo el detalle', 'Solo si pasó o falló', 'Solo el puntaje']);
  });

  it('keeps the card menu and the toggle working', () => {
    render();

    button('toggle')?.click();
    expect(toggles).toBe(1);
    fixture.componentInstance.onMenuSelect({ id: 'duplicate', label: '' });
    fixture.componentInstance.onMenuSelect({ id: 'remove', label: '' });
    expect([duplicates, deletes]).toEqual([1, 1]);
  });

  it('shows the card number and name in header and error count in badge when collapsed', () => {
    render({
      card: { collapsed: true },
      position: 2,
      total: 3,
      errors: { name: 'required', points: 'min' },
    });

    expect(host.querySelector('.card-num')?.textContent?.trim()).toBe('2');
    expect(host.querySelector('.card-name')?.textContent?.trim()).toBe('Casos base');
    const header = host.querySelector('.test-card-header')?.textContent ?? '';
    expect(header).toContain('Peso 30');
    expect(header).not.toContain('pts');
    expect(header).toContain('2 errores');
    expect(inputByLabel('Nombre')).toBeNull();
  });

  it('labels the field "Peso (%)" and shows the collapsed weight as "Peso 40 %", with no ≈', () => {
    render({ card: { points: 40 } });
    expect(inputByLabel('Peso (%)')).not.toBeNull();
    expect(host.querySelector('[data-testid="points-percentage"]')).toBeNull();
    expect(host.textContent).not.toContain('≈');

    render({ card: { collapsed: true, points: 40 } });
    const header = host.querySelector('.test-card-header')?.textContent ?? '';
    expect(header).toContain('Peso 40 %');
    expect(header).not.toContain('≈');
  });

  it('rounds the collapsed weight to 2 decimals: 33.33333 shows as 33,33 %', () => {
    render({ card: { collapsed: true, points: 33.33333 } });
    expect(host.querySelector('.test-card-header')?.textContent).toContain('Peso 33,33 %');
  });

  it('keeps validity.stepMismatch false when points has 5 decimals', () => {
    render({ card: { points: 33.33333 } });
    const input = inputByLabel('Peso (%)');
    expect(input).not.toBeNull();
    expect(input?.checkValidity()).toBe(true);
    expect(input?.validity.stepMismatch).toBe(false);
  });

  it('reveals the weight errors for a weight above 100 and for more than 5 decimals', () => {
    render({ card: { points: 150 }, errors: { points: 'max' }, allTouched: true });
    expect(host.textContent).toContain('El peso máximo es 100 %.');

    render({ card: { points: 33.333333 }, errors: { points: 'decimals' }, allTouched: true });
    expect(host.textContent).toContain('Usá hasta 5 decimales.');

    render({ card: { points: 0.5 }, errors: { points: 'min' }, allTouched: true });
    expect(host.textContent).toContain('El peso mínimo es 1 %.');
  });

  it('hides the summary line while expanded and keeps the manual notice out of the card', () => {
    render({ card: { collapsed: false, points: 1 } });
    expect(host.querySelector('.test-card-meta')).toBeNull();
    expect(host.querySelector('generic-callout')).toBeNull();
  });

  it('counts the class and method errors too', () => {
    render({ card: { collapsed: true, className: '', methods: [] } });

    expect(host.querySelector('.test-card-header')?.textContent).toContain('2 errores');
  });

  it('emits the typed name and the parsed points', () => {
    render();

    const name = inputByLabel('Nombre');
    const points = inputByLabel('Peso (%)');
    if (!name || !points) {
      throw new Error('fields not rendered');
    }
    name.value = 'Árboles';
    name.dispatchEvent(new Event('input'));
    points.value = '2.5';
    points.dispatchEvent(new Event('input'));
    points.value = '';
    points.dispatchEvent(new Event('input'));

    expect(patches).toEqual([{ name: 'Árboles' }, { points: 2.5 }, { points: null }]);
  });

  function serverError(field: CardServerErrorField, rule: string, params = {}): ServerFieldError {
    return {
      field: `suites[0].${field}`,
      rule,
      params,
      target: { kind: 'card', cardUid: CARD.uid, field },
    };
  }

  it('shows a Sandbox error under its field when the field has no local error', () => {
    fixture.componentRef.setInput('serverErrors', [
      serverError('points', 'NON_POSITIVE', { min: 1 }),
    ]);
    render();

    expect(host.textContent).toContain('Tiene que ser al menos 1.');
  });

  it('shows the local error instead of the Sandbox one on the same field', () => {
    fixture.componentRef.setInput('serverErrors', [
      serverError('points', 'NON_POSITIVE', { min: 1 }),
    ]);
    render({ errors: { points: 'required' }, allTouched: true });

    expect(host.textContent).toContain('Indicá el peso.');
    expect(host.textContent).not.toContain('El puntaje debe ser al menos 1.');
  });

  it('shows an overlap under the class selector, naming the other test', () => {
    fixture.componentRef.setInput('serverErrors', [
      serverError('classes', 'OVERLAP', { otherSuiteIndex: 0 }),
    ]);
    render({ position: 2, total: 2 });

    expect(host.querySelector('app-class-methods-selector')?.textContent).toContain(
      'Se solapa con la prueba 1',
    );
  });

  it('shows the visibility selector on the card value and emits the chosen visibility', () => {
    const chosen: string[] = [];
    fixture.componentInstance.visibilityChange.subscribe(value => chosen.push(value));
    render({ card: { visibility: 'status' } });

    const radios = Array.from(
      host.querySelectorAll<HTMLInputElement>('app-visibility-selector input[type="radio"]'),
    );
    expect(radios.filter(radio => radio.checked).map(radio => radio.value)).toEqual(['status']);
    expect(radios.map(radio => radio.name)).toEqual(Array(3).fill('test-card-uid-1-visibility'));

    radios[2].click();

    expect(chosen).toEqual(['score']);
    expect(patches).toEqual([]);
  });

  it('puts the scoring help beside the scoring field', () => {
    render();

    const triggers = Array.from(
      host.querySelectorAll<HTMLButtonElement>('.test-card-body app-help-hint button'),
    );
    expect(triggers.map(trigger => trigger.getAttribute('aria-label'))).toContain(
      'Ayuda: Modo de puntaje',
    );
    for (const trigger of triggers.filter(trigger => !trigger.closest('legend'))) {
      expect(trigger.closest('label, h1, h2, h3, h4, h5, h6')).toBeNull();
      expect(trigger.closest('app-help-hint')?.classList).toContain('field-help-slot');
    }
    const scoringLabel = Array.from(host.querySelectorAll('generic-select label')).map(label =>
      label.textContent?.trim(),
    );
    expect(scoringLabel).toContain('Modo de puntaje');
  });

  it('puts the visibility help right after "Qué ve el alumno"', () => {
    render();

    const legend = host.querySelector('.field-visibility > legend');
    const trigger = legend?.querySelector<HTMLButtonElement>('app-help-hint button');
    expect(trigger?.getAttribute('aria-label')).toBe('Ayuda: Qué ve el alumno');
    expect(legend?.textContent).toContain('Qué ve el alumno');
  });

  it('lays the fields out in one flat row, with the visibility group named, and the methods below', () => {
    render();

    const fields = host.querySelector('.test-card-fields');
    expect(fields).not.toBeNull();
    expect(
      fields?.querySelectorAll('.field-name, .field-class, .field-weight, .field-scoring').length,
    ).toBe(4);
    // No boxed groups around the fields: the visibility keeps its named group, and the shared
    // radio group inside it keeps its own legend, as before.
    const visibility = fields?.querySelector('fieldset.field-visibility');
    expect(visibility?.querySelector(':scope > legend')?.textContent?.trim()).toBeTruthy();
    expect(fields?.querySelectorAll('fieldset').length).toBe(2);

    const methodsBlock = host.querySelector('.methods-block');
    expect(methodsBlock).not.toBeNull();
    expect(methodsBlock?.querySelector('app-class-methods-selector')).not.toBeNull();
  });

  it('shows the chosen visibility in meta summary on a collapsed card', () => {
    render({ card: { collapsed: true, visibility: 'score' } });
    expect(host.querySelector('[data-testid="visibility-summary"]')?.textContent?.trim()).toBe(
      'Solo el puntaje',
    );

    render({ card: { collapsed: true, visibility: 'status' } });
    expect(host.querySelector('[data-testid="visibility-summary"]')?.textContent?.trim()).toBe(
      'Solo si pasó o falló',
    );

    render({ card: { collapsed: true, visibility: 'tests' } });
    expect(host.querySelector('[data-testid="visibility-summary"]')?.textContent?.trim()).toBe(
      'Todo el detalle',
    );

    render({ card: { collapsed: false, visibility: 'score' } });
    expect(host.querySelector('[data-testid="visibility-summary"]')).toBeNull();
  });

  it('shows the card-level Sandbox errors with their path', () => {
    fixture.componentRef.setInput('serverErrors', [
      { ...serverError('card', 'UNKNOWN_KEY'), field: 'suites[0].weight' },
    ]);
    render();

    const cardErrors = host.querySelector('[data-testid="card-server-errors"]');
    expect(cardErrors?.textContent).toContain('suites[0].weight');
    expect(cardErrors?.textContent).toContain('El Sandbox no reconoce esta clave.');
  });

  it('counts the Sandbox errors in the collapsed header, once per shown error', () => {
    fixture.componentRef.setInput('serverErrors', [
      serverError('points', 'NON_POSITIVE', { min: 1 }),
      serverError('card', 'UNKNOWN_KEY'),
      serverError('name', 'REQUIRED'),
    ]);
    render({ card: { collapsed: true }, errors: { name: 'required' } });

    expect(host.querySelector('.test-card-header')?.textContent).toContain('3 errores');
  });

  it('emits toggleCollapsed when the chevron toggle button is clicked', () => {
    render({ card: { collapsed: false } });
    const toggleBtn = button('toggle');
    expect(toggleBtn?.getAttribute('aria-expanded')).toBe('true');

    toggleBtn?.click();
    expect(toggles).toBe(1);
  });

  it('toggles once when the header text is clicked, and never twice from its own buttons', () => {
    render({ card: { collapsed: false } });
    const header = host.querySelector<HTMLElement>('.test-card-header')!;

    header.querySelector<HTMLElement>('.test-card-title-row')?.click();
    expect(toggles).toBe(1);

    button('toggle')?.click();
    expect(toggles).toBe(2);

    header.querySelector<HTMLElement>('.test-card-actions button')?.click();
    expect(toggles).toBe(2);
  });

  it('configures menu with duplicate and delete, disabling duplicate when 100 tests', () => {
    render({ total: 5 });
    const items = fixture.componentInstance.menuItems();
    expect(items.map(item => item.id)).toEqual(['duplicate', 'remove']);
    expect(items[0].disabled).toBe(false);
    expect(items[1].danger).toBe(true);

    render({ total: 100 });
    const fullItems = fixture.componentInstance.menuItems();
    expect(fullItems[0].disabled).toBe(true);
    expect(fullItems[0].label).toContain('100');
  });

  it('shows the weight with its bar in the header of an open test, and not when collapsed', () => {
    render();
    expect(host.querySelector('[data-testid="card-weight"]')?.textContent).toContain('30');
    expect(host.querySelector('.test-card-weight-bar')).not.toBeNull();

    render({ card: { collapsed: true } });
    expect(host.querySelector('[data-testid="card-weight"]')).toBeNull();
    expect(host.querySelector('.test-card-weight-bar')).toBeNull();
  });
});

describe('TestCardComponent when the language changes', () => {
  it('rewrites every text it builds in the new language', async () => {
    TestBed.configureTestingModule({
      imports: [TestCardComponent],
      providers: [provideLangTaggedI18n()],
    });
    const fixture = TestBed.createComponent(TestCardComponent);
    fixture.componentRef.setInput('card', { ...CARD, points: null });
    fixture.componentRef.setInput('errors', { points: 'required', typeId: 'unavailable' });
    fixture.componentRef.setInput('allTouched', true);
    fixture.detectChanges();

    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    const card = fixture.componentInstance;
    const texts = [
      card.header(),
      card.typeText(),
      card.pointsText(),
      card.errorCountText(),
      card.pointsError(),
      ...card.scoringOptions().map(option => option.label),
      ...card.menuItems().map(item => item.label),
    ];
    expect(texts.filter(text => !text.startsWith('[en] '))).toEqual([]);
    const title = (fixture.nativeElement as HTMLElement).querySelector('generic-title');
    expect(title?.textContent?.trim()).toContain('Casos base');
  });
});
