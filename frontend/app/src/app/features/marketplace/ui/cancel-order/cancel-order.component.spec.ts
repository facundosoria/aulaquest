import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CancelOrderComponent } from './cancel-order.component';

describe('CancelOrderComponent', () => {
  let fixture: ComponentFixture<CancelOrderComponent>;
  let host: HTMLElement;
  let cancelledIds: (string | number)[];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CancelOrderComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CancelOrderComponent);
    host = fixture.nativeElement as HTMLElement;
    cancelledIds = [];
    fixture.componentInstance.cancelConfirmed.subscribe(id => cancelledIds.push(id));

    fixture.componentRef.setInput('orderId', 'order-123');
    fixture.componentRef.setInput('cancellable', true);
    fixture.componentRef.setInput('cancelling', false);
    fixture.componentRef.setInput('notice', null);
    fixture.detectChanges();
  });

  it('renders Cancelar compra button when cancellable is true', () => {
    const button = host.querySelector('generic-button button') ?? host.querySelector('button');
    expect(button).not.toBeNull();
    expect(button?.textContent).toContain('Cancelar compra');
    expect(button?.hasAttribute('disabled')).toBe(false);
  });

  it('does not render Cancelar compra button when cancellable is false', () => {
    fixture.componentRef.setInput('cancellable', false);
    fixture.detectChanges();

    const trigger = host.querySelector('.cancel-trigger');
    expect(trigger).toBeNull();
  });

  it('disables button and shows Cancelando... while cancelling', () => {
    fixture.componentRef.setInput('cancelling', true);
    fixture.detectChanges();

    const button = host.querySelector('generic-button button') ?? host.querySelector('button');
    expect(button?.hasAttribute('disabled')).toBe(true);
    expect(host.textContent).toContain('Cancelando…');
  });

  function dialog(): HTMLElement | null {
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

  const KEEP = 'Seguir con la compra';
  const CONFIRM = 'Sí, cancelar compra';

  function trigger(): HTMLButtonElement | null {
    return host.querySelector('.cancel-trigger button');
  }

  function openDialog(): void {
    trigger()?.click();
    fixture.detectChanges();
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

  it('opens confirmation modal on trigger click', () => {
    expect(fixture.componentInstance.isConfirmOpen()).toBe(false);
    expect(dialog()).toBeNull();

    openDialog();

    expect(fixture.componentInstance.isConfirmOpen()).toBe(true);
    expect(cancelledIds).toEqual([]);
  });

  it('confirms in an alert dialog that starts with the focus on the safe action', () => {
    openDialog();

    expect(dialog()?.getAttribute('role')).toBe('alertdialog');
    expect(document.activeElement).toBe(dialogButton(KEEP));
  });

  it('titles, explains and labels the confirmation from the dictionary', () => {
    openDialog();

    const titleId = dialog()?.getAttribute('aria-labelledby') ?? '';
    expect(host.querySelector(`[id="${titleId}"]`)?.textContent).toContain('¿Cancelar compra?');
    expect(dialog()?.textContent).toContain('no se descontarán monedas');
    expect(dialogButton(KEEP)).toBeDefined();
    expect(dialogButton(CONFIRM)).toBeDefined();
  });

  it('gives the confirm action a name distinct from the trigger', () => {
    openDialog();

    expect(dialogButton(CONFIRM).textContent?.trim()).not.toBe(trigger()?.textContent?.trim());
  });

  it('does not leave a title attribute on the modal host (no native browser tooltip)', () => {
    openDialog();

    expect(host.querySelector('generic-confirm-modal')?.hasAttribute('title')).toBe(false);
  });

  it('closes modal without emitting when "Seguir con la compra" is clicked', () => {
    openDialog();

    clickDialogButton(KEEP);

    expect(cancelledIds).toEqual([]);
    expect(fixture.componentInstance.isConfirmOpen()).toBe(false);
    expect(dialog()).toBeNull();
  });

  it('closes modal without emitting when dismissed with Escape', () => {
    openDialog();

    pressEscape();

    expect(cancelledIds).toEqual([]);
    expect(dialog()).toBeNull();
  });

  it('emits orderId and closes modal when the cancellation is confirmed', () => {
    openDialog();

    clickDialogButton(CONFIRM);

    expect(cancelledIds).toEqual(['order-123']);
    expect(fixture.componentInstance.isConfirmOpen()).toBe(false);
    expect(dialog()).toBeNull();
  });

  it('emits only once when the confirm button is clicked twice in a row', () => {
    openDialog();
    const confirm = dialogButton(CONFIRM);

    confirm.click();
    confirm.click();
    fixture.detectChanges();

    expect(cancelledIds).toEqual(['order-123']);
  });

  it('does not open the dialog from the trigger while cancelling', () => {
    fixture.componentRef.setInput('cancelling', true);
    fixture.detectChanges();

    host.querySelector('.cancel-trigger generic-button')?.dispatchEvent(new Event('click'));
    fixture.detectChanges();

    expect(fixture.componentInstance.isConfirmOpen()).toBe(false);
    expect(dialog()).toBeNull();
  });

  it('keeps the cancelling state on the trigger after confirming (the dialog stays closed)', () => {
    openDialog();
    clickDialogButton(CONFIRM);
    fixture.componentRef.setInput('cancelling', true);
    fixture.detectChanges();

    expect(dialog()).toBeNull();
    expect(trigger()?.disabled).toBe(true);
    expect(trigger()?.textContent).toContain('Cancelando…');
  });

  it('drops a confirmation that arrives once a cancellation is already in flight', () => {
    openDialog();
    fixture.componentRef.setInput('cancelling', true);
    fixture.detectChanges();
    expect(dialog()).not.toBeNull();

    clickDialogButton(CONFIRM);

    expect(cancelledIds).toEqual([]);
    expect(dialog()).toBeNull();
  });

  it('returns focus to the trigger when the confirmation is dismissed', () => {
    trigger()?.focus();
    openDialog();

    clickDialogButton(KEEP);

    expect(document.activeElement).toBe(trigger());
  });

  it('returns focus to the trigger when the confirmation is dismissed with Escape', () => {
    trigger()?.focus();
    openDialog();

    pressEscape();

    expect(document.activeElement).toBe(trigger());
  });

  it('renders notice in polite live region when notice input is set', () => {
    fixture.componentRef.setInput(
      'notice',
      'Ya no se puede cancelar: la compra se está confirmando',
    );
    fixture.detectChanges();

    const alert = host.querySelector('.cancel-notice[role="status"][aria-live="polite"]');
    expect(alert).not.toBeNull();
    expect(alert?.textContent).toContain('Ya no se puede cancelar: la compra se está confirmando');
  });
});
