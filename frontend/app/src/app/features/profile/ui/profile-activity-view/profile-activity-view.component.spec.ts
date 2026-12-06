import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ProfileActivityViewComponent, hasAccessActivity } from './profile-activity-view.component';

describe('ProfileActivityViewComponent', () => {
  let fixture: ComponentFixture<ProfileActivityViewComponent>;
  let host: HTMLElement;

  function render(lastAccessAt: string | null, firstAccessAt: string | null): void {
    TestBed.configureTestingModule({
      imports: [ProfileActivityViewComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ProfileActivityViewComponent);
    fixture.componentRef.setInput('details', { lastAccessAt, firstAccessAt });
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
  }

  it('shows the last access and the first one', () => {
    render('2026-10-09T00:19:00Z', '2026-10-04T20:22:00Z');

    expect(host.querySelectorAll('.detail-item').length).toBe(2);
    expect(host.textContent).toContain('Último acceso');
  });

  it('draws nothing when the account never signed in', () => {
    render(null, null);

    expect(host.querySelector('.details-grid')).toBeNull();
  });

  it('has no control of any kind', () => {
    render('2026-10-09T00:19:00Z', '2026-10-04T20:22:00Z');

    expect(host.querySelector('button, a, input')).toBeNull();
  });

  describe('hasAccessActivity', () => {
    it('is true with at least one readable date', () => {
      expect(hasAccessActivity({ lastAccessAt: '2026-10-09T00:19:00Z', firstAccessAt: null })).toBe(
        true,
      );
      expect(hasAccessActivity({ lastAccessAt: null, firstAccessAt: '2026-10-04T20:22:00Z' })).toBe(
        true,
      );
    });

    it('is false with none, or with text that is not a date', () => {
      expect(hasAccessActivity({ lastAccessAt: null, firstAccessAt: null })).toBe(false);
      expect(hasAccessActivity({ lastAccessAt: 'never', firstAccessAt: null })).toBe(false);
    });
  });
});
