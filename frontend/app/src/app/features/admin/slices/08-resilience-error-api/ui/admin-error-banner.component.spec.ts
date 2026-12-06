import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericCallout } from '@2026-p4-fe/ui';

import { provideFakeI18n, spanishSubset } from '../../../../../core/i18n/i18n-testing';
import { AdminNotification } from '../data-access/error-api.model';
import { AdminErrorBannerComponent } from './admin-error-banner.component';

function buildNotification(overrides: Partial<AdminNotification> = {}): AdminNotification {
  return {
    id: 'notification-1',
    type: 'error',
    title: 'Bad Request',
    message: 'Invalid parameter value',
    status: 400,
    timestamp: '2026-09-22T00:00:00Z',
    ...overrides,
  };
}

describe('AdminErrorBannerComponent', () => {
  let fixture: ComponentFixture<AdminErrorBannerComponent>;
  let component: AdminErrorBannerComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AdminErrorBannerComponent],
      providers: [provideFakeI18n(spanishSubset('admin'))],
    }).compileComponents();

    fixture = TestBed.createComponent(AdminErrorBannerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('notifications', []);
    fixture.detectChanges();
  });

  it('renders the live region without callouts when there are no notifications', () => {
    const rootElement = fixture.nativeElement as HTMLElement;

    expect(rootElement.querySelector('.admin-error-banner')).toBeTruthy();
    expect(rootElement.querySelectorAll('generic-callout').length).toBe(0);
  });

  it('maps every notification type to its GenericCallout tone', () => {
    expect(component.toneByType).toEqual({
      error: 'danger',
      warning: 'warning',
      success: 'success',
      info: 'info',
    });
  });

  it('renders one callout per notification with the mapped tone, title and message', () => {
    fixture.componentRef.setInput('notifications', [
      buildNotification({ id: 'n-error', type: 'error', title: 'Conflict' }),
      buildNotification({ id: 'n-warning', type: 'warning', title: 'Warning' }),
      buildNotification({ id: 'n-success', type: 'success', title: 'Saved' }),
      buildNotification({ id: 'n-info', type: 'info', title: 'Information' }),
    ]);
    fixture.detectChanges();

    const callouts = fixture.debugElement
      .queryAll(By.directive(GenericCallout))
      .map(debugElement => debugElement.componentInstance as GenericCallout);

    expect(callouts.map(callout => callout.tone())).toEqual([
      'danger',
      'warning',
      'success',
      'info',
    ]);
    expect(callouts.map(callout => callout.title())).toEqual([
      'Conflict',
      'Warning',
      'Saved',
      'Information',
    ]);

    const messages = (fixture.nativeElement as HTMLElement).querySelectorAll('.banner-message');
    expect(messages[0]?.textContent).toContain('Invalid parameter value');
  });

  it('emits the notification id when the dismiss button is clicked', () => {
    const emittedIds: string[] = [];
    component.dismissed.subscribe(id => emittedIds.push(id));
    fixture.componentRef.setInput('notifications', [
      buildNotification({ id: 'n-first' }),
      buildNotification({ id: 'n-second', title: 'Conflict' }),
    ]);
    fixture.detectChanges();

    const dismissButtons = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
      '.banner-dismiss',
    );
    dismissButtons[1]?.click();

    expect(emittedIds).toEqual(['n-second']);
    expect(dismissButtons[1]?.querySelector('button')?.getAttribute('aria-label')).toBe(
      'Descartar Conflict',
    );
  });
});
