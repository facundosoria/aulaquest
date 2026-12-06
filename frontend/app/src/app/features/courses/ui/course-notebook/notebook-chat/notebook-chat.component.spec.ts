import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { NotebookCounter } from '../../../data-access/notebook-usage';
import { NotebookFailure } from '../notebook.state';
import { NotebookChatComponent, isPdfCommand } from './notebook-chat.component';

describe('NotebookChatComponent header and limits', () => {
  let fixture: ComponentFixture<NotebookChatComponent>;
  const text = (): string =>
    ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');
  const query = (selector: string): HTMLElement | null =>
    (fixture.nativeElement as HTMLElement).querySelector(selector);

  function render(inputs: Record<string, unknown> = {}): void {
    fixture = TestBed.createComponent(NotebookChatComponent);
    fixture.componentRef.setInput('messages', []);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  const interactions: NotebookCounter = {
    kind: 'interactions',
    lane: 'COURSE',
    remaining: 35,
    limit: 40,
    period: 'DAILY',
    resetsAt: null,
  };

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [NotebookChatComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }),
  );

  it('names the conversation, and while the list loads the heading is never empty', () => {
    render({ conversationTitle: 'Parcial 1' });
    expect(query('h2')?.textContent?.trim()).toBe('Parcial 1');

    render({ conversationTitle: '' });
    expect(query('h2')?.textContent?.trim()).toBe('Chat del cuaderno');
  });

  it('counts interactions without a coin, and says when they start over', () => {
    render({ counter: interactions, resetsLabel: 'mañana 00:00' });
    expect(text()).toContain('Interacciones 35/40');
    expect(text()).toContain('Se restablece mañana 00:00');
    expect(query('generic-coin-counter')).toBeNull();
    expect(query('generic-icon[name="coin"]')).toBeNull();
  });

  it('shows the credits apart, with a coin and as the backend wrote them', () => {
    render({ counter: interactions, credits: '12.50' });
    expect(text()).toContain('12.50 créditos');
    expect(query('generic-icon[name="coin"]')).not.toBeNull();
  });

  it('shows the own key with no count when there is none, and no credits', () => {
    render({ counter: { kind: 'ownKey' } });
    expect(text()).toContain('Tu key');
    expect(text()).not.toContain('sin límite');
    expect(text()).not.toContain('Interacciones');
    expect(query('generic-icon[name="coin"]')).toBeNull();
  });

  it('shows nothing about usage when the backend sends no limit and no credits', () => {
    render();
    expect(query('.usage')).toBeNull();
  });

  it('offers to add an own key, and says which providers the course needs', () => {
    render({ counter: interactions, keyNotice: 'noKey', keysLink: '/profile/assistant-key' });
    const link = query('.usage a');
    expect(link?.textContent).toContain('Cargar mi key para no tener límite');
    // A button of the kit, never an underlined link.
    expect(link?.getAttribute('variant')).toBe('secondary');
    expect(link?.getAttribute('href')).toBe('/profile/assistant-key');

    render({ keyNotice: 'providerMismatch', courseProviders: 'openai, anthropic' });
    expect(text()).toContain(
      'Tu key no sirve para el modelo de este curso. Necesitás una key de: openai, anthropic.',
    );
  });

  it('tells the interaction limit with its reset and keeps the box closed until then', () => {
    render({ failure: 'interactionLimit', blockedLabel: 'mañana 00:00', canSend: false });
    expect(text()).toContain('Llegaste al límite de interacciones. Se restablece mañana 00:00.');
    expect(query('textarea')?.hasAttribute('disabled')).toBe(true);
  });

  it('tells the credits ran out and asks the teacher to top them up', () => {
    render({ failure: 'balanceExhausted' });
    expect(text()).toContain('No te quedan créditos; pedile a tu docente que te recargue.');
  });

  it('tells which own key failed and why, with the way to the keys and no retry', () => {
    render({
      failure: 'studentKeyFailed',
      failureInfo: { resetsAt: null, provider: 'OpenAI', reason: 'invalid_key' },
      keysLink: '/profile/assistant-key',
      canRetry: false,
    });
    expect(text()).toContain(
      'Tu key de OpenAI fue rechazada. Revisala en tu perfil o elegí la key del curso.',
    );
    expect(text()).toContain('Revisar mis keys');
    expect(text()).not.toContain('Reintentar');

    render({
      failure: 'studentKeyFailed',
      failureInfo: { resetsAt: null, provider: null, reason: 'something_new' },
    });
    expect(text()).toContain('Tu key de tu proveedor falló (error del proveedor).');
    // Without the choice of the key, no button offers it.
    expect(text()).not.toContain('Usar la key del curso');
  });

  it('offers the course key when the own key failed; it only opens the settings', () => {
    render({
      failure: 'studentKeyFailed',
      failureInfo: { resetsAt: null, provider: 'OpenAI', reason: 'invalid_key' },
      canUseCourseKey: true,
    });
    let asked = 0;
    fixture.componentInstance.useCourseKey.subscribe(() => asked++);
    const button = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      item => item.textContent?.trim() === 'Usar la key del curso',
    );
    button!.click();
    expect(asked).toBe(1);
  });

  it('warns before asking that the chosen own key is not responding', () => {
    render({ keyNotice: 'keyFailing', canUseCourseKey: true, keysLink: '/profile/assistant-key' });
    expect(text()).toContain('Tu key no está respondiendo.');
    expect(text()).toContain('Usar la key del curso');
    expect(text()).toContain('Revisar mis keys');

    // The failure of the question already says it: the notice is not told twice.
    render({
      keyNotice: 'keyFailing',
      failure: 'studentKeyFailed',
      failureInfo: { resetsAt: null, provider: 'OpenAI', reason: 'invalid_key' },
    });
    expect(text()).not.toContain('Tu key no está respondiendo.');
  });

  it('tells each reason of a failed own key in its own words', () => {
    const failed = (reason: string): void =>
      render({
        failure: 'studentKeyFailed',
        failureInfo: { resetsAt: null, provider: 'OpenAI', reason },
        keysLink: '/profile/assistant-key',
      });
    failed('rate_limited');
    expect(text()).toContain('Tu key de OpenAI está limitada por el proveedor. Probá en un rato.');
    failed('quota_exhausted');
    expect(text()).toContain('Tu key de OpenAI se quedó sin saldo.');
    expect(query('generic-callout a')?.textContent).toContain('Revisar mis keys');
  });

  it('shows the daily cap of the own key with its badge, and no credits', () => {
    render({
      counter: { ...interactions, lane: 'STUDENT_KEY', remaining: 287, limit: 300 },
      resetsLabel: 'mañana 00:00',
    });
    expect(text()).toContain('Tu key');
    expect(text()).toContain('Tope diario 287/300');
    expect(text()).toContain('Se restablece mañana 00:00');
    expect(text()).not.toContain('Interacciones');
    expect(text()).not.toContain('sin límite');
  });

  it('tells the daily cap of the own key ran out, from the lane of the error', () => {
    render({
      failure: 'interactionLimit',
      failureInfo: { resetsAt: null, provider: null, reason: null, lane: 'STUDENT_KEY' },
      blockedLabel: 'mañana 00:00',
    });
    expect(text()).toContain('Llegaste al tope diario con tu key. Se restablece mañana 00:00.');

    render({ failure: 'interactionLimit', lane: 'STUDENT_KEY' });
    expect(text()).toContain('Llegaste al tope diario con tu key. Volvé a intentar');
  });

  it('says when the course has no model for the notebook yet', () => {
    render({ keyNotice: 'noCourseModel' });
    expect(text()).toContain('El curso todavía no tiene un modelo para el cuaderno.');
  });

  it('opens Configuración from the header, which says when it is open', () => {
    render();
    const settings = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('generic-button'),
    ].find(button => button.textContent?.includes('Configuración')) as HTMLElement | undefined;
    expect(settings).toBeDefined();
    expect(settings?.getAttribute('icon')).toBe('sliders');
    expect(text()).not.toContain('Profesor');
    let opened = 0;
    fixture.componentInstance.openSettings.subscribe(() => opened++);
    settings?.querySelector('button')?.click();
    expect(opened).toBe(1);
    fixture.componentRef.setInput('settingsOpen', true);
    fixture.detectChanges();
    expect(settings?.querySelector('button')?.getAttribute('aria-expanded')).toBe('true');
  });

  it('puts an icon on every action of the header and on Enviar', () => {
    render();
    const icons = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('generic-button'),
    ].map(button => button.getAttribute('icon'));
    expect(icons).toEqual(
      expect.arrayContaining(['clock', 'plus', 'sliders', 'trash', 'arrow-right']),
    );
  });

  it('keeps thinking with no failure while the turn is in progress', () => {
    render({ sending: true, pendingText: 'Hola' });
    expect(text()).toContain('Buscando en tus fuentes…');
    expect(query('generic-callout')).toBeNull();
  });

  it('never says agent', () => {
    render({ counter: interactions });
    expect(text().toLowerCase()).not.toContain('agente');
  });
});

function renderNotice(failure: NotebookFailure, inputs: Record<string, unknown> = {}): string {
  TestBed.configureTestingModule({
    imports: [NotebookChatComponent],
    providers: [provideRouter([]), provideSpanishI18n()],
  });
  const fixture = TestBed.createComponent(NotebookChatComponent);
  fixture.componentRef.setInput('messages', []);
  fixture.componentRef.setInput('failure', failure);
  for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
  fixture.detectChanges();
  return (fixture.nativeElement as HTMLElement).querySelector('.notices')?.textContent ?? '';
}

describe('NotebookChatComponent notices', () => {
  it('tells the neutral message of a policy cut instead of nothing', () => {
    expect(renderNotice('policy', { policyMessageKey: 'courses.aiPolicy.student.off' })).toContain(
      'Esta función de IA está apagada por ahora.',
    );
  });

  it('falls back to "not available" when a policy cut comes without its message', () => {
    expect(renderNotice('policy')).toContain('El cuaderno no está disponible ahora.');
  });

  it('shows the backend explanation of a blocked question', () => {
    expect(
      renderNotice('blocked', { failureDetail: 'Estás enviando consultas demasiado rápido' }),
    ).toContain('Estás enviando consultas demasiado rápido');
  });
});

describe('NotebookChatComponent /pdf command', () => {
  let fixture: ComponentFixture<NotebookChatComponent>;

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [NotebookChatComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }),
  );

  it('recognizes the command whatever its case and spaces', () => {
    expect(isPdfCommand(' /PDF ')).toBe(true);
    expect(isPdfCommand('/pdf de microservicios')).toBe(false);
  });

  it('runs /pdf instead of asking, and clears the box', () => {
    fixture = TestBed.createComponent(NotebookChatComponent);
    fixture.componentRef.setInput('messages', []);
    fixture.componentRef.setInput('canSend', false);
    fixture.componentRef.setInput('draft', '/pdf');
    fixture.detectChanges();
    const events: string[] = [];
    fixture.componentInstance.pdfCommand.subscribe(() => events.push('pdf'));
    fixture.componentInstance.send.subscribe(() => events.push('send'));

    const element = fixture.nativeElement as HTMLElement;
    expect(element.textContent).toContain('/pdf · Crear PDF del último resumen');
    element.querySelector<HTMLButtonElement>('.composer-send button')?.click();

    expect(events).toEqual(['pdf']);
    expect(fixture.componentInstance.draft()).toBe('');
  });

  it('a partial /p neither runs the command nor asks; the hint button runs it', () => {
    fixture = TestBed.createComponent(NotebookChatComponent);
    fixture.componentRef.setInput('messages', []);
    fixture.componentRef.setInput('canSend', true);
    fixture.componentRef.setInput('draft', '/p');
    fixture.detectChanges();
    const events: string[] = [];
    fixture.componentInstance.pdfCommand.subscribe(() => events.push('pdf'));
    fixture.componentInstance.send.subscribe(() => events.push('send'));

    const element = fixture.nativeElement as HTMLElement;
    const send = element.querySelector<HTMLButtonElement>('.composer-send button');
    expect(send?.disabled).toBe(true);
    send?.click();
    expect(events).toEqual([]);
    expect(fixture.componentInstance.draft()).toBe('/p');

    element.querySelector<HTMLButtonElement>('.command-hint button')?.click();
    expect(events).toEqual(['pdf']);
    expect(fixture.componentInstance.draft()).toBe('');
  });
});
