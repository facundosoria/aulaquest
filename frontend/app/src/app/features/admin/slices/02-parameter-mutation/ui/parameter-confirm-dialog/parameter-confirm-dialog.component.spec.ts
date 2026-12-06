import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ParameterConfirmDialogComponent } from './parameter-confirm-dialog.component';

@Component({
  imports: [ParameterConfirmDialogComponent],
  template: `
    <app-parameter-confirm-dialog
      title="Confirmar el cambio"
      confirmLabel="Sí, aplicar"
      cancelLabel="Revisar"
      (confirmed)="confirmedCount = confirmedCount + 1"
      (cancelled)="cancelledCount = cancelledCount + 1"
    >
      <p class="body-text">Cuerpo del aviso</p>
    </app-parameter-confirm-dialog>
  `,
})
class HostComponent {
  confirmedCount = 0;
  cancelledCount = 0;
}

describe('ParameterConfirmDialogComponent', () => {
  let fixture: ComponentFixture<HostComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [HostComponent] }).compileComponents();
    fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
  });

  function buttonWithText(text: string): HTMLButtonElement {
    const button = Array.from(host.querySelectorAll('button')).find(
      candidate => candidate.textContent?.trim() === text,
    );
    if (!button) throw new Error(`Button "${text}" not rendered`);
    return button;
  }

  it('shows the title and the projected message', () => {
    expect(host.textContent).toContain('Confirmar el cambio');
    expect(host.querySelector('.body-text')?.textContent).toBe('Cuerpo del aviso');
  });

  it('confirms with the primary look, not the gold one reserved to the economy', () => {
    const confirm = buttonWithText('Sí, aplicar');

    expect(confirm.classList.contains('tpi-btn-primary')).toBe(true);
    expect(confirm.classList.contains('tpi-btn-gold')).toBe(false);
  });

  it('emits confirmed when the admin accepts', () => {
    buttonWithText('Sí, aplicar').click();

    expect(fixture.componentInstance.confirmedCount).toBe(1);
    expect(fixture.componentInstance.cancelledCount).toBe(0);
  });

  it('emits cancelled when the admin chooses the safe option', () => {
    buttonWithText('Revisar').click();

    expect(fixture.componentInstance.cancelledCount).toBe(1);
    expect(fixture.componentInstance.confirmedCount).toBe(0);
  });

  it('is an inline alert dialog, not a full-screen modal', () => {
    const question = host.querySelector('[role="alertdialog"]');

    expect(question).not.toBeNull();
    expect(host.querySelector('generic-modal')).toBeNull();
  });

  it('takes the focus on the safe option when it appears', () => {
    fixture.detectChanges();
    TestBed.flushEffects();

    expect(document.activeElement).toBe(buttonWithText('Revisar'));
  });
});
