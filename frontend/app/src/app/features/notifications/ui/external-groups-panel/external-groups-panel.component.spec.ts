import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import type {
  ExternalGroupView,
  TelegramBindCodeResponse,
  UpdateExternalGroupRequest,
} from '../../data-access/external-groups.model';
import { ExternalGroupsService } from '../../data-access/services/external-groups.service';
import { ExternalGroupsPanelComponent } from './external-groups-panel.component';

const readyView: ExternalGroupView = {
  telegram_join_url: 'https://t.me/piv',
  discord_join_url: 'https://discord.gg/piv',
  telegram_ready: true,
  discord_ready: true,
  discord_bot_ready: true,
  status: 'ACTIVE',
};

const closedView: ExternalGroupView = {
  telegram_join_url: 'https://t.me/piv',
  discord_join_url: 'https://discord.gg/piv',
  telegram_ready: true,
  discord_ready: true,
  discord_bot_ready: true,
  status: 'CLOSED',
  closed_at: '2026-10-19T20:00:00Z',
  closed_by: 'docente-1',
};

describe('ExternalGroupsPanelComponent', () => {
  let fixture: ComponentFixture<ExternalGroupsPanelComponent>;
  let component: ExternalGroupsPanelComponent;
  const view = signal<ExternalGroupView | undefined>(readyView);
  let readFailure: unknown = undefined;
  const reading = signal(false);
  const bind: TelegramBindCodeResponse = {
    deep_link: 'https://t.me/tpi_bot?start=abc',
    expires_at: '2026-10-08T12:00:00Z',
  };
  let reloadSpy = vi.fn();
  let closeCampaignSpy = vi.fn();
  let reopenCampaignSpy = vi.fn();
  let purgeSpy = vi.fn();
  let issueDiscordInviteSpy = vi.fn();
  let confirmDiscordInviteSpy = vi.fn();
  let toastSpy = {
    show: vi.fn(),
    success: vi.fn(),
    error: vi.fn(),
  };

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  async function create(canConfigure: boolean): Promise<void> {
    fixture = TestBed.createComponent(ExternalGroupsPanelComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.componentRef.setInput('canConfigure', canConfigure);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  beforeEach(async () => {
    view.set(readyView);
    readFailure = undefined;
    reading.set(false);
    reloadSpy = vi.fn();
    closeCampaignSpy = vi.fn().mockReturnValue(of(closedView));
    reopenCampaignSpy = vi.fn().mockReturnValue(of(readyView));
    purgeSpy = vi.fn().mockReturnValue(of(readyView));
    issueDiscordInviteSpy = vi.fn().mockReturnValue(
      of({
        invite_url: 'https://discord.com/oauth2/authorize?state=s1',
        expires_at: '2026-10-25T12:00:00Z',
      }),
    );
    confirmDiscordInviteSpy = vi.fn().mockReturnValue(of(readyView));
    toastSpy = {
      show: vi.fn(),
      success: vi.fn(),
      error: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [ExternalGroupsPanelComponent],
      providers: [
        provideSpanishI18n(),
        { provide: ToastService, useValue: toastSpy },
        {
          provide: ExternalGroupsService,
          useValue: {
            watch: (): {
              value: () => ExternalGroupView | undefined;
              hasValue: () => boolean;
              isLoading: () => boolean;
              error: () => unknown;
              reload: () => void;
            } => ({
              // Like an Angular resource: reading the value of one that failed throws.
              value: (): ExternalGroupView | undefined => {
                if (readFailure) throw new Error('The resource is in error');
                return view();
              },
              hasValue: (): boolean => !readFailure && view() !== undefined,
              isLoading: (): boolean => reading(),
              error: (): unknown => readFailure,
              reload: (): void => {
                reloadSpy();
              },
            }),
            save: (): Observable<ExternalGroupView> => of(readyView),
            createBindCode: (): Observable<TelegramBindCodeResponse> => of(bind),
            issueDiscordInvite: issueDiscordInviteSpy,
            confirmDiscordInvite: confirmDiscordInviteSpy,
            listDiscordChannels: (): Observable<{ channels: [] }> => of({ channels: [] }),
            closeCampaign: closeCampaignSpy,
            reopenCampaign: reopenCampaignSpy,
            purge: purgeSpy,
          },
        },
      ],
    }).compileComponents();
  });

  it('shows the load error, and does not break, when reading the groups is forbidden', async () => {
    readFailure = { status: 403 };

    await create(true);

    expect(host().textContent).toContain('No se pudieron cargar los grupos del curso');
    expect(component.groupStatus()).toBe('ACTIVE');
    expect(component.isCampaignClosed()).toBe(false);
    expect(component.hasActiveChannels()).toBe(false);
    expect(component.telegramJoinUrl()).toBeNull();
    expect(component.discordJoinUrl()).toBeNull();
  });

  it('shows only the ready join links to a student', async () => {
    await create(false);

    const links = [...host().querySelectorAll('a')];
    expect(links.map(link => link.textContent?.trim())).toEqual([
      'Unirme a Telegram',
      'Unirme a Discord',
    ]);
    for (const link of links) {
      expect(link.getAttribute('target')).toBe('_blank');
      expect(link.getAttribute('rel')).toBe('noopener noreferrer');
    }
    expect(host().querySelector('generic-input')).toBeNull();
    expect(host().textContent).not.toContain('Invitar bot a Discord');
  });

  it('hides a join link when that network is not ready', async () => {
    view.set({ ...readyView, telegram_ready: false, discord_ready: false });
    await create(false);

    expect(host().querySelector('a')).toBeNull();
  });

  it('lets a docente edit the Telegram invite URL, save, and open the bind link', async () => {
    await create(true);

    expect(host().textContent).toContain('Bot de Telegram');
    expect(host().textContent).toContain('Enlace para que entren los alumnos');
    expect(host().textContent).toContain('Tema de avisos');
    expect(host().textContent).toContain('Configurar los bots del curso');
    expect(host().textContent).toContain('Guardar grupos');
    expect(host().textContent).toContain('Actualizar estado');

    const bindButton = [...host().querySelectorAll('button, generic-button')].find(element =>
      element.textContent?.includes('Generar código de vinculación'),
    );
    bindButton?.dispatchEvent(new Event('click'));
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const deepLink = [...host().querySelectorAll('a')].find(link =>
      link.textContent?.includes('Vincular bot de Telegram'),
    );
    expect(deepLink?.getAttribute('href')).toBe('tg://resolve?domain=tpi_bot&start=abc');
    expect(deepLink?.getAttribute('target')).toBeNull();
  });

  it('sends the Telegram fields when the form is saved', async () => {
    let payload: UpdateExternalGroupRequest | undefined;
    const service = TestBed.inject(ExternalGroupsService);
    service.save = (courseId, update): Observable<ExternalGroupView> => {
      expect(courseId).toBe('course-1');
      payload = update;
      return of(readyView);
    };

    await create(true);
    const form = host().querySelector('form');
    form?.dispatchEvent(new Event('submit'));
    fixture.detectChanges();

    expect(payload).toEqual({
      telegram_invite_url: 'https://t.me/piv',
      telegram_thread_id: null,
    });
  });

  it('tells a failed save once, in a callout next to the form', async () => {
    const service = TestBed.inject(ExternalGroupsService);
    service.save = (): Observable<ExternalGroupView> => throwError(() => new Error('down'));

    await create(true);
    host().querySelector('form')?.dispatchEvent(new Event('submit'));
    fixture.detectChanges();

    const callout = host().querySelector('generic-callout[tone="danger"]:last-of-type');
    expect(host().textContent).toContain('No se pudieron guardar los grupos.');
    expect(callout).not.toBeNull();
    expect(toastSpy.show).not.toHaveBeenCalled();
    expect(component.saving()).toBe(false);
  });

  it('keeps the form, and what is typed in it, while the groups are read again', async () => {
    await create(true);
    const form = (): Element | null => host().querySelector('app-external-groups-form');
    expect(form()).not.toBeNull();

    reading.set(true);
    fixture.detectChanges();

    expect(form()).not.toBeNull();
    expect(form()?.getAttribute('aria-busy')).toBe('true');
    expect(host().querySelector('generic-spinner')).toBeNull();
  });

  it('renders ACTIVE badge when campaign is active and CLOSED badge when closed', async () => {
    view.set(readyView);
    await create(true);

    expect(host().textContent).toContain('Campaña activa');
    expect(host().textContent).not.toContain('Campaña cerrada');

    view.set(closedView);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(host().textContent).toContain('Campaña cerrada');
    expect(host().textContent).toContain('La campaña está pausada');
  });

  it('shows close campaign button only when docente can configure, campaign is active, and channels exist', async () => {
    view.set(readyView);
    await create(false);
    expect(host().textContent).not.toContain('Cerrar campaña');

    await create(true);
    expect(host().textContent).toContain('Cerrar campaña');

    view.set(closedView);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(host().textContent).not.toContain('Cerrar campaña');

    view.set({ ...readyView, telegram_ready: false, discord_ready: false });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(host().textContent).not.toContain('Cerrar campaña');
  });

  it('opens confirmation modal when clicking close campaign button', async () => {
    await create(true);

    const closeBtn = [...host().querySelectorAll('generic-button')].find(element =>
      element.textContent?.includes('Cerrar campaña'),
    );
    expect(closeBtn).toBeDefined();
    closeBtn?.dispatchEvent(new Event('click'));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.confirmCloseOpen()).toBe(true);
    const modal = host().querySelector('generic-confirm-modal');
    expect(modal).not.toBeNull();
    expect(host().textContent).toContain('¿Pausar campaña de notificaciones?');
  });

  it('calls closeCampaign on confirmation, reloads resource and shows success toast', async () => {
    await create(true);

    component.confirmCloseOpen.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    component.onConfirmCloseCampaign();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(closeCampaignSpy).toHaveBeenCalledWith('course-1');
    expect(reloadSpy).toHaveBeenCalled();
    expect(toastSpy.show).toHaveBeenCalledWith(
      'success',
      'Campaña de notificaciones cerrada con éxito.',
    );
    expect(component.confirmCloseOpen()).toBe(false);
  });

  it('reopens a closed campaign from the header', async () => {
    view.set(closedView);
    await create(true);

    const reopenBtn = [...host().querySelectorAll('generic-button')].find(element =>
      element.textContent?.includes('Reabrir campaña'),
    );
    expect(reopenBtn).toBeDefined();
    reopenBtn?.dispatchEvent(new Event('click'));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(reopenCampaignSpy).toHaveBeenCalledWith('course-1');
    expect(reloadSpy).toHaveBeenCalled();
  });

  it('opens the purge modal and purges on confirm', async () => {
    view.set(closedView);
    await create(true);

    const purgeBtn = [...host().querySelectorAll('generic-button')].find(element =>
      element.textContent?.includes('Borrar configuración'),
    );
    purgeBtn?.dispatchEvent(new Event('click'));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.confirmPurgeOpen()).toBe(true);
    component.onConfirmPurge();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(purgeSpy).toHaveBeenCalledWith('course-1');
    expect(reloadSpy).toHaveBeenCalled();
    expect(component.confirmPurgeOpen()).toBe(false);
  });

  it('opens Discord authorize and confirms the pasted return URL', async () => {
    const open = vi.spyOn(window, 'open').mockReturnValue(null);
    await create(true);

    component.requestDiscordInvite();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(issueDiscordInviteSpy).toHaveBeenCalledWith('course-1');
    expect(open).toHaveBeenCalled();
    expect(component.discordReturnOpen()).toBe(true);

    component.confirmDiscordReturn(
      'https://app.example/cb?state=s1&code=c1&guild_id=123456789012345678',
    );
    fixture.detectChanges();
    await fixture.whenStable();

    expect(confirmDiscordInviteSpy).toHaveBeenCalledWith('course-1', {
      state: 's1',
      code: 'c1',
      guild_id: '123456789012345678',
    });
    expect(component.discordReturnOpen()).toBe(false);
    open.mockRestore();
  });
});
