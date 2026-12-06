import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n, spanishSubset } from '../../../../core/i18n/i18n-testing';
import type {
  TelegramBindCodeResponse,
  UpdateExternalGroupRequest,
} from '../../data-access/external-groups.model';
import { ExternalGroupsFormComponent } from './external-groups-form.component';

describe('ExternalGroupsFormComponent', () => {
  let fixture: ComponentFixture<ExternalGroupsFormComponent>;
  let component: ExternalGroupsFormComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ExternalGroupsFormComponent],
      providers: [provideFakeI18n(spanishSubset('notifications'))],
    }).compileComponents();

    fixture = TestBed.createComponent(ExternalGroupsFormComponent);
    component = fixture.componentInstance;
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('says it is saving on the button, with no spinner inside it', async () => {
    fixture.componentRef.setInput('saving', false);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(host().textContent).not.toContain('common.actions.saving');

    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(host().textContent).toContain('common.actions.saving');
    expect(host().querySelector('generic-spinner')).toBeNull();
  });

  it('initializes invite and thread fields with provided initial values', async () => {
    fixture.componentRef.setInput('initialTelegramUrl', 'https://t.me/course');
    fixture.componentRef.setInput('initialTelegramThreadId', 12345);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.telegramInviteUrl()).toBe('https://t.me/course');
    expect(component.telegramThreadId()).toBe('12345');
  });

  it('emits payload with telegram fields', async () => {
    let emitted: UpdateExternalGroupRequest | undefined;
    component.saved.subscribe(payload => {
      emitted = payload;
    });

    fixture.componentRef.setInput('initialTelegramUrl', 'https://t.me/course');
    fixture.componentRef.setInput('initialTelegramThreadId', 999);
    fixture.detectChanges();
    await fixture.whenStable();

    component.submit();

    expect(emitted).toEqual({
      telegram_invite_url: 'https://t.me/course',
      telegram_thread_id: 999,
    });
  });

  it('converts empty thread fields to null', async () => {
    let emitted: UpdateExternalGroupRequest | undefined;
    component.saved.subscribe(payload => {
      emitted = payload;
    });

    fixture.componentRef.setInput('initialTelegramThreadId', null);
    fixture.detectChanges();
    await fixture.whenStable();

    component.telegramThreadId.set('  ');
    component.submit();

    expect(emitted?.telegram_thread_id).toBeNull();
  });

  it('does not save a Telegram topic that is not a number, so the saved one is kept', async () => {
    let emitted: UpdateExternalGroupRequest | undefined;
    component.saved.subscribe(payload => {
      emitted = payload;
    });
    fixture.componentRef.setInput('initialTelegramThreadId', 42);
    fixture.detectChanges();
    await fixture.whenStable();

    component.telegramThreadId.set('tema-42');
    component.submit();
    fixture.detectChanges();

    expect(emitted).toBeUndefined();
    expect(component.telegramThreadIdError()).toBe(
      'notifications.externalGroups.telegramThreadIdInvalid',
    );
    expect(host().textContent).toContain('Escribí solo el número del tema');

    component.telegramThreadId.set('43');
    component.submit();
    expect(emitted?.telegram_thread_id).toBe(43);
  });

  it('keeps what the person typed when the saved groups are read again', async () => {
    fixture.componentRef.setInput('initialTelegramUrl', 'https://t.me/course');
    fixture.detectChanges();
    await fixture.whenStable();

    component.telegramInviteUrl.set('https://t.me/new-course');
    fixture.componentRef.setInput('initialTelegramUrl', 'https://t.me/course-2');
    fixture.detectChanges();

    expect(component.telegramInviteUrl()).toBe('https://t.me/new-course');
  });

  it('puts the primary save last, after the secondary actions', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    const actions = [...host().querySelectorAll('.groups-actions generic-button')];
    const labels = actions.map(button => button.textContent?.trim() ?? '');

    expect(labels.length).toBe(3);
    expect(actions.at(-1)?.querySelector('button')?.classList.contains('tpi-btn-primary')).toBe(
      true,
    );
    expect(actions[0]?.querySelector('button')?.classList.contains('tpi-btn-primary')).toBe(false);
  });

  it('emits requestBindCode when clicking generate bind-code button', async () => {
    let requested = false;
    component.requestBindCode.subscribe(() => {
      requested = true;
    });

    fixture.detectChanges();
    await fixture.whenStable();

    const buttons = [...host().querySelectorAll('generic-button')];
    const bindBtn = buttons.find(btn => btn.textContent?.includes('Generar código de vinculación'));
    bindBtn?.dispatchEvent(new Event('click'));

    expect(requested).toBe(true);
  });

  it('displays bind code deep link and expiration when bind response is provided', async () => {
    const bindData: TelegramBindCodeResponse = {
      deep_link: 'https://t.me/tpi_utn_bot?start=secret_bind',
      expires_at: '2026-10-25T21:00:00Z',
    };
    fixture.componentRef.setInput('bind', bindData);
    fixture.detectChanges();
    await fixture.whenStable();

    const link = host().querySelector('.groups-code a');
    expect(link).not.toBeNull();
    // The t.me link opens straight in the Telegram app.
    expect(link?.getAttribute('href')).toBe('tg://resolve?domain=tpi_utn_bot&start=secret_bind');
    // The expiry is shown with the platform's date format and zone, never as the raw ISO text.
    expect(host().textContent).not.toContain(bindData.expires_at);
    expect(host().textContent).toContain('25/10/2026 18:00');
  });
});
