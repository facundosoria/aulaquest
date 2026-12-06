import { ComponentFixture, TestBed } from '@angular/core/testing';

import { AttendanceStatusColor } from '../../../data-access/attendance/attendance.models';
import { AttendanceStatusChipComponent } from './attendance-status-chip.component';

describe('AttendanceStatusChipComponent', () => {
  let fixture: ComponentFixture<AttendanceStatusChipComponent>;
  let host: HTMLElement;

  function render(letter: string, color: AttendanceStatusColor, name = ''): void {
    fixture.componentRef.setInput('letter', letter);
    fixture.componentRef.setInput('color', color);
    fixture.componentRef.setInput('name', name);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AttendanceStatusChipComponent],
    }).compileComponents();

    fixture = TestBed.createComponent(AttendanceStatusChipComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  it('renders the letter with correct colors for GREEN status', () => {
    render('P', 'GREEN');

    const chip = host.querySelector<HTMLElement>('.chip');
    expect(chip).not.toBeNull();
    expect(chip?.classList.contains('with-name')).toBe(false);
    expect(chip?.querySelector('.letter')?.textContent?.trim()).toBe('P');
    expect(chip?.querySelector('.name')).toBeNull();
    expect(chip?.style.background).toBe('rgb(21, 128, 61)'); // #15803d
    expect(chip?.style.color).toBe('rgb(255, 255, 255)'); // #ffffff
  });

  it('renders chip with optional name when provided', () => {
    render('A', 'RED', 'Ausente');

    const chip = host.querySelector<HTMLElement>('.chip');
    expect(chip).not.toBeNull();
    expect(chip?.classList.contains('with-name')).toBe(true);
    expect(chip?.querySelector('.letter')?.textContent?.trim()).toBe('A');
    expect(chip?.querySelector('.name')?.textContent?.trim()).toBe('Ausente');
    expect(chip?.style.background).toBe('rgb(185, 28, 28)'); // #b91c1c
  });

  it('correctly maps all available color options', () => {
    const cases: { color: AttendanceStatusColor; bgRgb: string; textRgb: string }[] = [
      { color: 'AMBER', bgRgb: 'rgb(250, 204, 21)', textRgb: 'rgb(31, 31, 31)' },
      { color: 'ORANGE', bgRgb: 'rgb(194, 65, 12)', textRgb: 'rgb(255, 255, 255)' },
      { color: 'BLUE', bgRgb: 'rgb(29, 78, 216)', textRgb: 'rgb(255, 255, 255)' },
      { color: 'VIOLET', bgRgb: 'rgb(126, 34, 206)', textRgb: 'rgb(255, 255, 255)' },
      { color: 'GRAY', bgRgb: 'rgb(75, 85, 99)', textRgb: 'rgb(255, 255, 255)' },
    ];

    for (const testCase of cases) {
      render('X', testCase.color);
      const chip = host.querySelector<HTMLElement>('.chip');
      expect(chip?.style.background).toBe(testCase.bgRgb);
      expect(chip?.style.color).toBe(testCase.textRgb);
    }
  });
});
