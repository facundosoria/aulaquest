import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { GenericConfirmModal } from './confirm-modal';

@Component({
  imports: [GenericConfirmModal],
  template: `
    <button type="button" id="opener" (click)="open.set(true)">Abrir</button>
    <generic-confirm-modal
      [(open)]="open"
      title="Eliminar entrega"
      message="No se puede deshacer."
      confirmLabel="Eliminar"
      [destructive]="destructive()"
      [closeOnConfirm]="closeOnConfirm()"
      [confirmDisabled]="confirmDisabled()"
      [cancelDisabled]="cancelDisabled()"
      (confirmed)="events.push('confirmed')"
      (cancelled)="events.push('cancelled')"
    >
      <span class="extra">Se borra también la corrección.</span>
    </generic-confirm-modal>
  `,
})
class Host {
  readonly open = signal(false);
  readonly destructive = signal(true);
  readonly closeOnConfirm = signal(true);
  readonly confirmDisabled = signal(false);
  readonly cancelDisabled = signal(false);
  readonly events: string[] = [];
}

describe('GenericConfirmModal', () => {
  let fixture: ComponentFixture<Host>;
  const query = <T extends HTMLElement>(selector: string) =>
    fixture.nativeElement.querySelector(selector) as T;
  const buttons = () =>
    Array.from(fixture.nativeElement.querySelectorAll('.tpi-modal-foot button'));
  const openIt = async () => {
    query<HTMLButtonElement>('#opener').focus();
    query<HTMLButtonElement>('#opener').click();
    fixture.detectChanges();
    await fixture.whenStable();
  };

  const setup = () => {
    fixture = TestBed.createComponent(Host);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
  };

  afterEach(() => fixture.nativeElement.remove());

  it('renders nothing while closed', () => {
    setup();
    expect(query('[role="alertdialog"]')).toBeNull();
  });

  it('is an alertdialog named by its title and described by its message', async () => {
    setup();
    await openIt();
    const dialog = query('[role="alertdialog"]');
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    const name = query(`#${dialog.getAttribute('aria-labelledby')}`);
    const description = query(`#${dialog.getAttribute('aria-describedby')}`);
    expect(name.textContent).toContain('Eliminar entrega');
    expect(description.textContent).toContain('No se puede deshacer.');
    expect(description.querySelector('.extra')).toBeTruthy();
  });

  it('puts the focus on the cancel button when the action is destructive', async () => {
    setup();
    await openIt();
    const [cancel, confirm] = buttons() as HTMLButtonElement[];
    expect(document.activeElement).toBe(cancel);
    expect(confirm.classList).toContain('tpi-btn-danger');
  });

  it('puts the focus on the confirm button otherwise', async () => {
    setup();
    fixture.componentInstance.destructive.set(false);
    fixture.detectChanges();
    await openIt();
    const [, confirm] = buttons() as HTMLButtonElement[];
    expect(document.activeElement).toBe(confirm);
    expect(confirm.classList).toContain('tpi-btn-primary');
  });

  it('confirms with the confirm button and closes', async () => {
    setup();
    await openIt();
    (buttons()[1] as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(fixture.componentInstance.events).toEqual(['confirmed']);
    expect(fixture.componentInstance.open()).toBe(false);
    expect(query('[role="alertdialog"]')).toBeNull();
  });

  it('emits confirmation without closing or moving focus when closeOnConfirm is false', async () => {
    setup();
    fixture.componentInstance.closeOnConfirm.set(false);
    await openIt();
    const confirm = buttons()[1] as HTMLButtonElement;
    confirm.focus();
    confirm.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.events).toEqual(['confirmed']);
    expect(fixture.componentInstance.open()).toBe(true);
    expect(document.activeElement).toBe(confirm);
    expect(query('[role="alertdialog"]')).toBeTruthy();
  });

  it('keeps the focus inside when the focused confirm button gets disabled', async () => {
    setup();
    fixture.componentInstance.closeOnConfirm.set(false);
    fixture.componentInstance.destructive.set(false);
    fixture.detectChanges();
    await openIt();
    const [cancel, confirm] = buttons() as HTMLButtonElement[];
    expect(document.activeElement).toBe(confirm);
    confirm.click();
    fixture.componentInstance.confirmDisabled.set(true);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(confirm.disabled).toBe(true);
    expect(document.activeElement).toBe(cancel);
    expect(query('[role="alertdialog"]').contains(document.activeElement)).toBe(true);
  });

  it('moves the focus to the dialog when both buttons end up disabled', async () => {
    setup();
    fixture.componentInstance.closeOnConfirm.set(false);
    fixture.componentInstance.destructive.set(false);
    fixture.detectChanges();
    await openIt();
    fixture.componentInstance.confirmDisabled.set(true);
    fixture.componentInstance.cancelDisabled.set(true);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement).toBe(query('[role="alertdialog"]'));
  });

  it('disables confirmation while keeping cancellation available', async () => {
    setup();
    fixture.componentInstance.destructive.set(false);
    fixture.componentInstance.confirmDisabled.set(true);
    await openIt();
    const [cancel, confirm] = buttons() as HTMLButtonElement[];
    expect(confirm.disabled).toBe(true);
    expect(document.activeElement).toBe(cancel);
    confirm.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.events).toEqual([]);
    expect(fixture.componentInstance.open()).toBe(true);
    cancel.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.events).toEqual(['cancelled']);
  });

  it('blocks the cancel button and Esc when cancellation is disabled', async () => {
    setup();
    fixture.componentInstance.cancelDisabled.set(true);
    await openIt();
    const [cancel] = buttons() as HTMLButtonElement[];
    expect(cancel.disabled).toBe(true);
    cancel.click();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.events).toEqual([]);
    expect(fixture.componentInstance.open()).toBe(true);
  });

  it('cancels with the cancel button and closes', async () => {
    setup();
    await openIt();
    (buttons()[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(fixture.componentInstance.events).toEqual(['cancelled']);
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('cancels with Esc and returns the focus to the opener', async () => {
    setup();
    await openIt();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.componentInstance.events).toEqual(['cancelled']);
    expect(document.activeElement).toBe(query('#opener'));
  });

  it('ignores Esc while closed', () => {
    setup();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    expect(fixture.componentInstance.events).toEqual([]);
  });

  it('does not close when the backdrop is clicked', async () => {
    setup();
    await openIt();
    query('.backdrop').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(true);
    expect(fixture.componentInstance.events).toEqual([]);
  });

  it('has no close button in the corner: the two buttons are the only way out', async () => {
    setup();
    await openIt();
    expect(buttons()).toHaveLength(2);
    expect(query('.tpi-modal-head button')).toBeNull();
  });
});
