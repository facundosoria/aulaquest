import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GroupInvitation, MessageRequest } from '../../data-access/chat.models';
import { ChatPanelRequestsComponent } from './chat-panel-requests.component';

const INVITATION: GroupInvitation = {
  invitationId: 'inv-1',
  channelId: 'fg-1',
  groupTitle: 'Estudio',
  inviterId: 'bruno',
  inviterName: 'Bruno Díaz',
  invitedAt: '2026-10-23T12:00:00Z',
};

function request(
  requestId: string,
  requesterName: string | null,
  preview: string | null,
): MessageRequest {
  return {
    requestId,
    channelId: `room-${requestId}`,
    requesterId: 'ana',
    requesterName,
    requesterRole: 'STUDENT',
    preview,
    requestedAt: '2026-10-23T12:00:00Z',
    folder: 'INBOX',
    sharedCourses: [],
  };
}

describe('ChatPanelRequestsComponent', () => {
  let fixture: ComponentFixture<ChatPanelRequestsComponent>;

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const rows = (): HTMLElement[] => Array.from(element().querySelectorAll<HTMLElement>('.request'));
  const button = (row: HTMLElement, selector: string): HTMLButtonElement | null => {
    const host = row.querySelector<HTMLElement>(selector);
    if (host instanceof HTMLButtonElement) return host;
    return host?.querySelector<HTMLButtonElement>('button') ?? null;
  };

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatPanelRequestsComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatPanelRequestsComponent);
    fixture.componentRef.setInput('invitations', [INVITATION]);
    fixture.componentRef.setInput('requests', [
      request('r-1', 'Ana Gómez', 'Hola, ¿me pasás el apunte?'),
      request('r-2', null, null),
    ]);
    fixture.componentRef.setInput('spamCount', 2);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
  });

  it('heads the received requests with how many are new and lists invitations and requests', () => {
    expect(element().querySelector('.requests-heading-label')?.textContent?.trim()).toBe(
      'Solicitudes pendientes',
    );
    expect(element().querySelector('.requests-heading-new')?.textContent?.trim()).toBe('3 nuevas');
    expect(rows().map(row => row.querySelector('.request-text')?.textContent?.trim())).toEqual([
      'Te invitó a Estudio',
      'Hola, ¿me pasás el apunte?',
      'Quiere enviarte un mensaje',
    ]);
    expect(rows()[2].querySelector('.request-name')?.textContent?.trim()).toBe('Alguien');
  });

  it('offers Recibidas and SPAM, with how many wait in SPAM, and emits the folder picked', () => {
    const picked = vi.fn();
    fixture.componentInstance.folderChange.subscribe(picked);
    const folders = Array.from(element().querySelectorAll<HTMLButtonElement>('.folder-chip'));

    expect(folders.map(folder => folder.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
      'Recibidas',
      'SPAM 2',
    ]);
    folders[1].click();

    expect(picked).toHaveBeenCalledWith('SPAM');
  });

  it('says the requests could not be read, with a retry, instead of saying there are none', () => {
    fixture.componentRef.setInput('invitations', []);
    fixture.componentRef.setInput('requests', []);
    fixture.componentRef.setInput('failed', true);
    const retry = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);
    fixture.detectChanges();

    expect(element().textContent).toContain('No pudimos leer tus solicitudes');
    expect(element().textContent).not.toContain('No tenés solicitudes');
    element().querySelector<HTMLElement>('.requests-failed button')?.click();
    expect(retry).toHaveBeenCalledTimes(1);
  });

  it('keeps listing what it has when a later read failed', () => {
    fixture.componentRef.setInput('failed', true);
    fixture.detectChanges();

    expect(element().textContent).toContain('No pudimos leer tus solicitudes');
    expect(rows()).toHaveLength(3);
  });

  it('says nothing about failing when the requests were read', () => {
    expect(element().textContent).not.toContain('No pudimos leer tus solicitudes');
  });

  it('keeps the invitations out of SPAM', () => {
    fixture.componentRef.setInput('folder', 'SPAM');
    fixture.detectChanges();

    expect(rows()).toHaveLength(2);
    expect(element().textContent).not.toContain('Te invitó a Estudio');
  });

  it('emits the invitation or the request the person answers', () => {
    const acceptedInvitation = vi.fn();
    const declinedRequest = vi.fn();
    fixture.componentInstance.acceptInvitation.subscribe(acceptedInvitation);
    fixture.componentInstance.declineRequest.subscribe(declinedRequest);

    button(rows()[0], '.request-accept')?.click();
    button(rows()[1], '.request-decline')?.click();

    expect(acceptedInvitation).toHaveBeenCalledWith(INVITATION);
    expect(declinedRequest).toHaveBeenCalledWith(expect.objectContaining({ requestId: 'r-1' }));
  });

  it('puts decline before accept in every row', () => {
    for (const row of rows()) {
      const order = Array.from(row.querySelectorAll('.request-actions button')).map(item =>
        item.classList.contains('request-decline') ? 'decline' : 'accept',
      );

      expect(order).toEqual(['decline', 'accept']);
    }
  });

  it('names who is being answered in the accessible name of each button', () => {
    const label = (row: HTMLElement, selector: string): string | null | undefined =>
      button(row, selector)?.getAttribute('aria-label');

    expect(label(rows()[0], '.request-accept')).toBe('Aceptar invitación de Bruno Díaz');
    expect(label(rows()[0], '.request-decline')).toBe('Rechazar invitación de Bruno Díaz');
    expect(label(rows()[1], '.request-accept')).toBe('Aceptar solicitud de Ana Gómez');
    expect(label(rows()[1], '.request-decline')).toBe('Rechazar solicitud de Ana Gómez');
    expect(label(rows()[2], '.request-accept')).toBe('Aceptar solicitud de Alguien');
  });

  it('holds the buttons of an answer in flight', () => {
    fixture.componentRef.setInput('pendingIds', new Set(['r-1']));
    fixture.detectChanges();

    expect(button(rows()[1], '.request-accept')?.disabled).toBe(true);
    expect(button(rows()[1], '.request-decline')?.disabled).toBe(true);
    expect(button(rows()[0], '.request-accept')?.disabled).toBe(false);
  });

  it('says there is nothing to answer when the folder is empty', () => {
    fixture.componentRef.setInput('invitations', []);
    fixture.componentRef.setInput('requests', []);
    fixture.detectChanges();

    expect(element().querySelector('.requests-heading-new')?.textContent?.trim()).toBe('0 nuevas');
    expect(element().textContent).toContain('No tenés solicitudes');
  });
});
