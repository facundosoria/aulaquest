import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttendanceExitProgress } from '../../../data-access/attendance/attendance-exit.models';
import { AttendanceExitProgressComponent } from './attendance-exit-progress.component';

describe('AttendanceExitProgressComponent', () => {
  let fixture: ComponentFixture<AttendanceExitProgressComponent>;

  async function render(progress: AttendanceExitProgress | undefined): Promise<string> {
    await TestBed.configureTestingModule({
      imports: [AttendanceExitProgressComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(AttendanceExitProgressComponent);
    fixture.componentRef.setInput('progress', progress);
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('shows who got a pass, who left and who is still inside', async () => {
    const text = await render({
      issued: 3,
      redeemed: 1,
      pending: [
        { studentId: 's-2', fullName: 'Bruno Benitez' },
        { studentId: 's-3', fullName: null, email: 'usuario6@example.com' },
      ],
    });

    expect(text).toContain('Con pase');
    expect(text).toContain('Salieron');
    expect(text).toContain('Todavía no pasaron por la salida (2)');
    expect(text).toContain('Bruno Benitez');
    expect(text).toContain('usuario6@example.com');
  });

  it('says nobody is waiting when every pass was scanned', async () => {
    const text = await render({ issued: 2, redeemed: 2, pending: [] });

    expect(text).toContain('Nadie espera para salir');
  });

  it('shows empty counters before the first answer', async () => {
    const text = await render(undefined);

    expect(text).toContain('Nadie espera para salir');
  });
});
