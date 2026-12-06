import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  CHALLENGE_SETTINGS_DEFAULTS,
  ChallengeSettings,
  EMPTY_SETTINGS_CONTEXT,
  SettingsContext,
} from '../../types/challenge-settings';
import { ChallengeSettingsFormComponent } from './challenge-settings-form.component';
import { provideFakeAuthoringParameters } from '../../data-access/authoring-parameters.testing';

const settings = (overrides: Partial<ChallengeSettings> = {}): ChallengeSettings => ({
  ...CHALLENGE_SETTINGS_DEFAULTS,
  ...overrides,
});

describe('ChallengeSettingsFormComponent', () => {
  let fixture: ComponentFixture<ChallengeSettingsFormComponent>;
  let component: ChallengeSettingsFormComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChallengeSettingsFormComponent],
      providers: [provideFakeAuthoringParameters(), provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ChallengeSettingsFormComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('settings', settings());
  });

  describe('a stored AFTER_CLOSE', () => {
    const notice = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('[data-results-visibility-retired]');

    it('warns that saving will show the results as soon as they are corrected', () => {
      fixture.componentRef.setInput('settings', settings({ resultsVisibility: 'AFTER_CLOSE' }));
      fixture.detectChanges();
      expect(notice()?.textContent).toContain(
        'Este desafío oculta los resultados hasta la fecha límite',
      );
    });

    it('says nothing for a challenge that already shows them on correction', () => {
      fixture.detectChanges();
      expect(notice()).toBeNull();
    });
  });

  it('lets an existing theoretical challenge change when its correction shows, not a practical', () => {
    const field = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector(
        '[data-settings-field="correctionRelease"]',
      );
    fixture.componentRef.setInput('type', 'PRACTICAL');
    fixture.detectChanges();
    expect(field()).toBeNull();

    fixture.componentRef.setInput('type', 'THEORETICAL');
    fixture.detectChanges();
    expect(field()?.textContent).toContain('Cuándo ve las respuestas correctas');

    component.setCorrectionRelease('AFTER_NODE_CLOSE');
    expect(component.settings().correctionRelease).toBe('AFTER_NODE_CLOSE');
  });

  it('drops item options when items are disabled', () => {
    fixture.componentRef.setInput(
      'settings',
      settings({ allowedItemEffects: ['SHIELD'], maxItemsPerAttempt: 2 }),
    );

    component.setBoolean('itemsAllowed', false);

    expect(component.settings().allowedItemEffects).toEqual([]);
    expect(component.settings().maxItemsPerAttempt).toBeNull();
  });

  it('allows every effect when items are turned on', () => {
    component.setBoolean('itemsAllowed', true);

    expect(component.settings().itemsAllowed).toBe(true);
    expect(component.settings().allowedItemEffects).toEqual(['SHIELD', 'BOOST_XP', 'BOOST_COINS']);
    expect(component.hasErrors()).toBe(false);
  });

  it('refuses items without any effect and says so on the items switch', async () => {
    fixture.componentRef.setInput(
      'settings',
      settings({ itemsAllowed: true, allowedItemEffects: [] }),
    );
    await fixture.whenStable();

    const message =
      'Los items necesitan al menos un efecto permitido. Desactivá y volvé a activar el uso de items para permitir todos los efectos.';
    expect(component.hasErrors()).toBe(true);
    expect(component.itemsError()).toBe(message);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.settings-checkbox')?.textContent,
    ).toContain(message);
  });

  it('shows the engine refusal of the items on their switch without blocking the form', () => {
    fixture.componentRef.setInput(
      'settings',
      settings({ itemsAllowed: true, allowedItemEffects: ['SHIELD'] }),
    );
    fixture.componentRef.setInput('refusedFields', ['itemsAllowed']);

    expect(component.itemsError()).toBe(
      'El servidor no aceptó el uso de items sin efectos permitidos. Desactivá y volvé a activar el uso de items para permitir todos los efectos.',
    );
    expect(component.hasErrors()).toBe(false);

    fixture.componentRef.setInput('refusedFields', ['maxScore']);
    expect(component.itemsError()).toBe('');
  });

  it('keeps an emptied optional integer as null', () => {
    component.setInteger('timeLimitMinutes', '');

    expect(component.settings().timeLimitMinutes).toBeNull();
  });

  it('accepts the default settings as valid', () => {
    expect(component.hasErrors()).toBe(false);
  });

  it('disables onTimeLimit and applies control-disabled when timeLimitMinutes has no value', async () => {
    fixture.componentRef.setInput('settings', settings({ timeLimitMinutes: null }));
    await fixture.whenStable();

    expect(component.isTimeLimitDisabled()).toBe(true);

    const root = fixture.nativeElement as HTMLElement;
    const onTimeLimitSelect = Array.from(root.querySelectorAll('generic-select')).find(el =>
      el.textContent?.includes('Al vencer el tiempo'),
    );
    expect(onTimeLimitSelect).not.toBeNull();
    expect(onTimeLimitSelect?.classList.contains('control-disabled')).toBe(true);
    const nativeSelect = onTimeLimitSelect?.querySelector('select');
    expect(nativeSelect?.disabled).toBe(true);

    component.setTimeLimitAction('CLOSE');
    expect(component.settings().onTimeLimit).toBeNull();
  });

  it('enables onTimeLimit when timeLimitMinutes has a valid value', async () => {
    fixture.componentRef.setInput(
      'settings',
      settings({ timeLimitMinutes: 60, onTimeLimit: 'SUBMIT' }),
    );
    await fixture.whenStable();

    expect(component.isTimeLimitDisabled()).toBe(false);

    const root = fixture.nativeElement as HTMLElement;
    const onTimeLimitSelect = Array.from(root.querySelectorAll('generic-select')).find(el =>
      el.textContent?.includes('Al vencer el tiempo'),
    );
    expect(onTimeLimitSelect?.classList.contains('control-disabled')).toBe(false);
    const nativeSelect = onTimeLimitSelect?.querySelector('select');
    expect(nativeSelect?.disabled).toBe(false);

    component.setTimeLimitAction('CLOSE');
    expect(component.settings().onTimeLimit).toBe('CLOSE');
  });

  it('rejects values outside the ranges the engine validates', () => {
    component.setInteger('timeLimitMinutes', '0');

    expect(component.errorFor('timeLimitMinutes')).not.toBe('');
    expect(component.hasErrors()).toBe(true);
  });

  it('offers only the settings the professor can still choose', async () => {
    await fixture.whenStable();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('Quién corrige');
    expect(text).toContain('Redondeo del puntaje');
    expect(text).not.toContain('Escudo');
    for (const removed of [
      'Espera entre intentos',
      'Entregas tardías',
      'Penalización por entrega tardía',
      'Escala de puntaje',
      'Intento que cuenta',
      'Penalización por reintento',
      'El umbral aprueba con igualdad',
      'PAR-04',
      'PAR-05',
      'items por intento',
      'Uso de IA',
      'Restablecer valores estándar',
    ]) {
      expect(text).not.toContain(removed);
    }
    expect((fixture.nativeElement as HTMLElement).querySelector('details')).toBeNull();
  });

  it('shows the items switch without the list of effects', async () => {
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.textContent).toContain('Permitir uso de items');
    expect(root.textContent).not.toContain('Permitir items del inventario');
    expect(root.querySelector('fieldset')).toBeNull();
    expect(root.textContent).not.toContain('Efectos permitidos');
  });

  it('toggles the items switch only from its box, not from its text', async () => {
    fixture.componentRef.setInput(
      'settings',
      settings({ itemsAllowed: true, allowedItemEffects: ['SHIELD'] }),
    );
    await fixture.whenStable();
    const field = (fixture.nativeElement as HTMLElement).querySelector('.settings-checkbox')!;
    const box = field.querySelector<HTMLInputElement>('input[type="checkbox"]')!;
    expect(box.checked).toBe(true);

    field.querySelector<HTMLElement>('.tpi-check-text span')!.click();
    await fixture.whenStable();
    expect(box.checked).toBe(true);
    expect(component.settings().itemsAllowed).toBe(true);

    box.click();
    await fixture.whenStable();
    expect(component.settings().itemsAllowed).toBe(false);
  });

  it('splits the settings into two cards, the scoring one taking the projected lead field', async () => {
    await fixture.whenStable();
    const cards = (fixture.nativeElement as HTMLElement).querySelectorAll('generic-card');

    expect(cards.length).toBe(2);
    expect(cards[0].textContent).toContain('Quién corrige');
    expect(cards[1].textContent).toContain('Redondeo del puntaje');
  });

  describe('standard values and optional fields', () => {
    it('says which value the engine applies when a control is left alone', () => {
      const standards = component.standards();

      expect(standards.gradingMode).toBe('Estándar: Automática');
    });

    it('renders placeholders that say what an empty field means', async () => {
      await fixture.whenStable();
      const placeholders = [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll('input'),
      ].map(input => input.getAttribute('placeholder'));

      expect(placeholders).toContain('Sin límite');
    });
  });

  describe('dependencies on the basic fields', () => {
    const context = (overrides: Partial<SettingsContext> = {}): SettingsContext => ({
      ...EMPTY_SETTINGS_CONTEXT,
      ...overrides,
    });

    it('treats a missing context as "more than one attempt"', () => {
      expect(component.singleAttempt()).toBe(false);
    });

    it('only retries 0 means a single attempt', () => {
      for (const [retries, single] of [
        [0, true],
        [1, false],
        [2, false],
        [null, false],
      ] as const) {
        fixture.componentRef.setInput('context', context({ retries }));
        expect(component.singleAttempt()).toBe(single);
      }
    });

    it('puts the options that need a second attempt back on standard when retries become 0', () => {
      fixture.componentRef.setInput('context', context({ retries: 2 }));
      fixture.componentRef.setInput(
        'settings',
        settings({
          cooldownMinutes: 30,
          retryPenaltyPercent: 20,
          countedAttempt: 'LAST',
          maxScore: 200,
          coins: 40,
        }),
      );
      fixture.detectChanges();

      fixture.componentRef.setInput('context', context({ retries: 0 }));
      fixture.detectChanges();

      const current = component.settings();
      expect(current.cooldownMinutes).toBe(0);
      expect(current.retryPenaltyPercent).toBe(0);
      expect(current.countedAttempt).toBe('BEST');
      expect(current.maxScore).toBe(200);
      expect(current.coins).toBe(40);
    });

    it('does not touch the values of a challenge that is already loaded with 0 retries', () => {
      fixture.componentRef.setInput(
        'settings',
        settings({ cooldownMinutes: 30, retryPenaltyPercent: 20, countedAttempt: 'LAST' }),
      );
      fixture.componentRef.setInput('context', context({ retries: 0 }));
      fixture.detectChanges();

      expect(component.settings().cooldownMinutes).toBe(30);
      expect(component.settings().retryPenaltyPercent).toBe(20);
      expect(component.settings().countedAttempt).toBe('LAST');
    });
  });

  describe('field help', () => {
    it('gives every option its own help button, with a name that says which', async () => {
      await fixture.whenStable();
      const names = [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll('app-field-help button'),
      ].map(button => button.getAttribute('aria-label'));

      expect(names.length).toBe(5);
      expect(new Set(names).size).toBe(5);
      expect(names).toContain('Ayuda sobre: Límite de tiempo (minutos)');
    });
  });
});
