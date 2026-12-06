import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AgentNote } from '../../data-access/community.models';
import { AgentNoteComponent } from './agent-note.component';

describe('AgentNoteComponent', () => {
  let fixture: ComponentFixture<AgentNoteComponent>;

  const note = (extra: Partial<AgentNote>): AgentNote => ({
    id: 'n-1',
    triggerType: 'POST',
    triggerId: 'p-1',
    status: 'READY',
    createdAt: '2026-10-22T12:00:00Z',
    ...extra,
  });

  function render(value: AgentNote, timedOut = false): HTMLElement {
    TestBed.configureTestingModule({
      imports: [AgentNoteComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AgentNoteComponent);
    fixture.componentRef.setInput('note', value);
    fixture.componentRef.setInput('timedOut', timedOut);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the answer of the agent with its sources, named as a note', () => {
    const host = render(
      note({
        contentMarkdown: 'Una pila es LIFO.',
        citations: [{ documentName: 'apunte.pdf', pageNumber: 3, excerpt: 'LIFO' }],
      }),
    );

    expect(host.querySelector('aside')?.getAttribute('aria-label')).toBe('Nota del agente');
    expect(host.querySelector('.agent-note-text')?.textContent?.trim()).toBe('Una pila es LIFO.');
    const toggle = host.querySelector<HTMLButtonElement>('.agent-sources-toggle');
    expect(toggle).not.toBeNull();
    toggle?.click();
    fixture.detectChanges();
    expect(host.querySelector('app-agent-sources')?.textContent).toContain('apunte.pdf');
  });

  it('shows the answer as Markdown: emphasis, lists, links and code blocks', () => {
    const host = render(
      note({
        contentMarkdown: [
          'Una pila es **LIFO**:',
          '',
          '- push',
          '- pop',
          '',
          '[Apunte](https://utn.edu.ar/pilas)',
          '',
          '```java',
          'stack.push(1);',
          '```',
        ].join('\n'),
      }),
    );

    const text = host.querySelector('.agent-note-text')!;
    expect(text.querySelector('strong')?.textContent).toBe('LIFO');
    expect([...text.querySelectorAll('li')].map(li => li.textContent)).toEqual(['push', 'pop']);
    expect(text.querySelector('a')?.getAttribute('href')).toBe('https://utn.edu.ar/pilas');
    expect(text.querySelector('generic-code-block')?.textContent).toContain('stack.push(1);');
    expect(text.textContent).not.toContain('**');
  });

  it('never runs a script or a javascript: link of the answer', () => {
    const host = render(
      note({ contentMarkdown: '<script>alert(1)</script> [x](javascript:alert(1))' }),
    );

    const text = host.querySelector('.agent-note-text')!;
    expect(text.querySelector('script')).toBeNull();
    expect(text.querySelector('a[href^="javascript"]')).toBeNull();
  });

  it('says it is writing while the note is pending, without a live region of its own', () => {
    const host = render(note({ status: 'PENDING' }));

    expect(host.querySelector('.agent-note-status')?.textContent).toContain(
      'El agente está preparando su nota…',
    );
    expect(host.querySelector('generic-spinner')?.getAttribute('aria-hidden')).toBe('true');
    expect(host.querySelector('p[role="status"]')).toBeNull();
    expect(host.querySelector('.agent-note-text')).toBeNull();
  });

  it('shows a status it does not know as a failure, never as a raw key', () => {
    const host = render(note({ status: 'TIMEOUT' as AgentNote['status'] }));

    expect(host.textContent).toContain('El agente no está disponible ahora. Probá más tarde.');
    expect(host.textContent).not.toContain('community.agentNote');
  });

  it('says the material does not cover it when the note came back empty', () => {
    const host = render(note({ contentMarkdown: '  ' }));

    expect(host.textContent).toContain('El agente no encontró esto en el material del curso.');
  });

  it('explains why it did not answer', () => {
    const host = render(note({ status: 'LIMITED' }));

    expect(host.textContent).toContain('Se alcanzó el límite del agente. Probá más tarde.');
    expect(host.querySelector('app-agent-sources')).toBeNull();
  });

  it('shows the answer without its inline source reference when the note has sources', () => {
    const host = render(
      note({
        contentMarkdown: 'Una pila es LIFO (ver apunte.pdf).',
        citations: [{ documentName: 'apunte.pdf', pageNumber: 3, excerpt: 'LIFO' }],
      }),
    );

    expect(host.querySelector('.agent-note-text')?.textContent?.trim()).toBe('Una pila es LIFO.');
  });

  it('shows the status line when nothing is left of the text after the sources are removed', () => {
    const host = render(
      note({
        contentMarkdown: '(ver apunte.pdf)',
        citations: [{ documentName: 'apunte.pdf', excerpt: 'LIFO' }],
      }),
    );

    expect(host.querySelector('.agent-note-text')).toBeNull();
  });

  it('says it could not answer when the note was blocked', () => {
    const host = render(note({ status: 'BLOCKED', contentMarkdown: 'texto bloqueado' }));

    expect(host.textContent).toContain('El agente no pudo responder esto.');
    expect(host.textContent).not.toContain('texto bloqueado');
    expect(host.querySelector('app-agent-sources')).toBeNull();
  });

  it('says the agent is not available in the course when the note was discarded', () => {
    const host = render(note({ status: 'DISCARDED' }));

    expect(host.textContent).toContain('El agente no está disponible en este curso.');
    expect(host.querySelector('app-agent-sources')).toBeNull();
  });

  describe('when the page stopped waiting for a pending note', () => {
    it('says the agent is taking longer and offers to keep waiting, without the spinner', () => {
      const host = render(note({ status: 'PENDING' }), true);

      expect(host.querySelector('generic-spinner')).toBeNull();
      expect(host.textContent).not.toContain('El agente está preparando su nota…');
      const timeout = host.querySelector('.agent-note-timeout')!;
      expect(timeout.textContent).toContain(
        'El agente está tardando más de lo habitual. Su nota puede llegar en unos minutos.',
      );
      // The page announces the timeout in its own live region, so the callout is not another one.
      expect(timeout.querySelector('[role="status"], [role="alert"]')).toBeNull();
      expect(timeout.querySelector('generic-button')?.textContent?.trim()).toBe('Seguir esperando');
    });

    it('asks the page to wait again and moves the focus to the waiting line', () => {
      const host = render(note({ status: 'PENDING' }), true);
      const retried = vi.fn();
      fixture.componentInstance.retry.subscribe(retried);

      host.querySelector<HTMLElement>('.agent-note-timeout generic-button button')!.click();
      fixture.componentRef.setInput('timedOut', false);
      fixture.detectChanges();
      TestBed.tick();

      expect(retried).toHaveBeenCalledTimes(1);
      const waiting = host.querySelector('.agent-note-status')!;
      expect(waiting.textContent).toContain('El agente está preparando su nota…');
      expect(document.activeElement).toBe(waiting);
    });

    it('shows a note that already resolved as it is', () => {
      const host = render(note({ status: 'READY', contentMarkdown: 'Una pila es LIFO.' }), true);

      expect(host.querySelector('.agent-note-timeout')).toBeNull();
      expect(host.querySelector('.agent-note-text')?.textContent?.trim()).toBe('Una pila es LIFO.');
    });
  });
});
