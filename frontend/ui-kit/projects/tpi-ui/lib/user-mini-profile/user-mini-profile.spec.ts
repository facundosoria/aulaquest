import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { GenericUserMiniProfile, GenericUserProfileData } from './user-mini-profile';

const MOCK_USER: GenericUserProfileData = {
  id: 'u-123',
  name: 'Lucía Benítez',
  username: 'lbenitez',
  role: 'Ayudante de cátedra',
  level: 14,
  streak: 8,
  insignia: 'Top Contributor',
  statusText: 'Revisando entregas de la Unidad 3',
  bio: 'Estudiante avanzada de TUP. Interesada en arquitectura frontend y patrones limpios.',
  location: 'Córdoba, Argentina',
  githubUsername: 'luciabenitez',
};

describe('GenericUserMiniProfile', () => {
  let fixture: ComponentFixture<GenericUserMiniProfile>;
  let component: GenericUserMiniProfile;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GenericUserMiniProfile],
    }).compileComponents();

    fixture = TestBed.createComponent(GenericUserMiniProfile);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('user', MOCK_USER);
    fixture.detectChanges();
  });

  it('renders user details and gamification chips in card mode', () => {
    const card = fixture.nativeElement.querySelector('.tpi-user-profile');
    expect(card).toBeTruthy();
    expect(card.getAttribute('data-mode')).toBe('card');

    expect(card.querySelector('.tpi-profile-name')?.textContent).toContain('Lucía Benítez');
    expect(card.querySelector('.tpi-profile-handle')?.textContent).toContain('@lbenitez');
    expect(card.querySelector('.tpi-profile-role')?.textContent).toContain('Ayudante de cátedra');
    expect(card.querySelector('.tpi-profile-bio')?.textContent).toContain('arquitectura frontend');

    // Gamification accessible names
    const stats = card.querySelectorAll('.tpi-stat-chip');
    expect(stats.length).toBeGreaterThanOrEqual(2);
    expect(card.querySelector('[aria-label="Nivel 14"]')).toBeTruthy();
    expect(card.querySelector('[aria-label="Racha de 8 días"]')).toBeTruthy();
  });

  it('renders popover mode with dialog role, heading association and close button', () => {
    fixture.componentRef.setInput('mode', 'popover');
    fixture.detectChanges();

    const dialog = fixture.nativeElement.querySelector('.tpi-user-profile');
    expect(dialog.getAttribute('role')).toBe('dialog');
    expect(dialog.hasAttribute('aria-modal')).toBe(false);
    expect(dialog.getAttribute('aria-labelledby')).toBeTruthy();

    let dismissed = false;
    component.dismiss.subscribe(() => (dismissed = true));

    const closeBtn = dialog.querySelector('.tpi-profile-close') as HTMLButtonElement;
    expect(closeBtn).toBeTruthy();
    closeBtn.click();
    expect(dismissed).toBe(true);
  });

  it('emits dismiss when Escape is pressed in popover mode', () => {
    fixture.componentRef.setInput('mode', 'popover');
    fixture.detectChanges();

    let dismissed = false;
    component.dismiss.subscribe(() => (dismissed = true));

    fixture.nativeElement.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }),
    );
    expect(dismissed).toBe(true);
  });

  it('ignores Escape typed outside the popover, so a modal elsewhere keeps receiving it', () => {
    fixture.componentRef.setInput('mode', 'popover');
    fixture.detectChanges();

    let dismissed = false;
    component.dismiss.subscribe(() => (dismissed = true));

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    expect(dismissed).toBe(false);
  });

  it('renders compact mode with condensed layout', () => {
    fixture.componentRef.setInput('mode', 'compact');
    fixture.componentRef.setInput('actionLabel', 'Ver');
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.tpi-compact-layout')).toBeTruthy();
    expect(fixture.nativeElement.querySelector('.tpi-compact-name')?.textContent).toContain(
      'Lucía Benítez',
    );
    expect(fixture.nativeElement.querySelector('.tpi-compact-handle')?.textContent).toContain(
      '@lbenitez',
    );
  });

  it('emits actionClick when action button is activated', () => {
    fixture.componentRef.setInput('actionLabel', 'Ver perfil');
    fixture.detectChanges();

    let actionUser: GenericUserProfileData | undefined;
    component.actionClick.subscribe(u => (actionUser = u));

    const actionBtn = fixture.nativeElement.querySelector(
      '.tpi-profile-action generic-button button',
    ) as HTMLButtonElement;
    actionBtn.click();

    expect(actionUser).toEqual(MOCK_USER);
  });

  it('lets the consumer rename the close button and the stats group', () => {
    fixture.componentRef.setInput('mode', 'popover');
    fixture.componentRef.setInput('closeLabel', 'Close profile');
    fixture.componentRef.setInput('statsLabel', 'Gamification stats');
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('.tpi-profile-close')?.getAttribute('aria-label')).toBe(
      'Close profile',
    );
    expect(el.querySelector('.tpi-profile-stats')?.getAttribute('aria-label')).toBe(
      'Gamification stats',
    );
  });
});
