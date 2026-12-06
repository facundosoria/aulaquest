import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { OfferStatusToggleComponent } from './offer-status-toggle.component';

describe('OfferStatusToggleComponent', () => {
  let fixture: ComponentFixture<OfferStatusToggleComponent>;
  let host: HTMLElement;
  let emitted: boolean[];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OfferStatusToggleComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(OfferStatusToggleComponent);
    fixture.componentRef.setInput('active', true);
    fixture.componentRef.setInput('offerName', 'Escudo Rúnico');
    host = fixture.nativeElement as HTMLElement;
    emitted = [];
    fixture.componentInstance.statusChange.subscribe(value => emitted.push(value));
    fixture.detectChanges();
  });

  function setInput(
    name: 'active' | 'processing' | 'disabled' | 'error' | 'expired',
    value: boolean | string | null,
  ): void {
    fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  }

  /**
   * The status action of the row, scoped to the trigger area so it never matches a dialog
   * button. Its text starts with the action and ends with the visually hidden offer name.
   */
  function findButton(text: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll<HTMLButtonElement>('.offer-status button')).find(
      button => button.textContent?.trim().startsWith(text),
    );
  }

  function clickButton(text: string): void {
    findButton(text)?.click();
    fixture.detectChanges();
  }

  function mainButton(): HTMLButtonElement | null {
    return host.querySelector('.offer-status button');
  }

  function statusBadgeText(): string | undefined {
    return host.querySelector('generic-badge')?.textContent?.trim();
  }

  function dialog(): Element | null {
    return host.querySelector('generic-confirm-modal [role="alertdialog"]');
  }

  /** A button of the open confirmation dialog, found by its exact visible label. */
  function dialogButton(label: string): HTMLButtonElement {
    const button = Array.from(dialog()?.querySelectorAll<HTMLButtonElement>('button') ?? []).find(
      candidate => candidate.textContent?.trim() === label,
    );
    if (!button) {
      throw new Error(`No "${label}" button in the confirmation dialog`);
    }
    return button;
  }

  const KEEP = 'Mantener activa';
  const DEACTIVATE = 'Desactivar oferta';

  function openConfirmation(): void {
    clickButton('Desactivar');
    expect(dialog()).not.toBeNull();
  }

  function clickDialogButton(label: string): void {
    dialogButton(label).click();
    fixture.detectChanges();
  }

  function pressEscape(): void {
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
  }

  /** Elements that a screen reader would announce on their own (live regions and status roles). */
  function announcingElements(): Element[] {
    return Array.from(host.querySelectorAll('[aria-live], [role="status"]')).filter(
      element => element.closest('[aria-hidden="true"]') === null,
    );
  }

  it('shows an active offer as "Activa" with the action to deactivate it', () => {
    expect(statusBadgeText()).toBe('Activa');
    expect(findButton('Desactivar')).toBeDefined();
  });

  it('shows an inactive offer as "Inactiva" with the action to activate it', () => {
    setInput('active', false);

    expect(statusBadgeText()).toBe('Inactiva');
    expect(findButton('Activar')).toBeDefined();
  });

  it('asks for confirmation before deactivating and does not emit yet', () => {
    openConfirmation();

    expect(emitted).toEqual([]);
  });

  it('confirms in an alert dialog that starts with the focus on the safe action', () => {
    openConfirmation();

    expect(dialog()?.getAttribute('role')).toBe('alertdialog');
    expect(document.activeElement).toBe(dialogButton(KEEP));
  });

  it('labels the dialog actions from the dictionary', () => {
    openConfirmation();

    expect(dialogButton(KEEP)).toBeDefined();
    expect(dialogButton(DEACTIVATE)).toBeDefined();
  });

  it('explains the consequence of deactivating the named offer', () => {
    openConfirmation();

    expect(dialog()?.textContent).toContain(
      '«Escudo Rúnico» va a dejar de verse en la vitrina de tus alumnos',
    );
  });

  it('does not leave a title attribute on the modal host (no native browser tooltip)', () => {
    expect(host.querySelector('generic-confirm-modal')?.hasAttribute('title')).toBe(false);

    openConfirmation();

    expect(host.querySelector('generic-confirm-modal')?.hasAttribute('title')).toBe(false);
  });

  it('still titles the confirmation dialog for assistive technology', () => {
    openConfirmation();

    const titleId = dialog()?.getAttribute('aria-labelledby') ?? '';
    expect(titleId).not.toBe('');
    expect(host.querySelector(`[id="${titleId}"]`)?.textContent).toContain(
      '¿Desactivar esta oferta?',
    );
  });

  it('emits false and closes the confirmation when the deactivation is confirmed', () => {
    openConfirmation();

    clickDialogButton(DEACTIVATE);

    expect(emitted).toEqual([false]);
    expect(dialog()).toBeNull();
  });

  it('emits only once when the confirm button is clicked twice in a row', () => {
    openConfirmation();
    const confirm = dialogButton(DEACTIVATE);

    confirm.click();
    confirm.click();
    fixture.detectChanges();

    expect(emitted).toEqual([false]);
  });

  it('drops a confirmation that arrives once the status change is already processing', () => {
    openConfirmation();
    setInput('processing', true);
    expect(dialog()).not.toBeNull();

    clickDialogButton(DEACTIVATE);

    expect(emitted).toEqual([]);
    expect(dialog()).toBeNull();
  });

  it('does not emit when the deactivation is cancelled', () => {
    openConfirmation();

    clickDialogButton(KEEP);

    expect(emitted).toEqual([]);
    expect(dialog()).toBeNull();
  });

  it('does not emit when the confirmation is dismissed with Escape', () => {
    openConfirmation();

    pressEscape();

    expect(emitted).toEqual([]);
    expect(dialog()).toBeNull();
  });

  it('returns focus to the trigger when the confirmation is cancelled', () => {
    const trigger = mainButton();
    trigger?.focus();
    openConfirmation();

    clickDialogButton(KEEP);

    expect(document.activeElement).toBe(trigger);
  });

  it('returns focus to the trigger when the confirmation is dismissed with Escape', () => {
    const trigger = mainButton();
    trigger?.focus();
    openConfirmation();

    pressEscape();

    expect(document.activeElement).toBe(trigger);
  });

  it('activates an inactive offer without asking for confirmation', () => {
    setInput('active', false);

    expect(dialog()).toBeNull();

    clickButton('Activar');

    expect(emitted).toEqual([true]);
    expect(dialog()).toBeNull();
  });

  it('disables the action, shows the busy text and announces it while processing', () => {
    setInput('processing', true);

    const liveRegion = host.querySelector('[aria-live="polite"]');
    expect(mainButton()?.disabled).toBe(true);
    expect(host.querySelector('generic-spinner')).toBeNull();
    expect(mainButton()?.textContent).toContain('Desactivando la oferta');
    expect(liveRegion?.textContent).toContain('Desactivando la oferta');
  });

  it('announces the processing state only once', () => {
    setInput('processing', true);

    const announcers = announcingElements();
    expect(announcers.length).toBe(1);
    expect(announcers[0]?.getAttribute('aria-live')).toBe('polite');
  });

  it('announces the activation while an inactive offer is being activated', () => {
    setInput('active', false);
    setInput('processing', true);

    const liveRegion = host.querySelector('[aria-live="polite"]');
    expect(liveRegion?.textContent).toContain('Activando la oferta');
  });

  it('keeps the offer name on the button while processing', () => {
    setInput('processing', true);

    expect(mainButton()?.textContent).toContain('Escudo Rúnico');
  });

  it('ignores clicks that reach the host while processing (does not reopen the dialog)', () => {
    setInput('processing', true);

    host.querySelector('.offer-status generic-button')?.dispatchEvent(new Event('click'));
    fixture.detectChanges();

    expect(emitted).toEqual([]);
    expect(dialog()).toBeNull();
  });

  it('keeps the processing state on the trigger after confirming (the dialog stays closed)', () => {
    openConfirmation();
    clickDialogButton(DEACTIVATE);
    setInput('processing', true);

    expect(dialog()).toBeNull();
    expect(mainButton()?.disabled).toBe(true);
    expect(host.querySelector('generic-spinner')).toBeNull();
    expect(mainButton()?.textContent).toContain('Desactivando la oferta');
    expect(host.querySelector('[aria-live="polite"]')?.textContent).toContain(
      'Desactivando la oferta',
    );
  });

  it('stays disabled when the disabled input is set, even if not processing', () => {
    setInput('disabled', true);

    expect(mainButton()?.disabled).toBe(true);
  });

  it('includes the offer name in the action for screen readers', () => {
    expect(findButton('Desactivar')?.textContent).toContain('Escudo Rúnico');
  });

  it('shows the error of the last attempt as an alert', () => {
    setInput('error', 'No se pudo cambiar el estado. Probá de nuevo.');

    expect(host.querySelector('[role="alert"]')?.textContent).toContain('No se pudo cambiar');
  });

  it('shows an expired offer as Vencida and offers no action (US-6518 T03)', () => {
    setInput('expired', true);

    expect(statusBadgeText()).toBe('Vencida');
    expect(mainButton()).toBeNull();
    expect(host.textContent).toContain('Publicá una oferta nueva');
    expect(emitted).toEqual([]);
  });
});
