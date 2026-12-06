import '@angular/compiler';
import { OverlayContainer } from '@angular/cdk/overlay';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { EMPTY, Observable } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MiniProfileService } from '../../../../core/services/mini-profile.service';
import { ToastService } from '../../../../core/services/toast.service';
import { CHAT_COMPACT_LAYOUT } from '../../data-access/chat-layout.token';
import {
  ChannelMessageItemComponent,
  CourseChannelMessage,
} from './channel-message-item.component';

describe('ChannelMessageItemComponent', () => {
  let fixture: ComponentFixture<ChannelMessageItemComponent>;
  const toast = { success: vi.fn(), error: vi.fn() };

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChannelMessageItemComponent],
      providers: [
        provideSpanishI18n(),
        { provide: MiniProfileService, useValue: { get: (): Observable<never> => EMPTY } },
        { provide: ToastService, useValue: toast },
      ],
    }).compileComponents();
    toast.success.mockClear();
    toast.error.mockClear();

    fixture = TestBed.createComponent(ChannelMessageItemComponent);
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
  });

  function render(message: CourseChannelMessage): HTMLElement {
    fixture.componentRef.setInput('message', message);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  describe('sent time', () => {
    const sent: CourseChannelMessage = {
      id: '1',
      text: 'Hola',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'DELIVERED',
      createdAt: '2026-11-06T17:05:00Z',
    };

    it('gives the time in the system zone and keeps the instant in the markup', () => {
      const time = render(sent).querySelector('time.message__time');

      expect(time?.textContent?.trim()).toBe('14:05');
      expect(time?.getAttribute('datetime')).toBe('2026-11-06T17:05:00Z');
    });

    it('uses 24 hours at midnight and at night', () => {
      expect(
        render({ ...sent, createdAt: '2026-11-07T03:00:00Z' })
          .querySelector('.message__time')
          ?.textContent?.trim(),
      ).toBe('00:00');
      expect(
        render({ ...sent, createdAt: '2026-11-06T23:59:00Z' })
          .querySelector('.message__time')
          ?.textContent?.trim(),
      ).toBe('20:59');
    });

    it('has no time when the message carries no readable date', () => {
      expect(render({ ...sent, createdAt: undefined }).querySelector('.message__time')).toBeNull();
      expect(
        render({ ...sent, createdAt: 'not a date' }).querySelector('.message__time'),
      ).toBeNull();
    });

    it('shows the time when the bubble is tapped and hides it on a second tap', () => {
      const bubble = render(sent).querySelector<HTMLElement>('.message');

      bubble?.click();
      fixture.detectChanges();
      expect(bubble?.classList).toContain('message--time-shown');

      bubble?.click();
      fixture.detectChanges();
      expect(bubble?.classList).not.toContain('message--time-shown');
    });

    it('leaves the time alone when the tap is on a control of the bubble', () => {
      const element = render(sent);
      const control = element.querySelector<HTMLElement>('.message__actions button');

      expect(control).not.toBeNull();
      control?.click();
      fixture.detectChanges();

      expect(element.querySelector('.message')?.classList).not.toContain('message--time-shown');
    });
  });

  it('keeps the regular size unless the host asks for the compact layout', () => {
    const element = render({
      id: '1',
      text: 'Hola',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'DELIVERED',
    });

    expect(element.classList.contains('message-compact')).toBe(false);
  });

  it('uses the compact size inside the chat panel', async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChannelMessageItemComponent],
      providers: [provideSpanishI18n(), { provide: CHAT_COMPACT_LAYOUT, useValue: true }],
    }).compileComponents();
    const compact = TestBed.createComponent(ChannelMessageItemComponent);
    compact.componentRef.setInput('message', {
      id: '1',
      text: 'Hola',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'DELIVERED',
    });
    compact.detectChanges();

    expect((compact.nativeElement as HTMLElement).classList.contains('message-compact')).toBe(true);
  });

  it('labels a professor message with visible text and an accessible name', () => {
    const element = render({
      id: '1',
      text: 'Buenas tardes',
      from: 'them',
      authorRole: 'PROFESSOR',
      status: 'DELIVERED',
    });

    expect(element.querySelector('.message__name')).toBeNull();
    expect(element.textContent).not.toContain('Participante');
    expect(element.querySelector('.message__sr-only')?.textContent?.trim()).toBe('Docente');
    expect(element.querySelector('.message--professor')).not.toBeNull();
  });

  it('labels a student message', () => {
    const element = render({
      id: '2',
      text: 'Gracias',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'DELIVERED',
    });

    expect(element.querySelector('.message__name')).toBeNull();
    expect(element.textContent).not.toContain('Participante');
    expect(element.querySelector('.message__sr-only')?.textContent?.trim()).toBe('Alumno');
    expect(element.querySelector('.message--role-student')).not.toBeNull();
  });

  it('omits the role chip when the role cannot be resolved', () => {
    const element = render({
      id: '3',
      text: 'Hola',
      from: 'them',
      authorRole: null,
      status: 'DELIVERED',
    });

    expect(element.querySelector('.message__name')).toBeNull();
    expect(element.textContent).not.toContain('Participante');
    expect(element.querySelector('.message__meta .message__sr-only')).toBeNull();
  });

  it('shows the moderation notice instead of the sending label when the message was blocked', () => {
    const element = render({
      id: '4',
      text: 'texto original',
      from: 'me',
      authorRole: 'STUDENT',
      status: 'BLOCKED',
      displayMessage: 'Tu mensaje no fue enviado porque incumple las normas.',
    });

    expect(element.textContent).toContain('incumple las normas');
    expect(element.textContent).not.toContain('apelación');
    expect(element.textContent).not.toContain('texto original');
    expect(element.textContent).not.toContain('Enviando');
  });

  it('shows the person name instead of the generic student label', () => {
    const element = render({
      id: '5',
      text: 'Hola',
      from: 'them',
      authorRole: 'STUDENT',
      authorName: 'Ana Paz',
      status: 'DELIVERED',
    });

    expect(element.querySelector('.message__name')?.textContent?.trim()).toBe('Ana Paz');
    expect(element.querySelector('.message__sr-only')?.textContent?.trim()).toBe('Alumno');
  });

  it('marks each mention as a focusable mark announced as a mention (HU3/16)', () => {
    const element = render({
      id: '6',
      text: 'hola @Bruno Pérez, mirá',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'DELIVERED',
      mentions: ['Bruno Pérez'],
    });

    const mark = element.querySelector<HTMLElement>('mark.message__mention');
    expect(mark?.getAttribute('tabindex')).toBe('0');
    expect(mark?.querySelector('.message__sr-only')?.textContent?.trim()).toBe(
      'Mención a Bruno Pérez',
    );
    const visible = Array.from(
      element.querySelectorAll('.message__text > span, .message__text [aria-hidden="true"]'),
      node => node.textContent,
    ).join('');
    expect(visible).toBe('hola @Bruno Pérez, mirá');
  });

  it('flags the message a mention notification opened with a text badge, not only colour', () => {
    const element = render({
      id: '7',
      text: 'hola',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'DELIVERED',
      highlighted: true,
    });

    expect(element.querySelector('.message--highlighted')).not.toBeNull();
    expect(element.textContent).toContain('Mensaje en el que te mencionaron');
  });

  it('renders pending review indicator and opacity class when status is PENDING_REVIEW', () => {
    const element = render({
      id: '6',
      text: 'Mensaje pendiente de moderación',
      from: 'me',
      authorRole: 'STUDENT',
      status: 'PENDING_REVIEW',
    });

    const article = element.querySelector('article');
    expect(article?.classList.contains('message--pending')).toBe(true);
    expect(element.textContent).toContain('Mensaje pendiente de moderación');
    expect(element.textContent).toContain('En revisión de moderación');

    const statusElement = element.querySelector('.message__status');
    expect(statusElement?.getAttribute('role')).toBe('status');
    expect(statusElement?.getAttribute('title')).toContain('revisado');

    const icon = statusElement?.querySelector('[aria-hidden="true"]');
    expect(icon?.textContent?.trim()).toBe('🕒');
  });

  it('renders blocked notice when status is BLOCKED for own message', () => {
    const element = render({
      id: '6',
      text: 'Mensaje indebido',
      from: 'me',
      authorRole: 'STUDENT',
      status: 'BLOCKED',
    });

    const article = element.querySelector('article');
    expect(article?.classList.contains('message--blocked')).toBe(true);
    expect(element.textContent).toContain('Tu mensaje no fue enviado porque incumple las normas.');
    expect(element.textContent).not.toContain('Mensaje indebido');
  });

  it('renders neutral moderation notice when status is BLOCKED for third-party message', () => {
    const element = render({
      id: '6',
      text: 'Mensaje indebido de otro',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'BLOCKED',
    });

    const article = element.querySelector('article');
    expect(article?.classList.contains('message--blocked')).toBe(true);
    expect(element.textContent).toContain('Este mensaje fue eliminado por moderación.');
    expect(element.textContent).not.toContain('Mensaje indebido de otro');
  });

  it('keeps a reported block red with the conduct notice', () => {
    const element = render({
      id: '6',
      text: 'Mensaje indebido',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'BLOCKED',
      reported: true,
      conductBlock: true,
      displayMessage: 'Contenido censurado por el moderador.',
    });

    const article = element.querySelector('article');
    expect(article?.classList.contains('message--blocked')).toBe(true);
    expect(element.textContent).toContain(
      'Mensaje bloqueado por incumplir las normas de convivencia',
    );
    expect(element.textContent).not.toContain('Mensaje indebido');
    expect(element.textContent).not.toContain('Contenido censurado');
  });

  it('keeps a cleared report as the original bubble, with a check and no report action', () => {
    const element = render({
      id: '550e8400-e29b-41d4-a716-446655440000',
      text: 'Sigue en pie',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'DELIVERED',
      reported: true,
      review: 'cleared',
    });

    const article = element.querySelector('article');
    expect(article?.classList.contains('message--blocked')).toBe(false);
    expect(article?.classList.contains('message--review')).toBe(false);
    expect(article?.textContent).toContain('Sigue en pie');
    const mark = element.querySelector('.message__reviewed');
    expect(mark?.getAttribute('title')).toContain('revisado');
    expect(article?.contains(mark)).toBe(false);
    expect(fixture.componentInstance.canReport()).toBe(false);
  });

  it('offers no report action when the room does not accept reports', () => {
    render({
      id: '550e8400-e29b-41d4-a716-446655440001',
      text: 'Hola',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'DELIVERED',
    });
    expect(fixture.componentInstance.canReport()).toBe(true);

    fixture.componentRef.setInput('reportable', false);
    fixture.detectChanges();

    expect(fixture.componentInstance.canReport()).toBe(false);
  });

  it('offers no report action on a line already in review', () => {
    render({
      id: '550e8400-e29b-41d4-a716-446655440001',
      text: 'Mensaje en revisión',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'DELIVERED',
      review: 'pending',
    });

    expect(fixture.componentInstance.canReport()).toBe(false);
  });

  it('renders custom displayMessage when present on BLOCKED message', () => {
    const element = render({
      id: '6',
      text: 'Mensaje indebido',
      from: 'them',
      authorRole: 'STUDENT',
      status: 'BLOCKED',
      displayMessage: 'Contenido censurado por el moderador.',
    });

    expect(element.textContent).toContain('Contenido censurado por el moderador.');
  });

  describe('profile card of the author', () => {
    const base: CourseChannelMessage = {
      id: '1',
      text: 'Hola',
      from: 'them',
      authorRole: 'STUDENT',
      authorName: 'Ana Torres',
      status: 'DELIVERED',
    };

    it("opens the card from someone else's name", () => {
      const element = render({ ...base, authorId: 'u-1' });
      expect(element.querySelector('app-user-mini-profile .message__name')?.textContent).toContain(
        'Ana Torres',
      );
    });

    it('leaves the name alone when the message carries no author', () => {
      const element = render(base);
      expect(element.querySelector('app-user-mini-profile')).toBeNull();
      expect(element.querySelector('.message__name')?.textContent).toContain('Ana Torres');
    });

    it('calls the viewer "Vos" when the roster has no name for them', () => {
      const element = render({
        ...base,
        from: 'me',
        authorId: 'u-1',
        authorName: 'Estudiante sin nombre',
      });
      expect(element.querySelector('.message__name')?.textContent).toContain('Vos');
      expect(element.textContent).not.toContain('Estudiante sin nombre');
    });

    it("does not offer the viewer's own line", () => {
      const element = render({ ...base, from: 'me', authorId: 'u-1' });
      expect(element.querySelector('app-user-mini-profile')).toBeNull();
    });
  });

  describe('quote of a reply', () => {
    const answering = (quote: CourseChannelMessage['replyTo']): CourseChannelMessage => ({
      id: '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30',
      text: 'probando',
      from: 'me',
      authorRole: 'STUDENT',
      authorName: 'Ana Paz',
      status: 'DELIVERED',
      replyTo: quote,
    });

    it('draws who is answered and what they wrote above the text', () => {
      const element = render(
        answering({ authorName: 'Bruno Gil', text: 'prueba', available: true }),
      );

      const quote = element.querySelector('.message__quote');
      expect(quote?.textContent).toContain('Bruno Gil');
      expect(quote?.textContent).toContain('prueba');
      expect(element.querySelector('.message__text')?.textContent?.trim()).toBe('probando');
    });

    it('says in words that it is an answer, for a screen reader', () => {
      const element = render(
        answering({ authorName: 'Bruno Gil', text: 'prueba', available: true }),
      );

      expect(element.querySelector('.message__quote .message__sr-only')?.textContent?.trim()).toBe(
        'En respuesta a',
      );
    });

    it('names an author the roster does not know as a participant', () => {
      const element = render(answering({ authorName: null, text: 'prueba', available: true }));

      expect(element.querySelector('.message__quote-name')?.textContent?.trim()).toBe(
        'Participante',
      );
    });

    it('says the original is not available when it is not', () => {
      const element = render(answering({ authorName: null, text: null, available: false }));

      const quote = element.querySelector('.message__quote');
      expect(quote?.textContent).toContain('Mensaje no disponible');
      expect(quote?.classList.contains('message__quote--unavailable')).toBe(true);
    });

    it('draws no quote for a message that answers nothing', () => {
      const element = render(answering(undefined));

      expect(element.querySelector('.message__quote')).toBeNull();
    });
  });

  describe('actions menu', () => {
    const SERVER_ID = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';
    const delivered = (extra: Partial<CourseChannelMessage> = {}): CourseChannelMessage => ({
      id: SERVER_ID,
      text: 'Hola equipo',
      from: 'them',
      authorRole: 'STUDENT',
      authorName: 'Ana Paz',
      status: 'DELIVERED',
      ...extra,
    });
    const trigger = (): HTMLButtonElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('.message__actions button');
    const items = (): HTMLButtonElement[] =>
      Array.from(document.querySelectorAll<HTMLButtonElement>('.message-menu__item'));
    const open = (message: CourseChannelMessage): void => {
      render(message);
      trigger()?.click();
      fixture.detectChanges();
    };

    it('offers a small down arrow trigger named after the author', () => {
      render(delivered());

      expect(trigger()?.getAttribute('aria-haspopup')).toBe('dialog');
      expect(trigger()?.getAttribute('aria-label')).toBe('Acciones del mensaje de Ana Paz');
    });

    it('draws the trigger as a chevron icon, not as a bulky button', () => {
      const element = render(delivered());

      expect(trigger()?.querySelector('.message__chevron generic-icon')).not.toBeNull();
      expect(element.querySelector('generic-dropdown')).toBeNull();
    });

    it('no longer draws the report button inside the bubble', () => {
      const element = render(delivered());

      expect(element.textContent).not.toContain('Reportar');
      expect(element.querySelector('.message > generic-button')).toBeNull();
    });

    it('lists reply, copy and report for a message of someone else', () => {
      open(delivered());

      expect(items().map(item => item.textContent?.trim())).toEqual([
        'Responder',
        'Copiar',
        'Reportar',
      ]);
    });

    it('paints the report entry as the dangerous one', () => {
      open(delivered());

      const [reply, copy, report] = items();
      expect(report.classList.contains('message-menu__item--danger')).toBe(true);
      expect(reply.classList.contains('message-menu__item--danger')).toBe(false);
      expect(copy.classList.contains('message-menu__item--danger')).toBe(false);
    });

    it('does not offer to report your own message', () => {
      open(delivered({ from: 'me' }));

      expect(items().map(item => item.textContent?.trim())).toEqual(['Responder', 'Copiar']);
    });

    it('does not offer to report an answer of the agent', () => {
      open(delivered({ agent: true, authorName: 'Agente', authorRole: 'AGENT' }));

      expect(items().map(item => item.textContent?.trim())).toEqual(['Responder', 'Copiar']);
    });

    it('offers only to copy a message the server has not stored yet', () => {
      open(delivered({ id: 'local-1' }));

      expect(items().map(item => item.textContent?.trim())).toEqual(['Copiar']);
    });

    it('has no menu while the message is sending, under review or blocked', () => {
      for (const status of ['SENDING', 'PENDING_REVIEW'] as const) {
        render(delivered({ status }));
        expect(trigger()).toBeNull();
      }
      render(delivered({ status: 'BLOCKED', from: 'me' }));
      expect(trigger()).toBeNull();
      render(delivered({ status: 'BLOCKED', from: 'them' }));
      expect(trigger()).toBeNull();
    });

    /** The chat panel lives in the overlay of the topbar: the message is rendered inside it. */
    const openInsideOverlay = (message: CourseChannelMessage): HTMLElement => {
      const element = render(message);
      TestBed.inject(OverlayContainer).getContainerElement().append(element);
      trigger()?.click();
      fixture.detectChanges();
      return element;
    };
    const closed = async (): Promise<boolean> => {
      await fixture.whenStable();
      fixture.detectChanges();
      return trigger()?.getAttribute('aria-expanded') === 'false';
    };

    it('closes the menu when the person clicks anywhere else in the panel', async () => {
      const element = openInsideOverlay(delivered());
      expect(trigger()?.getAttribute('aria-expanded')).toBe('true');

      element.querySelector<HTMLElement>('.message__text')?.click();

      expect(await closed()).toBe(true);
    });

    it('closes the menu on a click in another part of the same overlay', async () => {
      const element = openInsideOverlay(delivered());
      const sibling = document.createElement('p');
      element.parentElement?.append(sibling);

      sibling.click();

      expect(await closed()).toBe(true);
    });

    it('keeps the menu open when the click lands inside it', async () => {
      openInsideOverlay(delivered());

      document.querySelector<HTMLElement>('.message-menu')?.click();

      expect(await closed()).toBe(false);
    });

    it('closes the open menu when the arrow of another message is clicked', async () => {
      openInsideOverlay(delivered());
      const other = TestBed.createComponent(ChannelMessageItemComponent);
      other.componentRef.setInput(
        'message',
        delivered({ id: '4f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a31' }),
      );
      other.detectChanges();
      const otherElement = other.nativeElement as HTMLElement;
      TestBed.inject(OverlayContainer).getContainerElement().append(otherElement);
      const otherTrigger = otherElement.querySelector<HTMLElement>('.message__actions button');

      otherTrigger?.click();

      expect(await closed()).toBe(true);
      other.destroy();
    });

    it('still closes with a second click on the arrow', async () => {
      openInsideOverlay(delivered());

      trigger()?.click();

      expect(await closed()).toBe(true);
    });

    it('reports through the dedicated report flow', () => {
      let reports = 0;
      fixture.componentInstance.report.subscribe(() => (reports += 1));
      open(delivered());

      items()[2].click();
      fixture.detectChanges();

      expect(reports).toBe(1);
    });

    it('emits reply, leaving the behaviour for the reply feature', () => {
      let replies = 0;
      fixture.componentInstance.reply.subscribe(() => (replies += 1));
      open(delivered());

      items()[0].click();
      fixture.detectChanges();

      expect(replies).toBe(1);
    });

    it('copies the text of the message and says so', async () => {
      const writeText = vi.fn().mockResolvedValue(undefined);
      Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
      open(delivered());

      items()[1].click();
      await fixture.whenStable();

      expect(writeText).toHaveBeenCalledWith('Hola equipo');
      expect(toast.success).toHaveBeenCalledWith('Mensaje copiado');
    });

    it('warns when the browser refuses to copy', async () => {
      const writeText = vi.fn().mockRejectedValue(new Error('denied'));
      Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
      open(delivered());

      items()[1].click();
      await fixture.whenStable();

      expect(toast.error).toHaveBeenCalledWith('No se pudo copiar el mensaje');
      expect(toast.success).not.toHaveBeenCalled();
    });
  });

  describe('message delivered by a teacher broadcast', () => {
    const notice: CourseChannelMessage = {
      id: 'b-1',
      text: 'Aviso para todos',
      from: 'them',
      authorRole: 'PROFESSOR',
      status: 'DELIVERED',
    };

    it('draws the megaphone with a name a screen reader announces', () => {
      const element = render({ ...notice, broadcast: true });

      expect(element.querySelector('app-chat-broadcast-icon')).not.toBeNull();
      expect(element.querySelector('.message__broadcast')?.textContent).toContain(
        'Mensaje de difusión',
      );
    });

    it('draws no megaphone on a message typed in the room', () => {
      const element = render(notice);

      expect(element.querySelector('app-chat-broadcast-icon')).toBeNull();
    });
  });

  describe('answer of the course @agente', () => {
    const answer: CourseChannelMessage = {
      id: 'agent-1',
      text: 'Una pila es LIFO.',
      from: 'them',
      authorId: 'llm-service',
      authorRole: 'AGENT',
      authorName: 'Agente',
      status: 'DELIVERED',
      agent: true,
      citations: [{ documentName: 'apunte.pdf', pageNumber: 3, excerpt: 'LIFO' }],
    };

    it('shows the badge and the sources toggle in its own bubble, without a profile card', () => {
      const element = render(answer);

      expect(element.textContent).toContain('IA del curso');
      expect(element.querySelector('.message')?.classList).toContain('message--agent');
      const sourcesHost = element.querySelector('app-agent-sources');
      expect(sourcesHost).not.toBeNull();
      const toggle = sourcesHost?.querySelector<HTMLButtonElement>('.agent-sources-toggle');
      expect(toggle).not.toBeNull();
      expect(toggle?.getAttribute('aria-label')).toBe('Ver fragmentos de las fuentes');

      // Click to open sources
      toggle?.click();
      fixture.detectChanges();
      expect(sourcesHost?.textContent).toContain('apunte.pdf');
      // Each source shows only its name until it is opened on its own.
      expect(sourcesHost?.textContent).not.toContain('LIFO');
      sourcesHost?.querySelector<HTMLButtonElement>('.source-toggle')?.click();
      fixture.detectChanges();
      expect(sourcesHost?.textContent).toContain('LIFO');
      expect(element.querySelector('app-user-mini-profile')).toBeNull();
    });

    it('strips inline citations like (ver archivo.pdf) from the agent message text', () => {
      const element = render({
        ...answer,
        text: 'Docker es una plataforma de contenedores (ver TUP_4C_PIV_BE_TEO_U3_Docker.pdf)',
      });

      const messageText = element.querySelector('.message__text');
      expect(messageText?.textContent?.trim()).toBe('Docker es una plataforma de contenedores');
      expect(messageText?.textContent).not.toContain('(ver TUP_4C_PIV_BE_TEO_U3_Docker.pdf)');
    });

    it('keeps a (ver archivo.pdf) in the text when the agent message has no citations', () => {
      const element = render({
        ...answer,
        citations: [],
        text: 'Mirá la guía (ver guia.pdf)',
      });

      expect(element.querySelector('.message__text')?.textContent).toContain('(ver guia.pdf)');
    });

    it('strips the file reference of a document cited without extension', () => {
      const element = render({
        ...answer,
        text: 'Una pila es LIFO (ver Apunte Unidad 3)',
        citations: [{ documentName: 'Apunte Unidad 3', excerpt: 'LIFO' }],
      });

      expect(element.querySelector('.message__text')?.textContent?.trim()).toBe('Una pila es LIFO');
    });

    it('draws no sources control when the agent message has no citations', () => {
      const element = render({ ...answer, citations: [] });

      expect(element.querySelector('app-agent-sources')).toBeNull();
    });

    it('keeps a person out of the agent bubble and draws no sources for them', () => {
      const element = render({ ...answer, agent: false, authorRole: 'STUDENT' });

      expect(element.textContent).not.toContain('IA del curso');
      expect(element.querySelector('.message')?.classList).not.toContain('message--agent');
      expect(element.querySelector('app-agent-sources')).toBeNull();
    });
  });
});
