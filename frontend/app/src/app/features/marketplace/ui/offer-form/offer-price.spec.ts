import { ComponentFixture, TestBed } from '@angular/core/testing';

import en from '../../../../../assets/i18n/en.json';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseCatalogManageOffer } from '../../data-access/catalog-manage.models';
import { togglePayload } from '../../data-access/catalog-manage-update';
import { OfferFormComponent } from './offer-form.component';

const OFFER: CourseCatalogManageOffer = {
  id: 7,
  courseId: 'c-1',
  templateId: 'shield',
  itemType: 'SHIELD',
  customName: 'Shield',
  customDescription: 'Protection',
  coinPrice: 350,
  unitsSold: 0,
  icon: { shape: 1, variant: 'default' },
  active: true,
  configuration: {
    itemType: 'SHIELD',
    charges: 2,
    applicableChallenges: 'ALL',
    usableInExams: true,
  },
};

describe('offer coin price boundaries', () => {
  let fixture: ComponentFixture<OfferFormComponent>;
  let component: OfferFormComponent;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';

  function load(price = 350): void {
    fixture.componentRef.setInput('mode', 'edit');
    fixture.componentRef.setInput('initialValue', { ...OFFER, coinPrice: price });
    fixture.detectChanges();
    component.activeStepId.set('pricing');
    fixture.detectChanges();
  }

  function field(value?: string): HTMLInputElement {
    if (value !== undefined) component.coinPrice.set(value);
    fixture.detectChanges();
    const input = Array.from(host().querySelectorAll('generic-input'))
      .find(el => el.textContent?.includes('Precio en monedas'))
      ?.querySelector('input');
    if (!input) throw new Error('Missing price input');
    if (input.type === 'text') input.setSelectionRange(input.value.length, input.value.length);
    return input;
  }

  function input(value: string): void {
    const element = field();
    element.value = value;
    element.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  }

  function insert(kind: 'keydown' | 'paste' | 'beforeinput', value: string): Event {
    const element = field();
    if (element.type === 'text') element.setSelectionRange(0, element.value.length);
    const event =
      kind === 'keydown'
        ? new KeyboardEvent(kind, { key: value, bubbles: true, cancelable: true })
        : kind === 'beforeinput'
          ? new InputEvent(kind, {
              data: value,
              inputType: 'insertText',
              bubbles: true,
              cancelable: true,
            })
          : new Event(kind, { bubbles: true, cancelable: true });
    if (kind === 'paste')
      Object.defineProperty(event, 'clipboardData', { value: { getData: () => value } });
    element.dispatchEvent(event);
    fixture.detectChanges();
    return event;
  }

  function submit(): unknown[] {
    const requests: unknown[] = [];
    const subscription = component.formSubmit.subscribe(request => requests.push(request));
    component.activeStepId.set('mechanics');
    component.onNext(new Event('submit'));
    subscription.unsubscribe();
    return requests;
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OfferFormComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(OfferFormComponent);
    fixture.componentRef.setInput('cohortEndDate', '2099-11-30');
    component = fixture.componentInstance;
    load();
  });

  it('uses a text field with numeric keyboard and persistent format help', () => {
    expect(field().type).toBe('text');
    expect(field().getAttribute('inputmode')).toBe('numeric');
    expect(text()).toContain('1 a 999.999 monedas, sin puntos ni comas.');
  });

  it('replaces the hint with the accessible UI Kit rejection error and restores it after valid input', () => {
    const hint = '1 a 999.999 monedas, sin puntos ni comas.';
    const rejection = 'No están permitidos caracteres especiales';
    insert('paste', '-1');
    const element = field();
    const genericInput = element.closest('generic-input');
    const error = genericInput?.querySelector('.tpi-err');
    // The refusal and the accepted range travel together (error sheet, price step).
    expect(error?.textContent).toContain(rejection);
    expect(error?.textContent).toContain('entre 1 y 999.999');
    expect(genericInput?.textContent).not.toContain(hint);
    expect(element.getAttribute('aria-invalid')).toBe('true');
    expect(element.getAttribute('aria-describedby')?.split(' ')).toContain(error?.id);
    expect(host().querySelector('.note[role="status"]')?.textContent).not.toContain(rejection);
    expect(host().querySelector('.sr-only[aria-live="polite"]')?.textContent).toContain(rejection);
    input('351');
    expect(genericInput?.querySelector('.tpi-err')).toBeNull();
    expect(genericInput?.textContent).toContain(hint);
    expect(element.getAttribute('aria-invalid')).not.toBe('true');
  });

  it('uses the requested English rejection copy', () => {
    const errors: Record<string, string> = en.marketplace.offerForm.error;
    expect(errors['priceSpecialCharacters']).toBe('Special characters are not allowed');
    expect(errors['priceOverLimit']).toBe('999,999 max');
    expect(errors['priceInsertionRejected']).toBeUndefined();
  });

  describe('error sheet: a refused price', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('mode', 'create');
      component.coinPrice.set('350');
      component.activeStepId.set('pricing');
      fixture.detectChanges();
    });

    it('keeps Next on the pricing step while the last insertion was refused', () => {
      const refused = insert('keydown', '-');
      expect(refused.defaultPrevented).toBe(true);
      expect(component.coinPrice()).toBe('350');

      component.onNext(new Event('submit'));

      expect(component.activeStepId()).toBe('pricing');
      expect(text()).toContain('No están permitidos caracteres especiales');
    });

    it('names the accepted range in the same message as the refused characters', () => {
      insert('keydown', '-');

      expect(component.coinPriceError()).toContain('No están permitidos caracteres especiales');
      expect(component.coinPriceError()).toContain('entre 1 y 999.999');
    });
  });

  it('saves and previews the exact endpoints and preserves leading zeros as positions', () => {
    for (const value of ['1', '999999', '000001']) {
      input(value);
      expect(component.coinPrice()).toBe(value);
      expect(component.coinPriceRawError()).toBe('');
      expect(component.parsedCoinPrice()).toBe(Number(value));
      expect(submit().length).toBe(1);
      component.activeStepId.set('pricing');
    }
  });

  for (const value of [
    'a',
    ' ',
    '1.000.000',
    '1000000',
    '-1',
    '1.5',
    '1e3',
    '999.999',
    '999,999',
    ' 12',
    '12 ',
    '0000001',
  ]) {
    it(`rejects the whole paste, beforeinput and input fallback for ${JSON.stringify(value)}`, () => {
      const rejection = /^[0-9]+$/.test(value)
        ? '999.999 Max'
        : 'No están permitidos caracteres especiales';
      for (const kind of ['paste', 'beforeinput'] as const) {
        expect(insert(kind, value).defaultPrevented).toBe(true);
        expect(component.coinPrice()).toBe('350');
        // The refusal and the accepted range travel together (error sheet, price step).
        expect(
          field().closest('generic-input')?.querySelector('.tpi-err')?.textContent?.trim(),
        ).toContain(rejection);
        expect(host().querySelector('.sr-only[aria-live="polite"]')?.textContent?.trim()).toBe(
          rejection,
        );
      }
      input(value);
      expect(component.coinPrice()).toBe('350');
      expect(field().value).toBe('350');
      expect(
        field().closest('generic-input')?.querySelector('.tpi-err')?.textContent?.trim(),
      ).toContain(rejection);
      expect(host().querySelector('.sr-only[aria-live="polite"]')?.textContent?.trim()).toBe(
        rejection,
      );
    });

    it(`independently blocks external assignment ${JSON.stringify(value)} and shows pending preview`, () => {
      component.coinPrice.set(value);
      fixture.detectChanges();
      expect(component.coinPriceRawError()).not.toBe('');
      expect(text()).toContain('Precio pendiente');
      expect(component.parsedCoinPrice()).toBeNull();
      expect(component.previewView()?.price).toBeNull();
      expect(host().querySelector('app-offer-preview app-market-item-card')).not.toBeNull();
      expect(host().querySelector('app-offer-preview .price-pending')).not.toBeNull();
      expect(submit()).toEqual([]);
    });
  }

  it('rejects non-digit keys and seventh positions, respecting replacement and shortcuts', () => {
    for (const key of ['-', '+', '.', ',', 'e', ' ', 'a']) {
      expect(insert('keydown', key).defaultPrevented).toBe(true);
      expect(component.coinPrice()).toBe('350');
      expect(
        field().closest('generic-input')?.querySelector('.tpi-err')?.textContent?.trim(),
      ).toContain('No están permitidos caracteres especiales');
      expect(host().querySelector('.sr-only[aria-live="polite"]')?.textContent?.trim()).toBe(
        'No están permitidos caracteres especiales',
      );
    }
    const element = field('123456');
    const seventh = new KeyboardEvent('keydown', { key: '7', bubbles: true, cancelable: true });
    element.dispatchEvent(seventh);
    expect(seventh.defaultPrevented).toBe(true);
    expect(component.coinPrice()).toBe('123456');
    fixture.detectChanges();
    expect(
      field().closest('generic-input')?.querySelector('.tpi-err')?.textContent?.trim(),
    ).toContain('999.999 Max');
    expect(host().querySelector('.sr-only[aria-live="polite"]')?.textContent?.trim()).toBe(
      '999.999 Max',
    );
    expect(insert('keydown', '9').defaultPrevented).toBe(false);
    for (const key of ['Backspace', 'Delete', 'ArrowLeft', 'Tab'])
      expect(insert('keydown', key).defaultPrevented).toBe(false);
    const shortcut = new KeyboardEvent('keydown', {
      key: 'a',
      ctrlKey: true,
      bubbles: true,
      cancelable: true,
    });
    element.dispatchEvent(shortcut);
    expect(shortcut.defaultPrevented).toBe(false);
    expect(insert('paste', '999999').defaultPrevented).toBe(false);
    input('999999');
    expect(component.coinPrice()).toBe('999999');
  });

  it('allows empty and zero during editing but blocks saving and never previews zero', () => {
    for (const value of ['', '0', '000000']) {
      input(value);
      expect(component.coinPrice()).toBe(value);
      expect(component.coinPriceRawError()).not.toBe('');
      expect(component.parsedCoinPrice()).toBeNull();
      expect(text()).toContain('Precio pendiente');
      expect(submit()).toEqual([]);
      component.activeStepId.set('pricing');
    }
  });

  it('respects partial selection replacement and rejects a paste that would exceed six positions', () => {
    const element = field('123456');
    element.setSelectionRange(2, 4);
    const event = new InputEvent('beforeinput', {
      data: '99',
      inputType: 'insertText',
      bubbles: true,
      cancelable: true,
    });
    element.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(false);
    input('129956');
    expect(component.coinPrice()).toBe('129956');
    const pasted = new Event('paste', { bubbles: true, cancelable: true });
    Object.defineProperty(pasted, 'clipboardData', { value: { getData: () => '7' } });
    field().dispatchEvent(pasted);
    expect(pasted.defaultPrevented).toBe(true);
    expect(component.coinPrice()).toBe('129956');
  });

  it('allows deleting a large legacy price progressively without accepting new out-of-range insertions', () => {
    load(123456789);
    const element = field();
    element.value = '12345678';
    element.dispatchEvent(
      new InputEvent('input', { inputType: 'deleteContentBackward', bubbles: true }),
    );
    fixture.detectChanges();
    expect(component.coinPrice()).toBe('12345678');
    expect(component.coinPriceRawError()).not.toBe('');
    expect(submit()).toEqual([]);
    component.activeStepId.set('pricing');
    input('123456');
    expect(component.coinPriceRawError()).toBe('');
    expect(component.buildUpdateRequest().coinPrice).toBe(123456);
  });

  it('shows maximum notice only at 999999 and keeps backend errors beside rejection feedback', () => {
    input('123456');
    expect(text()).not.toContain('Llegaste al máximo');
    input('999999');
    expect(text()).toContain('Llegaste al máximo de 999.999 monedas');
    const feedback = host().querySelector('.price-field > p.note');
    expect(feedback?.textContent).toContain('Llegaste al máximo de 999.999 monedas');
    expect(feedback?.getAttribute('role')).toBe('status');
    expect(feedback?.getAttribute('aria-live')).toBe('polite');
    expect(submit().length).toBe(1);
    component.activeStepId.set('pricing');
    input('999998');
    expect(text()).not.toContain('Llegaste al máximo');
    fixture.componentRef.setInput('serverErrors', { coinPrice: 'Server price error' });
    fixture.detectChanges();
    insert('paste', '-1');
    expect(text()).toContain('Server price error');
    expect(text()).toContain('No están permitidos caracteres especiales');
  });

  it('keeps a legacy price exact, omits it from edits and status changes, and restores exemption', () => {
    load(1234567);
    expect(field().value).toBe('1234567');
    expect(component.coinPriceRawError()).toBe('');
    expect(component.parsedCoinPrice()).toBe(1234567);
    expect(component.previewView()?.price).toBe(1234567);
    expect(host().querySelector('app-offer-preview app-market-item-card')).not.toBeNull();
    expect(host().querySelector('app-offer-preview .price-pending')).toBeNull();
    expect(text()).not.toContain('Llegaste al máximo');
    expect('coinPrice' in component.buildUpdateRequest()).toBe(false);
    expect(submit().length).toBe(1);
    expect('coinPrice' in togglePayload({ ...OFFER, coinPrice: 1234567 }, false)).toBe(false);
    component.activeStepId.set('pricing');
    input('');
    expect(submit()).toEqual([]);
    component.activeStepId.set('pricing');
    input('999999');
    expect(component.buildUpdateRequest().coinPrice).toBe(999999);
    input('1234567');
    expect(component.coinPrice()).toBe('1234567');
    expect('coinPrice' in component.buildUpdateRequest()).toBe(false);
  });

  it('drops stale rejection feedback when an external or loaded price changes', () => {
    insert('paste', '-1');
    expect(text()).toContain('No están permitidos caracteres especiales');
    component.coinPrice.set('999999');
    fixture.detectChanges();
    expect(text()).toContain('Llegaste al máximo de 999.999 monedas');
    expect(text()).not.toContain('No están permitidos caracteres especiales');
    load(1234567);
    expect(text()).not.toContain('Llegaste al máximo');
    expect(text()).not.toContain('No están permitidos caracteres especiales');
  });

  it('replaces stale rejection causes and restores the maximum notice after accepted input', () => {
    input('999999');
    for (const [value, expected] of [
      ['1000000', '999.999 Max'],
      ['1.000.000', 'No están permitidos caracteres especiales'],
      ['1000000', '999.999 Max'],
    ]) {
      expect(insert('paste', value).defaultPrevented).toBe(true);
      expect(component.coinPrice()).toBe('999999');
      expect(
        field().closest('generic-input')?.querySelector('.tpi-err')?.textContent?.trim(),
      ).toContain(expected);
      expect(host().querySelector('.sr-only[aria-live="polite"]')?.textContent?.trim()).toBe(
        expected,
      );
      expect(text()).not.toContain('Llegaste al máximo');
    }
    input('999999');
    expect(field().closest('generic-input')?.querySelector('.tpi-err')).toBeNull();
    expect(host().querySelector('.sr-only[aria-live="polite"]')?.textContent?.trim()).toBe('');
    expect(text()).toContain('Llegaste al máximo de 999.999 monedas');
  });

  it('does not fill a template default into the price on create, not even an out-of-range one', () => {
    fixture.componentRef.setInput('mode', 'create');
    fixture.componentRef.setInput('initialValue', undefined);
    fixture.componentRef.setInput('templates', [
      {
        templateId: 'shield',
        itemType: 'SHIELD',
        name: 'Shield',
        defaultCoinPrice: 1000000,
        parameters: [],
        defaultConfiguration: { charges: 2, applicableChallenges: 'ALL' },
      },
    ]);
    fixture.detectChanges();
    component.coinPrice.set('');
    component.onTemplateChange('shield');
    component.activeStepId.set('pricing');
    fixture.detectChanges();
    // The professor types the price: the template's only shows as the field's example.
    expect(component.coinPrice()).toBe('');
    expect(component.pricePlaceholder()).toBe('Ej. 1000000');
    expect(component.parsedCoinPrice()).toBeNull();
    // Nothing is published without a price.
    expect(submit()).toEqual([]);
  });
});
