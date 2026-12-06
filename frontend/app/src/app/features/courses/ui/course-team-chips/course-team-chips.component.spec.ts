import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseTeamChipsComponent, TeamChipMember } from './course-team-chips.component';

describe('CourseTeamChipsComponent', () => {
  let fixture: ComponentFixture<CourseTeamChipsComponent>;
  let host: HTMLElement;

  function render(members: TeamChipMember[], showLabel = true): void {
    fixture.componentRef.setInput('members', members);
    fixture.componentRef.setInput('showLabel', showLabel);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CourseTeamChipsComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CourseTeamChipsComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  it('renders a chip per teacher with initial, name and role', () => {
    render([
      { name: 'Ana Pérez', role: 'Titular' },
      { name: '', email: 'usuario34@example.com' },
    ]);

    const chips = host.querySelectorAll('.prof-chip');
    expect(chips.length).toBe(2);
    expect(chips[0].querySelector('.prof-avatar')?.textContent?.trim()).toBe('A');
    expect(chips[0].textContent).toContain('(Titular)');
    expect(chips[1].textContent).toContain('usuario34@example.com');
  });

  it('marks the current user', () => {
    render([{ name: 'Ana', isCurrentUser: true }]);

    const chip = host.querySelector('.prof-chip');
    expect(chip?.classList).toContain('is-current-user');
    expect(chip?.querySelector('.you-badge')).not.toBeNull();
  });

  it('hides the caption when asked', () => {
    render([{ name: 'Ana' }], true);
    expect(host.querySelector('.team-label')).not.toBeNull();

    render([{ name: 'Ana' }], false);
    expect(host.querySelector('.team-label')).toBeNull();
  });
});
