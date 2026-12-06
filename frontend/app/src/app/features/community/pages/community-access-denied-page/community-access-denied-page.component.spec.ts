import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CommunityAccessDeniedPageComponent } from './community-access-denied-page.component';

describe('CommunityAccessDeniedPageComponent', () => {
  let component: CommunityAccessDeniedPageComponent;
  let fixture: ComponentFixture<CommunityAccessDeniedPageComponent>;

  /** Opens the page as the router would, with the cohort and the optional denial reason. */
  async function openPage(reason: string | null): Promise<HTMLElement> {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [CommunityAccessDeniedPageComponent],
      providers: [
        provideRouter([]),
        provideFakeI18n(),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              paramMap: convertToParamMap({ cohortId: 'cohort-1' }),
              queryParamMap: convertToParamMap(reason ? { reason } : {}),
            },
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(CommunityAccessDeniedPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(async () => {
    await openPage(null);
  });

  it('renders access denied state', () => {
    expect(component).toBeTruthy();
    const compiled = fixture.nativeElement as HTMLElement;
    const emptyState = compiled.querySelector('generic-empty-state');
    expect(emptyState).toBeTruthy();
  });

  it('provides a link back to courses', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const actionButton = compiled.querySelector('a[genericbutton]');
    expect(actionButton).toBeTruthy();
    expect(actionButton?.getAttribute('href')).toBe('/courses');
  });

  it('shows the generic text and the courses button without a reason', async () => {
    const el = await openPage(null);

    expect(el.textContent).toContain('community.accessDenied.title');
    expect(el.textContent).not.toContain('community.accessDenied.moderation');
    expect(el.querySelector('a[genericbutton]')?.getAttribute('href')).toBe('/courses');
  });

  it('shows the moderation text and a button back to the community with the moderation reason', async () => {
    const el = await openPage('moderation');

    expect(el.textContent).toContain('community.accessDenied.moderationTitle');
    expect(el.textContent).toContain('community.accessDenied.moderationDescription');
    expect(el.textContent).toContain('community.accessDenied.backToCommunity');
    expect(el.querySelector('a[genericbutton]')?.getAttribute('href')).toBe(
      '/courses/cohort-1/community',
    );
  });
});
