import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TeamChipMember } from '../course-team-chips/course-team-chips.component';
import { CourseTeamAvatarsComponent } from './course-team-avatars.component';

describe('CourseTeamAvatarsComponent', () => {
  let fixture: ComponentFixture<CourseTeamAvatarsComponent>;
  let host: HTMLElement;

  function render(members: readonly TeamChipMember[] = []): void {
    fixture.componentRef.setInput('members', members);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CourseTeamAvatarsComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CourseTeamAvatarsComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  it('renders stacked initials and summary for up to 2 teachers', () => {
    render([
      { name: 'Ana Rossi', role: 'Titular' },
      { name: 'Beto Gomez', email: 'usuario34@example.com' },
    ]);

    const avatars = host.querySelectorAll('.avatar');
    expect(avatars.length).toBe(2);
    expect(avatars[0].textContent?.trim()).toBe('A');
    expect(avatars[1].textContent?.trim()).toBe('B');

    const summary = host.querySelector('.team-summary');
    expect(summary?.textContent?.trim()).toBe('Ana Rossi, Beto Gomez');

    const hiddenAria = host.querySelector('.visually-hidden');
    expect(hiddenAria?.textContent).toContain('Ana Rossi, Beto Gomez');
  });

  it('renders up to 3 avatars and displays rest count in summary (+N) when more than 2 teachers', () => {
    render([
      { name: 'Carlos Diaz' },
      { name: 'Daniela Lopez' },
      { name: 'Esteban Quito' },
      { name: 'Florencia Velez' },
    ]);

    // Maximum 3 avatars rendered
    const avatars = host.querySelectorAll('.avatar');
    expect(avatars.length).toBe(3);
    expect(avatars[0].textContent?.trim()).toBe('C');
    expect(avatars[1].textContent?.trim()).toBe('D');
    expect(avatars[2].textContent?.trim()).toBe('E');

    // Summary has first 2 names + remainder
    const summary = host.querySelector('.team-summary');
    expect(summary?.textContent?.trim()).toBe('Carlos Diaz, Daniela Lopez +2');

    // Accessibility string has full list
    const hiddenAria = host.querySelector('.visually-hidden');
    expect(hiddenAria?.textContent).toContain(
      'Carlos Diaz, Daniela Lopez, Esteban Quito, Florencia Velez',
    );
  });

  it('highlights current user avatar with is-current-user class', () => {
    render([
      { name: 'Juan Perez', isCurrentUser: true },
      { name: 'Maria Gomez', isCurrentUser: false },
    ]);

    const avatars = host.querySelectorAll('.avatar');
    expect(avatars[0].classList.contains('is-current-user')).toBe(true);
    expect(avatars[1].classList.contains('is-current-user')).toBe(false);
  });

  it('handles empty members array gracefully', () => {
    render([]);

    const avatars = host.querySelectorAll('.avatar');
    expect(avatars.length).toBe(0);

    const summary = host.querySelector('.team-summary');
    expect(summary?.textContent?.trim()).toBe('');
  });
});
