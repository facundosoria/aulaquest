import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signalStore } from '@ngrx/signals';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { GradingProfile } from '../../data-access/auto-grading.models';
import { TEST_CARD_UID_FACTORY, withTestCards } from '../../data-access/cards/cards.store-slice';
import { VisibilitySelectorComponent } from './visibility-selector.component';

const CardsStore = signalStore(withTestCards(signal<GradingProfile | null>(null).asReadonly()));

/** Wires two selectors to the cards slice the way the cards section does. */
@Component({
  standalone: true,
  imports: [VisibilitySelectorComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [
    CardsStore,
    {
      provide: TEST_CARD_UID_FACTORY,
      useFactory: (): (() => string) => {
        let next = 0;
        return (): string => `uid-${++next}`;
      },
    },
  ],
  template: `
    @for (card of store.cards(); track card.uid; let index = $index) {
      <app-visibility-selector
        [attr.data-testid]="'selector-' + index"
        [cardUid]="card.uid"
        [value]="card.visibility"
        [error]="index === 0 ? error() : ''"
        (valueChange)="store.setVisibility(card.uid, $event)"
      />
    }
  `,
})
class HostComponent {
  readonly store = inject(CardsStore);
  readonly error = signal('');
  readonly card = computed(() => this.store.cards()[0]);

  constructor() {
    this.store.addCard('class', 'Prueba 1');
    this.store.addCard('class', 'Prueba 2');
  }
}

describe('VisibilitySelectorComponent', () => {
  let fixture: ComponentFixture<HostComponent>;
  let host: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [provideFakeI18n(spanishSubset('grading', 'autoGrading', 'core.helpHint'))],
    });
    fixture = TestBed.createComponent(HostComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  const selector = (index = 0): HTMLElement => {
    const found = host.querySelector<HTMLElement>(`[data-testid="selector-${index}"]`);
    if (!found) {
      throw new Error(`selector ${index} not rendered`);
    }
    return found;
  };
  const radios = (index = 0): HTMLInputElement[] =>
    Array.from(selector(index).querySelectorAll<HTMLInputElement>('input[type="radio"]'));
  const optionTexts = (): string[][] =>
    Array.from(selector().querySelectorAll('label')).map(label =>
      Array.from(label.querySelectorAll('.tpi-check-text > span')).map(
        span => span.textContent?.trim() ?? '',
      ),
    );
  const radio = (value: string): HTMLInputElement => {
    const found = radios().find(input => input.value === value);
    if (!found) {
      throw new Error(`radio ${value} not rendered`);
    }
    return found;
  };
  const choose = (value: string): void => {
    radio(value).click();
    fixture.detectChanges();
  };

  it('labels the group "El alumno ve" and starts on "Todo el detalle"', () => {
    expect(selector().querySelector('fieldset legend')?.textContent?.trim()).toBe('El alumno ve');
    expect(radios().map(input => input.value)).toEqual(['tests', 'status', 'score']);
    expect(fixture.componentInstance.card().visibility).toBe('tests');
    expect(
      radios()
        .filter(input => input.checked)
        .map(input => input.value),
    ).toEqual(['tests']);
  });

  it('shows each option with its label only; the help explains them', () => {
    expect(optionTexts()).toEqual([
      ['Todo el detalle'],
      ['Solo si pasó o falló'],
      ['Solo el puntaje'],
    ]);
  });

  it('leaves the help to the card that titles the group', () => {
    expect(selector().querySelector('app-help-hint')).toBeNull();
    expect(selector().querySelector('fieldset legend')?.textContent?.trim()).toBe('El alumno ve');
  });

  it('updates the store with each chosen option', () => {
    choose('status');
    expect(fixture.componentInstance.card().visibility).toBe('status');
    expect(radio('status').checked).toBe(true);

    choose('score');
    expect(fixture.componentInstance.card().visibility).toBe('score');

    choose('tests');
    expect(fixture.componentInstance.card().visibility).toBe('tests');
    expect(fixture.componentInstance.store.cards()[1].visibility).toBe('tests');
  });

  it('gives each card its own radio group', () => {
    const first = radios(0).map(input => input.name);
    const second = radios(1).map(input => input.name);

    expect(new Set(first).size).toBe(1);
    expect(new Set(second).size).toBe(1);
    expect(first[0]).not.toBe(second[0]);

    choose('score');
    expect(
      radios(1)
        .filter(input => input.checked)
        .map(input => input.value),
    ).toEqual(['tests']);
  });

  it('shows the server error under the control and marks the radios invalid', () => {
    expect(radios().some(input => input.hasAttribute('aria-invalid'))).toBe(false);

    fixture.componentInstance.error.set('Visibilidad no válida. Opciones: tests, status, score.');
    fixture.detectChanges();

    const error = selector().querySelector('fieldset .tpi-err');
    expect(error?.textContent?.trim()).toBe(
      'Visibilidad no válida. Opciones: tests, status, score.',
    );
    for (const input of radios()) {
      expect(input.getAttribute('aria-invalid')).toBe('true');
      expect(input.getAttribute('aria-describedby')).toBe(error?.id);
    }
    expect(radios(1).some(input => input.hasAttribute('aria-invalid'))).toBe(false);
  });
});
