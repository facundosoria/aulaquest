import { ComponentFixture, TestBed } from '@angular/core/testing';

import { AttendanceHelpComponent } from './attendance-help.component';

describe('AttendanceHelpComponent', () => {
  let fixture: ComponentFixture<AttendanceHelpComponent>;
  let host: HTMLElement;

  function render(text: string, label: string): void {
    fixture.componentRef.setInput('text', text);
    fixture.componentRef.setInput('label', label);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AttendanceHelpComponent],
    }).compileComponents();

    fixture = TestBed.createComponent(AttendanceHelpComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  it('renders a button with the accessible label and help glyph', () => {
    render('Explicación de la tabla', 'Ayuda sobre la tabla');

    const button = host.querySelector<HTMLButtonElement>('button.help');
    expect(button).not.toBeNull();
    expect(button?.getAttribute('aria-label')).toBe('Ayuda sobre la tabla');
    expect(button?.getAttribute('type')).toBe('button');

    const glyph = button?.querySelector('.glyph');
    expect(glyph).not.toBeNull();
    expect(glyph?.textContent?.trim()).toBe('?');
    expect(glyph?.getAttribute('aria-hidden')).toBe('true');
  });

  it('passes the text input to generic-tooltip', () => {
    render('Texto detallado del tooltip', 'Ayuda detallada');

    const tooltip = host.querySelector('generic-tooltip');
    expect(tooltip).not.toBeNull();
    expect(tooltip?.getAttribute('position')).toBe('right');
  });
});
