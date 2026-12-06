import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ParticipantSummaryComponent } from './participant-summary.component';

describe('ParticipantSummaryComponent', () => {
  let fixture: ComponentFixture<ParticipantSummaryComponent>;
  let host: HTMLElement;

  function render(name: string, email: string, studentNumber?: string | null): void {
    fixture.componentRef.setInput('name', name);
    fixture.componentRef.setInput('email', email);
    fixture.componentRef.setInput('studentNumber', studentNumber);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ParticipantSummaryComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ParticipantSummaryComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  it('renders student name and email', () => {
    render('Juan Pérez', 'usuario104@example.com');

    const nameEl = host.querySelector('.participant-full-name');
    expect(nameEl?.textContent?.trim()).toBe('Juan Pérez');

    const emailEl = host.querySelector('.participant-email');
    expect(emailEl?.textContent?.trim()).toBe('(usuario104@example.com)');

    const legajoEl = host.querySelector('.participant-legajo');
    expect(legajoEl).toBeNull();
  });

  it('renders studentNumber legajo row when provided', () => {
    render('María Gómez', 'usuario105@example.com', '12345');

    const legajoEl = host.querySelector('.participant-legajo');
    expect(legajoEl).not.toBeNull();
    expect(legajoEl?.textContent).toContain('12345');
  });

  it('omits studentNumber legajo row when studentNumber is null or empty', () => {
    render('Lucas Silva', 'usuario106@example.com', null);
    expect(host.querySelector('.participant-legajo')).toBeNull();

    render('Lucas Silva', 'usuario106@example.com', '');
    expect(host.querySelector('.participant-legajo')).toBeNull();
  });
});
