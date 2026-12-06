import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ModerationLinkComponent } from './moderation-link.component';

describe('ModerationLinkComponent', () => {
  let fixture: ComponentFixture<ModerationLinkComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ModerationLinkComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(ModerationLinkComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    host = fixture.nativeElement as HTMLElement;
  });

  it('renders nothing for a reader who may not manage reports', () => {
    fixture.detectChanges();

    expect(host.querySelector('a')).toBeNull();
  });

  it('opens the moderation tray of the cohort for a moderator', () => {
    fixture.componentRef.setInput('canManageReports', true);
    fixture.detectChanges();

    const link = host.querySelector<HTMLAnchorElement>('a');
    expect(link?.textContent?.trim()).toBe('Moderación');
    expect(link?.getAttribute('href')).toBe('/courses/cohort-1/community/moderation');
  });

  it('follows the cohort it is given', () => {
    fixture.componentRef.setInput('canManageReports', true);
    fixture.componentRef.setInput('cohortId', 'cohort-2');
    fixture.detectChanges();

    expect(host.querySelector('a')?.getAttribute('href')).toBe(
      '/courses/cohort-2/community/moderation',
    );
  });
});
