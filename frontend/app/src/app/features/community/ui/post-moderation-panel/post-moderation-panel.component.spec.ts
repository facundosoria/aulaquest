import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { FeedItem } from '../../data-access/community.models';
import {
  DUPLICATE_SEARCH_DEBOUNCE_MS,
  PostModerationPanelComponent,
  type ModerationSubmission,
  type PostModerationPanelAction,
} from './post-moderation-panel.component';

const item = (id: string, title: string): FeedItem => ({
  id,
  forumId: 'f-1',
  postType: 'QUESTION',
  title,
  status: 'OPEN',
  author: { userId: 'u-1', displayName: 'Ada' },
  tags: [],
  score: 0,
  answersCount: 3,
  isFeatured: false,
  hasAcceptedAnswer: false,
  createdAt: '2026-10-19T10:00:00Z',
});

describe('PostModerationPanelComponent', () => {
  let fixture: ComponentFixture<PostModerationPanelComponent>;
  let host: HTMLElement;
  let confirmed: ModerationSubmission[];
  let cancelled: number;
  let searches: string[];

  const show = (action: PostModerationPanelAction): void => {
    fixture.componentRef.setInput('action', action);
    fixture.detectChanges();
  };

  beforeEach(async () => {
    vi.useFakeTimers();
    await TestBed.configureTestingModule({
      imports: [PostModerationPanelComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(PostModerationPanelComponent);
    host = fixture.nativeElement as HTMLElement;
    document.body.appendChild(host);
    fixture.componentRef.setInput('action', 'CLOSE');
    fixture.detectChanges();

    confirmed = [];
    searches = [];
    cancelled = 0;
    fixture.componentInstance.confirmed.subscribe(submission => confirmed.push(submission));
    fixture.componentInstance.searched.subscribe(query => searches.push(query));
    fixture.componentInstance.cancelled.subscribe(() => cancelled++);
  });

  afterEach(() => {
    vi.useRealTimers();
    host.remove();
  });

  function typeIn(selector: string, text: string): void {
    const field = host.querySelector<HTMLInputElement | HTMLTextAreaElement>(selector);
    if (!field) throw new Error(`${selector} not rendered`);
    field.value = text;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  const reason = (text: string): void => typeIn('generic-textarea textarea', text);
  const search = (text: string): void => typeIn('generic-search-field input', text);

  function button(text: string): HTMLButtonElement {
    const found = Array.from(host.querySelectorAll('button')).find(
      candidate => candidate.textContent?.trim() === text,
    );
    if (!found) throw new Error(`Button "${text}" not rendered`);
    return found;
  }

  function pick(label: string): void {
    host.querySelector<HTMLButtonElement>('generic-combobox button')?.click();
    fixture.detectChanges();
    const option = Array.from(host.querySelectorAll<HTMLElement>('[role="option"]')).find(
      candidate => candidate.textContent?.trim() === label,
    );
    if (!option) throw new Error(`Option "${label}" not rendered`);
    option.click();
    fixture.detectChanges();
  }

  describe('reason', () => {
    it('requires a reason before running the action', () => {
      button('Cerrar pregunta').click();
      fixture.detectChanges();

      expect(host.querySelector('generic-textarea .tpi-err')?.textContent).toContain(
        'El motivo es obligatorio',
      );
      expect(confirmed).toEqual([]);
    });

    it('reopens, unlocks and features without a reason, telling it is optional', () => {
      for (const [action, label] of [
        ['REOPEN', 'Reabrir pregunta'],
        ['UNLOCK', 'Desbloquear pregunta'],
        ['FEATURE', 'Destacar pregunta'],
      ] as const) {
        confirmed.length = 0;
        show(action);
        expect(host.querySelector('generic-textarea')?.textContent).toContain('Opcional');

        button(label).click();
        fixture.detectChanges();

        expect(host.querySelector('generic-textarea .tpi-err')).toBeNull();
        expect(confirmed).toEqual([{ reason: '' }]);
      }
    });

    it('still asks for a reason to lock', () => {
      show('LOCK');
      button('Bloquear pregunta').click();
      fixture.detectChanges();

      expect(host.querySelector('generic-textarea .tpi-err')?.textContent).toContain(
        'El motivo es obligatorio',
      );
      expect(confirmed).toEqual([]);
    });

    it('hands the trimmed reason to the host', () => {
      show('REOPEN');
      reason('   ya se resolvió por otra vía   ');

      button('Reabrir pregunta').click();

      expect(confirmed).toEqual([{ reason: 'ya se resolvió por otra vía' }]);
    });

    it('starts from an empty form when the host switches to another action', () => {
      reason('algo');

      show('LOCK');

      expect(host.querySelector<HTMLTextAreaElement>('generic-textarea textarea')?.value).toBe('');
    });
  });

  const explanations: [PostModerationPanelAction, string][] = [
    ['CLOSE', 'deja de admitir nuevas respuestas'],
    ['REOPEN', 'vuelve a estar abierta'],
    ['LOCK', 'queda congelada'],
    ['UNLOCK', 'estado que tenía antes de bloquearla'],
    ['FEATURE', 'aparece primera en su foro'],
    ['UNFEATURE', 'pierde la marca'],
  ];

  for (const [action, text] of explanations) {
    it(`explains what ${action} does`, () => {
      show(action);

      expect(host.textContent).toContain(text);
    });
  }

  it('shows the failure the host answered as a danger callout and keeps the form', () => {
    reason('motivo');
    fixture.componentRef.setInput('errorKey', 'community.postModeration.errors.conflict');
    fixture.detectChanges();

    expect(host.querySelector('generic-callout[tone="danger"]')?.textContent).toContain(
      'cambió mientras la mirabas',
    );
    expect(host.querySelector<HTMLTextAreaElement>('generic-textarea textarea')?.value).toBe(
      'motivo',
    );
  });

  it('disables the confirm button while the action is being sent', () => {
    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();

    expect(button('Cerrar pregunta').disabled).toBe(true);
  });

  describe('focus and dismissal', () => {
    it('puts the focus on the reason of a status action', () => {
      expect(document.activeElement).toBe(host.querySelector('generic-textarea textarea'));
    });

    it('puts the focus on the search box of a duplicate', () => {
      show('DUPLICATE');

      expect(document.activeElement).toBe(host.querySelector('generic-search-field input'));
    });

    it('asks the host to close on Cancel', () => {
      button('Cancelar').click();

      expect(cancelled).toBe(1);
    });

    it('asks the host to close on Esc', () => {
      host
        .querySelector('generic-textarea textarea')
        ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

      expect(cancelled).toBe(1);
    });

    it('ignores Esc while the action is being sent', () => {
      fixture.componentRef.setInput('submitting', true);
      fixture.detectChanges();

      host
        .querySelector('generic-section-card')
        ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

      expect(cancelled).toBe(0);
    });

    it('disables Cancel while the action is being sent', () => {
      const cancel = (): HTMLButtonElement | null =>
        host.querySelector('.moderation-panel-actions button[variant="ghost"]');
      expect(cancel()?.disabled).toBe(false);

      fixture.componentRef.setInput('submitting', true);
      fixture.detectChanges();

      expect(cancel()?.disabled).toBe(true);
    });

    it('leaves the Esc that closes the list of originals to the combobox', () => {
      show('DUPLICATE');
      fixture.componentRef.setInput('results', [item('post-2', 'Qué es la recursión')]);
      fixture.detectChanges();
      host.querySelector<HTMLButtonElement>('generic-combobox button')?.click();
      fixture.detectChanges();

      host
        .querySelector('generic-combobox button')
        ?.dispatchEvent(
          new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
        );

      expect(cancelled).toBe(0);
    });
  });

  describe('mark as duplicate', () => {
    beforeEach(() => show('DUPLICATE'));

    it('asks for at least two letters before searching', () => {
      expect(host.textContent).toContain('Escribí al menos 2 letras');

      search('a');
      vi.advanceTimersByTime(DUPLICATE_SEARCH_DEBOUNCE_MS);

      expect(searches).toEqual([]);
    });

    it('emits the trimmed query once the typing pauses', () => {
      search('rec');
      vi.advanceTimersByTime(DUPLICATE_SEARCH_DEBOUNCE_MS - 50);
      search('  recursión ');
      vi.advanceTimersByTime(DUPLICATE_SEARCH_DEBOUNCE_MS - 50);
      expect(searches).toEqual([]);

      vi.advanceTimersByTime(50);

      expect(searches).toEqual(['recursión']);
    });

    it('tells the host the search was cleared', () => {
      search('recursión');
      vi.advanceTimersByTime(DUPLICATE_SEARCH_DEBOUNCE_MS);
      search('');
      vi.advanceTimersByTime(DUPLICATE_SEARCH_DEBOUNCE_MS);

      expect(searches).toEqual(['recursión', '']);
    });

    it('says when nothing matched', () => {
      search('zzz');

      expect(host.textContent).toContain('Ninguna pregunta del curso coincide');
    });

    it('flags a failed search', () => {
      fixture.componentRef.setInput('searchFailed', true);
      fixture.detectChanges();

      expect(host.textContent).toContain('No pudimos buscar preguntas');
    });

    it('lists the results in a combobox', () => {
      search('rec');
      fixture.componentRef.setInput('results', [item('post-2', 'Qué es la recursión')]);
      fixture.detectChanges();
      host.querySelector<HTMLButtonElement>('generic-combobox button')?.click();
      fixture.detectChanges();

      const labels = Array.from(host.querySelectorAll('[role="option"]')).map(option =>
        option.textContent?.trim(),
      );
      expect(labels).toEqual(['Elegí la pregunta original', 'Qué es la recursión']);
    });

    it('requires the original and the reason', () => {
      button('Marcar como duplicada').click();
      fixture.detectChanges();

      expect(host.textContent).toContain('Elegí la pregunta original');
      expect(host.querySelector('generic-textarea .tpi-err')?.textContent).toContain(
        'El motivo es obligatorio',
      );
      expect(confirmed).toEqual([]);
    });

    it('hands the original and the trimmed reason to the host', () => {
      search('rec');
      fixture.componentRef.setInput('results', [item('post-2', 'Qué es la recursión')]);
      fixture.detectChanges();
      pick('Qué es la recursión');
      reason('  Misma duda  ');

      button('Marcar como duplicada').click();

      expect(confirmed).toEqual([{ reason: 'Misma duda', canonicalPostId: 'post-2' }]);
    });

    it('drops a pick that a newer search no longer returns', () => {
      search('rec');
      fixture.componentRef.setInput('results', [item('post-2', 'Qué es la recursión')]);
      fixture.detectChanges();
      pick('Qué es la recursión');
      reason('Misma duda');

      fixture.componentRef.setInput('results', [item('post-3', 'Otra pregunta')]);
      fixture.detectChanges();
      button('Marcar como duplicada').click();

      expect(confirmed).toEqual([]);
    });

    it('says it is marking while the duplicate is being sent', () => {
      fixture.componentRef.setInput('submitting', true);
      fixture.detectChanges();

      expect(button('Marcando...').disabled).toBe(true);
    });
  });
});
