import { type ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { ExternalInvitation } from '../../data-access/models/external-invitations.model';
import { InvitationListComponent } from './invitation-list.component';

const TELEGRAM: ExternalInvitation = {
  course_id: 'course-1',
  course_name: 'Programación II',
  channel: 'TELEGRAM',
  invite_url: 'https://t.me/+curso',
  invited_at: '2026-10-24T11:56:00Z',
};

describe('InvitationListComponent', () => {
  let fixture: ComponentFixture<InvitationListComponent>;

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [InvitationListComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(InvitationListComponent);
  });

  it('shows one card per group with its course, its help and how long ago it came', () => {
    fixture.componentRef.setInput('invitations', [
      TELEGRAM,
      { ...TELEGRAM, channel: 'DISCORD', invite_url: 'https://discord.gg/x', course_name: null },
    ]);
    fixture.componentRef.setInput('now', new Date('2026-10-24T12:00:00Z'));
    fixture.detectChanges();

    const cards = host().querySelectorAll('article');
    expect(cards.length).toBe(2);
    expect(cards[0].textContent).toContain('Grupo de Telegram de Programación II');
    // The help now lives in the tooltip of the "?" mark.
    expect(cards[0].querySelector('.help-mark')?.getAttribute('aria-label')).toContain(
      'solicitud de ingreso',
    );
    expect(cards[0].textContent).toContain('Hace 4 minutos');
    expect(cards[1].textContent).toContain('Servidor de Discord de Tu curso');
    expect(cards[1].querySelector('app-discord-mark')).not.toBeNull();
  });

  it('emits the answer of the invitation that was clicked', () => {
    fixture.componentRef.setInput('invitations', [TELEGRAM]);
    fixture.detectChanges();
    const accepted: ExternalInvitation[] = [];
    const declined: ExternalInvitation[] = [];
    fixture.componentInstance.accepted.subscribe(item => accepted.push(item));
    fixture.componentInstance.declined.subscribe(item => declined.push(item));

    const buttons = host().querySelectorAll<HTMLElement>('.invitation-actions generic-button');
    buttons[0].click();
    buttons[1].click();

    expect(declined).toEqual([TELEGRAM]);
    expect(accepted).toEqual([TELEGRAM]);
  });

  it('disables the buttons of the invitation being answered', () => {
    fixture.componentRef.setInput('invitations', [TELEGRAM]);
    fixture.componentRef.setInput('busyKey', 'course-1:TELEGRAM');
    fixture.detectChanges();

    const buttons = host().querySelectorAll('.invitation-actions button');
    expect([...buttons].every(button => (button as HTMLButtonElement).disabled)).toBe(true);
  });

  it('says there is nothing pending, and offers a retry when the list failed', () => {
    fixture.detectChanges();
    expect(host().textContent).toContain('No tenés invitaciones pendientes');

    fixture.componentRef.setInput('failed', true);
    fixture.detectChanges();
    expect(host().textContent).toContain('No se pudieron cargar tus invitaciones.');
  });
});
