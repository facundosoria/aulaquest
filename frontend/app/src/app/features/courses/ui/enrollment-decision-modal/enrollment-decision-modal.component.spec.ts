import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { EnrollmentDecisionModalComponent } from './enrollment-decision-modal.component';

describe('EnrollmentDecisionModalComponent', () => {
  let fixture: ComponentFixture<EnrollmentDecisionModalComponent>;
  let component: EnrollmentDecisionModalComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EnrollmentDecisionModalComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(EnrollmentDecisionModalComponent);
    component = fixture.componentInstance;
  });

  function setMode(mode: 'approve' | 'reject' | 'withdraw'): void {
    fixture.componentRef.setInput('mode', mode);
    fixture.detectChanges();
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  /** The confirm button is the last one in the actions row. */
  function confirmLabel(): string {
    const buttons = (fixture.nativeElement as HTMLElement).querySelectorAll(
      '.actions generic-button',
    );
    return buttons[buttons.length - 1]?.textContent?.trim() ?? '';
  }

  it('labels the withdrawal decision', () => {
    setMode('withdraw');

    expect(text()).toContain('Dar de baja la matrícula');
    expect(confirmLabel()).toBe('Dar de baja');
  });

  it('keeps the approve and reject labels', () => {
    setMode('approve');
    expect(confirmLabel()).toBe('Aprobar');

    setMode('reject');
    expect(confirmLabel()).toBe('Rechazar');
  });

  it('does not emit a withdrawal without a reason', () => {
    setMode('withdraw');
    let emitted: string | undefined;
    component.confirmed.subscribe(reason => (emitted = reason));

    component.reason.set('   ');
    component.submit(new SubmitEvent('submit'));

    expect(emitted).toBeUndefined();
    expect(component.reasonError()).toBe('El motivo es obligatorio.');
  });

  it('emits the trimmed reason of a withdrawal', () => {
    setMode('withdraw');
    let emitted: string | undefined;
    component.confirmed.subscribe(reason => (emitted = reason));

    component.reason.set('  Abandono de la cursada  ');
    component.submit(new SubmitEvent('submit'));

    expect(emitted).toBe('Abandono de la cursada');
  });
});
