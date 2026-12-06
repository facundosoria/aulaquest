import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericQrCode } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttendanceExitProjectorComponent } from './attendance-exit-projector.component';

describe('AttendanceExitProjectorComponent', () => {
  let fixture: ComponentFixture<AttendanceExitProjectorComponent>;

  async function render(slug: string | null): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [AttendanceExitProjectorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(AttendanceExitProjectorComponent);
    fixture.componentRef.setInput('classId', 'class-1');
    fixture.componentRef.setInput('organizationSlug', slug);
    fixture.componentRef.setInput('issued', 5);
    fixture.componentRef.setInput('redeemed', 2);
    fixture.detectChanges();
  }

  function qrValue(): string | null {
    const node = fixture.debugElement.query(By.directive(GenericQrCode));
    return node ? (node.componentInstance as GenericQrCode).value() : null;
  }

  it('shows only the code students scan to open their own pass, and the counters', async () => {
    await render('utn');

    expect(qrValue()).toBe(`${window.location.origin}/o/utn/attendance/exit/class-1`);
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Escaneá para ver tu pase de salida');
    expect(text).toContain('5');
    expect(text).toContain('2');
    expect(text).not.toContain('scanner');
  });

  it('shows no code without the organization of the class', async () => {
    await render(null);

    expect(qrValue()).toBeNull();
  });
});
