import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { OfferPurchaseComponent } from './offer-purchase.component';

describe('OfferPurchaseComponent', () => {
  let fixture: ComponentFixture<OfferPurchaseComponent>;
  let host: HTMLElement;
  let purchaseCount: number;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OfferPurchaseComponent],
      providers: [provideSpanishI18n(), provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(OfferPurchaseComponent);
    host = fixture.nativeElement as HTMLElement;
    purchaseCount = 0;
    fixture.componentInstance.purchase.subscribe(() => (purchaseCount += 1));
    fixture.detectChanges();
  });

  function setInput(
    name: 'processing' | 'disabled' | 'errorMessage' | 'price',
    value: unknown,
  ): void {
    fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  }

  it('renders the confirm purchase button', () => {
    const button = host.querySelector('app-purchase-button button');

    expect(button?.textContent).toContain('Confirmar compra');
    expect((button as HTMLButtonElement | null)?.disabled).toBe(false);
  });

  it('labels the confirm action with the price, singular for one coin', () => {
    setInput('price', 400);
    expect(host.querySelector('app-purchase-button button')?.textContent).toContain(
      'Comprar por 400 monedas',
    );

    setInput('price', 1);
    expect(host.querySelector('app-purchase-button button')?.textContent).toContain(
      'Comprar por 1 moneda',
    );
  });

  it('falls back to "Confirmar compra" while the price is unknown', () => {
    expect(host.querySelector('app-purchase-button button')?.textContent).toContain(
      'Confirmar compra',
    );
  });

  it('draws Cancelar as a ghost button, as the standard asks of a secondary action', () => {
    const cancel = Array.from(host.querySelectorAll('button')).find(b =>
      b.textContent?.includes('Cancelar'),
    );

    expect(cancel?.classList.contains('tpi-btn-ghost')).toBe(true);
    expect(cancel?.classList.contains('tpi-btn-quiet')).toBe(false);
  });

  it('emits cancelled from the Cancelar button', () => {
    let cancelled = 0;
    fixture.componentInstance.cancelled.subscribe(() => (cancelled += 1));

    const cancel = Array.from(host.querySelectorAll('button')).find(b =>
      b.textContent?.includes('Cancelar'),
    );
    cancel?.click();

    expect(cancelled).toBe(1);
    expect(purchaseCount).toBe(0);
  });

  it('keeps Cancelar enabled while processing', () => {
    setInput('processing', true);

    const cancel = Array.from(host.querySelectorAll('button')).find(b =>
      b.textContent?.includes('Cancelar'),
    );
    expect(cancel?.disabled).toBe(false);
  });

  it('emits purchase when the student confirms', () => {
    host.querySelector<HTMLButtonElement>('app-purchase-button button')?.click();

    expect(purchaseCount).toBe(1);
  });

  it('forwards the processing state to the purchase button', () => {
    setInput('processing', true);

    expect(host.querySelector<HTMLButtonElement>('app-purchase-button button')?.disabled).toBe(
      true,
    );
    expect(host.querySelector('generic-spinner')).not.toBeNull();
  });

  it('forwards the disabled state to the purchase button', () => {
    setInput('disabled', true);

    host.querySelector<HTMLButtonElement>('app-purchase-button button')?.click();

    expect(host.querySelector<HTMLButtonElement>('app-purchase-button button')?.disabled).toBe(
      true,
    );
    expect(purchaseCount).toBe(0);
  });

  it('shows no error callout while there is no error', () => {
    expect(host.querySelector('generic-callout')).toBeNull();
  });

  it('shows the error message in a red callout and hides it once cleared', () => {
    setInput('errorMessage', 'Esta oferta ya no está disponible.');

    const callout = host.querySelector('generic-callout');
    expect(callout?.getAttribute('tone')).toBe('danger');
    expect(callout?.textContent).toContain('No pudimos completar la compra');
    expect(callout?.textContent).toContain('Esta oferta ya no está disponible.');

    setInput('errorMessage', null);

    expect(host.querySelector('generic-callout')).toBeNull();
  });

  function pressEnter(target: EventTarget = document, init: KeyboardEventInit = {}): KeyboardEvent {
    const event = new KeyboardEvent('keydown', {
      key: 'Enter',
      bubbles: true,
      cancelable: true,
      ...init,
    });
    target.dispatchEvent(event);
    return event;
  }

  function cancelButton(): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(b =>
      b.textContent?.includes('Cancelar'),
    );
  }

  it('shows the Esc and Enter hints and exposes both shortcuts', () => {
    setInput('price', 150);

    expect(cancelButton()?.getAttribute('aria-keyshortcuts')).toBe('Escape');
    expect(cancelButton()?.querySelector('kbd')?.textContent).toBe('Esc');
    const buy = host.querySelector('app-purchase-button button');
    expect(buy?.getAttribute('aria-keyshortcuts')).toBe('Enter');
    expect(buy?.textContent).toContain('Comprar por 150 monedas');
    expect(buy?.querySelector('kbd')?.textContent).toBe('Enter');
  });

  it('confirms the purchase with Enter', () => {
    const event = pressEnter();

    expect(purchaseCount).toBe(1);
    expect(event.defaultPrevented).toBe(true);
  });

  it('lets Enter on another button run that button instead of buying', () => {
    const cancel = cancelButton();
    expect(cancel).toBeDefined();

    pressEnter(cancel);

    expect(purchaseCount).toBe(0);
  });

  it('ignores Enter while processing, disabled, repeated or composing text', () => {
    pressEnter(document, { repeat: true });
    pressEnter(document, { isComposing: true });
    setInput('processing', true);
    pressEnter();
    setInput('processing', false);
    setInput('disabled', true);
    pressEnter();

    expect(purchaseCount).toBe(0);
  });
});
