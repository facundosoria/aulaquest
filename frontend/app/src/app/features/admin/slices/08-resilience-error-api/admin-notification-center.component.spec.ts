import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AdminErrorNotificationService } from './data-access/admin-error-notification.service';
import { ERROR_API_FIXTURES } from './data-access/error-api.fixtures';
import { AdminNotificationCenterComponent } from './admin-notification-center.component';

describe('AdminNotificationCenterComponent', () => {
  let fixture: ComponentFixture<AdminNotificationCenterComponent>;
  let notificationService: AdminErrorNotificationService;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AdminNotificationCenterComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(AdminNotificationCenterComponent);
    notificationService = TestBed.inject(AdminErrorNotificationService);
    fixture.detectChanges();
  });

  it('renders the notifications held by AdminErrorNotificationService', () => {
    const rootElement = fixture.nativeElement as HTMLElement;
    expect(rootElement.querySelectorAll('generic-callout').length).toBe(0);

    notificationService.showError(ERROR_API_FIXTURES.conflict);
    fixture.detectChanges();

    expect(rootElement.querySelectorAll('generic-callout').length).toBe(1);
    expect(rootElement.querySelector('.banner-message')?.textContent).toContain(
      ERROR_API_FIXTURES.conflict.message,
    );
  });

  it('removes the notification from the service when the banner emits dismissed', () => {
    notificationService.showError(ERROR_API_FIXTURES.conflict);
    notificationService.showError(ERROR_API_FIXTURES.badRequest);
    fixture.detectChanges();

    const rootElement = fixture.nativeElement as HTMLElement;
    rootElement.querySelector<HTMLElement>('.banner-dismiss')?.click();
    fixture.detectChanges();

    expect(notificationService.notifications().length).toBe(1);
    expect(notificationService.notifications()[0]?.status).toBe(400);
    expect(rootElement.querySelectorAll('generic-callout').length).toBe(1);
  });
});
