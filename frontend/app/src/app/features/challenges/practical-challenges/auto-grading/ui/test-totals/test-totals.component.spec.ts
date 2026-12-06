import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { GenericTooltip } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { TestCard } from '../../data-access/cards/test-card.model';
import {
  GradingValidationErrorKind,
  ServerFieldError,
} from '../../data-access/validation/grading-validation.models';
import { GradingValidationStatus } from '../../data-access/validation/grading-validation.store-slice';
import { provideLangTaggedI18n } from '../../testing/lang-tagged-i18n';

import { TestTotalsComponent } from './test-totals.component';

const card = (
  number: number,
  points: number | null,
  methods: readonly string[] = ['testOne'],
): TestCard => ({
  uid: `uid-${number}`,
  id: `suite-${number}`,
  idEdited: false,
  name: `Suite ${number}`,
  points,
  typeId: 'methods',
  scoring: 'proportional',
  className: `Suite${number}Test`,
  methods,
  visibility: 'tests',
  collapsed: false,
});

describe('TestTotalsComponent', () => {
  let fixture: ComponentFixture<TestTotalsComponent>;
  let host: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TestTotalsComponent],
      providers: [provideFakeI18n(spanishSubset('autoGrading', 'grading'))],
    });
    fixture = TestBed.createComponent(TestTotalsComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  function render(cards: TestCard[]): void {
    fixture.componentRef.setInput('cards', cards);
    fixture.detectChanges();
  }

  const counts = (): string =>
    host.querySelector('[data-testid="totals-counts"]')?.textContent?.trim() ?? '';
  const summary = (): string =>
    host.querySelector('[data-testid="totals-summary"]')?.textContent?.trim() ?? '';
  const splitButton = (): HTMLButtonElement | null =>
    host.querySelector<HTMLButtonElement>('[data-testid="split-evenly"] button');

  it('says the total weight as a percentage in one short line', () => {
    render([card(1, 50, ['a', 'b']), card(2, 40)]);
    expect(counts()).toBe('2 pruebas · 3 métodos');
    expect(summary()).toBe('Peso total: 90 %');

    render([card(1, 60), card(2, 40)]);
    expect(summary()).toBe('Peso total: 100 %');

    render([card(1, null), card(2, NaN)]);
    expect(summary()).toBe('Peso total: 0 %');
  });

  it('shows the total of an equal split of 99.99999 as 100 %', () => {
    render([card(1, 33.33333), card(2, 33.33333), card(3, 33.33333)]);
    expect(summary()).toBe('Peso total: 100 %');
  });

  const sumError = (): string =>
    host.querySelector('[data-testid="weights-sum-error"]')?.textContent?.trim() ?? '';

  it('says how much is over when the weights add up to more than 100 (51 + 50)', () => {
    render([card(1, 51), card(2, 50)]);
    expect(sumError()).toBe(
      'Los pesos suman 101 %: sobra 1 %. Corregilos o usá «Repartir en partes iguales».',
    );
  });

  it('says how much is missing when the weights add up to less than 100', () => {
    render([card(1, 60), card(2, 35)]);
    expect(sumError()).toBe(
      'Los pesos suman 95 %: faltan 5 %. Corregilos o usá «Repartir en partes iguales».',
    );
  });

  it('shows no sum error when they add up to 100, to 99.99, or there are no tests', () => {
    render([card(1, 51), card(2, 49)]);
    expect(sumError()).toBe('');
    render([card(1, 33.33), card(2, 33.33), card(3, 33.33)]);
    expect(sumError()).toBe('');
    render([card(1, 33.33333), card(2, 33.33333), card(3, 33.33333)]);
    expect(sumError()).toBe('');
    render([]);
    expect(sumError()).toBe('');
  });

  it('does not say the Sandbox found no errors while the weights do not add up to 100', () => {
    fixture.componentRef.setInput('validationStatus', 'valid');
    render([card(1, 51), card(2, 50)]);
    expect(host.querySelector('[data-testid="totals-overlaps"]')?.textContent).not.toContain(
      'sin errores',
    );
  });

  it('uses the singular for one test and one method, and marks the maximum of 100 tests', () => {
    render([card(1, 100)]);
    expect(counts()).toBe('1 prueba · 1 método');

    render(Array.from({ length: 100 }, (_, index) => card(index, 1)));
    expect(counts()).toBe('100 pruebas (máximo) · 100 métodos');
  });

  it('projects the actions next to the split button', () => {
    @Component({
      imports: [TestTotalsComponent],
      template:
        '<app-test-totals [cards]="[]"><button actions data-testid="projected">Agregar</button></app-test-totals>',
    })
    class HostComponent {}
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [provideFakeI18n(spanishSubset('autoGrading', 'grading'))],
    });
    const hostFixture = TestBed.createComponent(HostComponent);
    hostFixture.detectChanges();

    const element = hostFixture.nativeElement as HTMLElement;
    expect(element.querySelector('.test-totals-split [data-testid="projected"]')).not.toBeNull();
    expect(element.querySelector('.test-totals-split [data-testid="split-evenly"]')).not.toBeNull();
  });

  it('says the counts, the weights and the Sandbox status in one subtitle line', () => {
    fixture.componentRef.setInput('validationStatus', 'valid');
    render([card(1, 50, ['a', 'b']), card(2, 50)]);

    const subtitle = host.querySelector('[data-testid="totals-subtitle"]');
    expect(subtitle).not.toBeNull();
    expect(subtitle?.querySelector('[data-testid="totals-counts"]')?.textContent?.trim()).toBe(
      '2 pruebas · 3 métodos',
    );
    expect(subtitle?.querySelector('[data-testid="totals-summary"]')?.textContent?.trim()).toBe(
      'Peso total: 100 %',
    );
    expect(subtitle?.querySelector('[data-testid="totals-overlaps"]')?.textContent?.trim()).toBe(
      'Sandbox: sin errores',
    );
  });

  it('projects the heading above the subtitle, on the left of the actions', () => {
    @Component({
      imports: [TestTotalsComponent],
      template:
        '<app-test-totals [cards]="[]"><h2 heading data-testid="heading">Pruebas</h2></app-test-totals>',
    })
    class HostComponent {}
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [provideFakeI18n(spanishSubset('autoGrading', 'grading'))],
    });
    const hostFixture = TestBed.createComponent(HostComponent);
    hostFixture.detectChanges();

    const element = hostFixture.nativeElement as HTMLElement;
    const heading = element.querySelector('.test-totals-title [data-testid="heading"]');
    const subtitle = element.querySelector('.test-totals-title [data-testid="totals-subtitle"]');
    expect(heading).not.toBeNull();
    expect(subtitle).not.toBeNull();
    expect(
      heading!.compareDocumentPosition(subtitle!) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it('renders split points as a secondary action', () => {
    render([card(1, 50), card(2, 50)]);
    const splitBtn = host.querySelector('[data-testid="split-evenly"]');
    expect(
      splitBtn?.getAttribute('ng-reflect-variant') ?? splitBtn?.getAttribute('variant'),
    ).toMatch(/secondary/);
  });

  it('shows a limit callout and no 100-based wording when there are more than 100 tests', () => {
    render(Array.from({ length: 101 }, (_, index) => card(index, 1)));

    expect(host.textContent).toContain('Hay más de 100 pruebas');
  });

  /** The tooltip that wraps the split button (the weights line has its own). */
  function splitTooltip(): GenericTooltip {
    return fixture.debugElement
      .queryAll(By.directive(GenericTooltip))
      .find(item =>
        (item.nativeElement as HTMLElement).querySelector('[data-testid="split-evenly"]'),
      )!
      .injector.get(GenericTooltip);
  }

  it('says in a tooltip that the weights are percentages that add up to 100, so the line stays short', () => {
    render([card(1, 60), card(2, 40)]);

    const summary = host.querySelector('[data-testid="totals-summary"]');
    expect(summary?.textContent?.trim()).toBe('Peso total: 100 %');
    const tooltip = fixture.debugElement
      .queryAll(By.directive(GenericTooltip))
      .find(item => (item.nativeElement as HTMLElement).contains(summary))!
      .injector.get(GenericTooltip);
    expect(tooltip.text()).toBe(
      'Cada peso es el porcentaje de la nota que vale la prueba, y entre todos tienen que sumar 100 %.',
    );
    expect(tooltip.disabled()).toBe(false);
  });

  it('disables the split button with 0 cards and says why', () => {
    render([]);

    expect(splitButton()?.disabled).toBe(true);
    expect(fixture.componentInstance.splitDisabledReason()).toContain(
      'Agregá al menos una prueba para repartir los pesos.',
    );
    expect(host.querySelector('generic-tooltip button[disabled]')).not.toBeNull();
  });

  it('disables the split button with 101 cards and says why', () => {
    render(Array.from({ length: 101 }, (_, index) => card(index, null)));

    expect(splitButton()?.disabled).toBe(true);
    expect(fixture.componentInstance.splitDisabledReason()).toContain('Máximo 100 pruebas');
  });

  it('keeps the tooltip disabled while the split is possible, so it never shows an empty bubble', () => {
    render([card(1, 10), card(2, null)]);

    const tooltip = splitTooltip();
    expect(fixture.componentInstance.splitDisabledReason()).toBe('');
    expect(tooltip.disabled()).toBe(true);
  });

  it('enables the tooltip with the reason when the split is not possible', () => {
    render([]);

    const tooltip = splitTooltip();
    expect(tooltip.disabled()).toBe(false);
    expect(tooltip.text()).toContain('Agregá al menos una prueba');
  });

  it('emits the even split when the button is pressed', () => {
    const emitted: number[][] = [];
    fixture.componentInstance.split.subscribe(points => emitted.push(points));
    render([card(1, 10), card(2, null), card(3, 90)]);

    splitButton()?.click();

    expect(splitButton()?.disabled).toBe(false);
    expect(emitted).toEqual([[33.33333, 33.33333, 33.33333]]);
  });

  it('shows a text error when the methods exceed the Sandbox cap', () => {
    const methods = Array.from({ length: 100 }, (_, index) => `m${index}`);
    render(Array.from({ length: 6 }, (_, index) => card(index, 10, methods)));

    expect(host.textContent).toContain('Hay más de 500 métodos en total.');
  });

  const sandbox = (): string =>
    host.querySelector('[data-testid="totals-overlaps"]')?.textContent?.trim() ?? '';

  function renderValidation(options: {
    status: GradingValidationStatus;
    errorKind?: GradingValidationErrorKind | null;
    serverErrors?: ServerFieldError[];
    overlapCount?: number;
    errorCardCount?: number;
    localErrorCount?: number;
    cards?: TestCard[];
  }): void {
    fixture.componentRef.setInput('cards', options.cards ?? [card(1, 100)]);
    fixture.componentRef.setInput('validationStatus', options.status);
    fixture.componentRef.setInput('validationErrorKind', options.errorKind ?? null);
    fixture.componentRef.setInput('serverErrors', options.serverErrors ?? []);
    fixture.componentRef.setInput('overlapCount', options.overlapCount ?? 0);
    fixture.componentRef.setInput('errorCardCount', options.errorCardCount ?? 0);
    fixture.componentRef.setInput('localErrorCount', options.localErrorCount ?? 0);
    fixture.detectChanges();
  }

  it('says nothing about the Sandbox until it has answered, or while there are no tests', () => {
    renderValidation({ status: 'idle' });
    expect(sandbox()).toBe('');

    renderValidation({ status: 'valid', cards: [] });
    expect(sandbox()).toBe('');
  });

  it('says the Sandbox is validating', () => {
    renderValidation({ status: 'validating' });

    expect(sandbox()).toBe('Sandbox: validando…');
  });

  it('says the Sandbox found no errors when the configuration is valid', () => {
    renderValidation({ status: 'valid' });

    expect(sandbox()).toBe('Sandbox: sin errores');
  });

  it('does not say the Sandbox found no errors while a test fails the local validation', () => {
    renderValidation({ status: 'valid', localErrorCount: 1 });

    expect(sandbox()).not.toBe('Sandbox: sin errores');
    expect(sandbox()).toContain('Corregí las pruebas marcadas');
  });

  it('counts the tests with errors, with the singular, and the overlaps when there are some', () => {
    renderValidation({ status: 'invalid', errorCardCount: 1 });
    expect(sandbox()).toBe('Sandbox: 1 prueba con errores');

    renderValidation({ status: 'invalid', errorCardCount: 2, overlapCount: 2 });
    expect(sandbox()).toBe('Sandbox: 2 pruebas con errores · tests repetidos entre pruebas: 2');
  });

  it('has no validate button and no second line repeating the Sandbox result', () => {
    renderValidation({ status: 'invalid', errorCardCount: 3 });

    expect(host.querySelector('[data-testid="validate"]')).toBeNull();
    expect(host.querySelector('[data-testid="validation-status"]')).toBeNull();
  });

  it('filters out POINTS_SUM error under totals-server-errors only when local weightsError is present', () => {
    renderValidation({
      status: 'invalid',
      errorCardCount: 1,
      cards: [card(1, 60), card(2, 35)], // local weightsError is missing 5 %
      serverErrors: [
        {
          field: 'suites',
          rule: 'POINTS_SUM',
          params: { expected: 100, actual: 95 },
          target: { kind: 'totals' },
        },
      ],
    });

    const errors = host.querySelector('[data-testid="totals-server-errors"]');
    expect(errors?.textContent?.trim()).toBe('');

    // When local weightsError is null, POINTS_SUM is kept as defense in depth
    renderValidation({
      status: 'invalid',
      errorCardCount: 1,
      cards: [card(1, 100)],
      serverErrors: [
        {
          field: 'suites',
          rule: 'POINTS_SUM',
          params: { expected: 100, actual: 99.98 },
          target: { kind: 'totals' },
        },
      ],
    });

    expect(host.querySelector('[data-testid="totals-server-errors"]')?.textContent).toContain(
      'Los puntos suman 99.98 y tienen que sumar 100.',
    );
  });

  it('says to add at least one test when the Sandbox reports suites as REQUIRED', () => {
    renderValidation({
      status: 'invalid',
      cards: [],
      serverErrors: [{ field: 'suites', rule: 'REQUIRED', params: {}, target: { kind: 'totals' } }],
    });

    const text = host.querySelector('[data-testid="totals-server-errors"]')?.textContent ?? '';
    expect(text).toContain('Agregá al menos una prueba.');
    expect(text).not.toContain('Este campo es obligatorio.');
  });

  it('keeps the generic REQUIRED text for any other field under the totals', () => {
    renderValidation({
      status: 'invalid',
      errorCardCount: 1,
      serverErrors: [
        { field: 'suites[0].name', rule: 'REQUIRED', params: {}, target: { kind: 'totals' } },
      ],
    });

    expect(host.querySelector('[data-testid="totals-server-errors"]')?.textContent).toContain(
      'Este campo es obligatorio.',
    );
  });

  it.each([
    [
      'badRequest',
      'El Sandbox no pudo leer la configuración. Revisá el archivo tests/grading.yml.',
    ],
    ['forbidden', 'No tenés permiso para validar esta configuración en el Sandbox.'],
    [
      'unavailable',
      'No pudimos comprobar la configuración con el Sandbox. Se vuelve a intentar con el próximo cambio.',
    ],
  ] as const)('explains a %s failure of the automatic validation in text', (errorKind, text) => {
    renderValidation({ status: 'error', errorKind });

    expect(host.querySelector('[data-testid="validation-error"]')?.textContent).toContain(text);
  });

  describe('weights that do not add up to 100', () => {
    it('shows the sum error and only offers the even split, with no "adjust" action', () => {
      render([card(1, 3), card(2, 2), card(3, 1)]);

      expect(sumError()).toBe(
        'Los pesos suman 6 %: faltan 94 %. Corregilos o usá «Repartir en partes iguales».',
      );
      expect(host.querySelector('[data-testid="adjust-weights"]')).toBeNull();
      expect(host.textContent).not.toContain('Ajustar a 100');
      expect(splitButton()?.textContent?.trim()).toBe('Repartir en partes iguales');
    });
  });

  it('shows the counts as badges and colours the weight and the Sandbox by their state', () => {
    fixture.componentRef.setInput('validationStatus', 'valid');
    render([card(1, 50, ['a', 'b']), card(2, 50)]);
    const badges = Array.from(host.querySelectorAll('generic-badge')).map(badge =>
      badge.textContent?.trim(),
    );
    expect(badges).toContain('2 pruebas');
    expect(badges).toContain('3 métodos');
    expect(fixture.componentInstance.sandboxTone()).toBe('success');

    render([card(1, 50), card(2, 40)]);
    expect(fixture.componentInstance.weightsError()).not.toBeNull();
    expect(fixture.componentInstance.sandboxTone()).toBe('danger');

    fixture.componentRef.setInput('validationStatus', 'validating');
    fixture.detectChanges();
    expect(fixture.componentInstance.sandboxTone()).toBe('neutral');
  });
});

describe('TestTotalsComponent when the language changes', () => {
  it('rewrites the summary and the split reason in the new language', async () => {
    TestBed.configureTestingModule({
      imports: [TestTotalsComponent],
      providers: [provideLangTaggedI18n()],
    });
    const fixture = TestBed.createComponent(TestTotalsComponent);
    fixture.detectChanges();

    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    const totals = fixture.componentInstance;
    expect(totals.splitDisabledReason()).toMatch(/^\[en\] /);
    const counts = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="totals-counts"]',
    );
    expect(counts?.textContent).toContain('[en] ');
  });
});
