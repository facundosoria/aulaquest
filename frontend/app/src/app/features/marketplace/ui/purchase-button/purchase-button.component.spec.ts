import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { PurchaseButtonComponent } from './purchase-button.component';

describe('PurchaseButtonComponent', () => {
  let fixture: ComponentFixture<PurchaseButtonComponent>;
  let host: HTMLElement;
  let purchaseCount: number;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PurchaseButtonComponent],
      providers: [provideSpanishI18n(), provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(PurchaseButtonComponent);
    host = fixture.nativeElement as HTMLElement;
    purchaseCount = 0;
    fixture.componentInstance.purchase.subscribe(() => (purchaseCount += 1));
    fixture.detectChanges();
  });

  function setInput(name: 'processing' | 'disabled', value: boolean): void {
    fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  }

  /** Elements that a screen reader would announce on their own (live regions and status roles). */
  function announcingElements(): Element[] {
    return Array.from(host.querySelectorAll('[aria-live], [role="status"]')).filter(
      element => element.closest('[aria-hidden="true"]') === null,
    );
  }

  it('shows the default label and emits once when clicked while idle', () => {
    host.querySelector('button')?.click();

    expect(host.textContent).toContain('Comprar');
    expect(purchaseCount).toBe(1);
  });

  it('disables the button and shows the spinner while the order is PROCESSING', () => {
    setInput('processing', true);

    expect(host.querySelector('button')?.disabled).toBe(true);
    expect(host.querySelector('generic-spinner')).not.toBeNull();
  });

  it('announces the processing state to screen readers', () => {
    setInput('processing', true);

    const liveRegion = host.querySelector('[aria-live="polite"]');
    expect(liveRegion?.textContent).toContain('Procesando la compra');
  });

  it('announces the processing state only once (the spinner is hidden from assistive tech)', () => {
    setInput('processing', true);

    const announcers = announcingElements();
    expect(announcers.length).toBe(1);
    expect(announcers[0]?.getAttribute('aria-live')).toBe('polite');
    expect(host.querySelector('generic-spinner')?.closest('[aria-hidden="true"]')).not.toBeNull();
  });

  it('keeps an accessible name on the button while processing', () => {
    setInput('processing', true);

    expect(host.querySelector('button')?.textContent).toContain('Comprar');
  });

  it('shows a spinner next to the same label while processing and removes it afterwards', () => {
    const button = (): HTMLButtonElement | null => host.querySelector('button');
    expect(button()?.querySelector('generic-spinner')).toBeNull();

    setInput('processing', true);
    expect(button()?.querySelector('generic-spinner')).not.toBeNull();
    expect(button()?.textContent).toContain('Comprar');

    setInput('processing', false);
    expect(button()?.querySelector('generic-spinner')).toBeNull();
    expect(button()?.textContent).toContain('Comprar');
  });

  it('re-enables the button once the order leaves PROCESSING', () => {
    setInput('processing', true);
    setInput('processing', false);

    expect(host.querySelector('button')?.disabled).toBe(false);
    expect(host.querySelector('generic-spinner')).toBeNull();
  });

  it('clears the announcement once the order leaves PROCESSING', () => {
    setInput('processing', true);
    setInput('processing', false);

    const liveRegion = host.querySelector('[aria-live="polite"]');
    expect(liveRegion?.textContent?.trim()).toBe('');
  });

  it('ignores clicks that reach the host while processing (double click)', () => {
    setInput('processing', true);

    host.querySelector('button')?.dispatchEvent(new Event('click'));

    expect(purchaseCount).toBe(0);
  });

  it('stays disabled when the disabled input is set, even if not processing', () => {
    setInput('disabled', true);

    host.querySelector('button')?.dispatchEvent(new Event('click'));

    expect(host.querySelector('button')?.disabled).toBe(true);
    expect(purchaseCount).toBe(0);
  });

  it('shows the key hint hidden from assistive tech and exposes the shortcut on the button', () => {
    fixture.componentRef.setInput('keyShortcut', 'Enter');
    fixture.componentRef.setInput('keyHint', 'Enter');
    fixture.detectChanges();

    const button = host.querySelector('button');
    expect(button?.getAttribute('aria-keyshortcuts')).toBe('Enter');
    expect(button?.querySelector('app-key-hint kbd')?.textContent).toBe('Enter');
    expect(button?.querySelector('app-key-hint')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('marks itself as the initial focus of an overlay only while it is enabled', () => {
    fixture.componentRef.setInput('initialFocus', true);
    fixture.detectChanges();
    expect(host.querySelector('button')?.hasAttribute('cdkFocusInitial')).toBe(true);

    setInput('processing', true);
    expect(host.querySelector('button')?.hasAttribute('cdkFocusInitial')).toBe(false);
  });
});
