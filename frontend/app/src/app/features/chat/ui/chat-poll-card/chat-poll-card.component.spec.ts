import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { By } from '@angular/platform-browser';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChatPoll } from '../../data-access/chat.models';
import { ChatPollCardComponent } from './chat-poll-card.component';

const poll = (overrides: Partial<ChatPoll> = {}): ChatPoll => ({
  pollId: 'p1',
  messageId: 'm1',
  channelId: 'c1',
  creatorId: 'u1',
  question: '¿Qué día rendimos?',
  selectionMode: 'MULTIPLE',
  maxSelections: 2,
  status: 'OPEN',
  options: [
    { optionId: 'a', text: 'Lunes', votes: 3 },
    { optionId: 'b', text: 'Martes', votes: 1 },
    { optionId: 'c', text: 'Jueves', votes: 0 },
  ],
  totalVoters: 4,
  myOptionIds: [],
  canClose: false,
  createdAt: '2026-10-25T10:00:00Z',
  closedAt: null,
  ...overrides,
});

describe('ChatPollCardComponent', () => {
  let fixture: ComponentFixture<ChatPollCardComponent>;
  let component: ChatPollCardComponent;
  let element: HTMLElement;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatPollCardComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ChatPollCardComponent);
    component = fixture.componentInstance;
    element = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    fixture.destroy();
    TestBed.resetTestingModule();
  });

  function render(value: ChatPoll): void {
    fixture.componentRef.setInput('poll', value);
    fixture.detectChanges();
  }

  it('shows the question once and each result in text, not only as a bar', () => {
    render(poll());
    expect(element.querySelectorAll('.poll__question')).toHaveLength(1);
    expect(element.textContent).toContain('3 votos (75 %)');
    expect(element.textContent).toContain('0 votos (0 %)');
  });

  it('hands up the options picked and never more than the poll allows', () => {
    render(poll());
    const voted: (readonly string[])[] = [];
    component.vote.subscribe(ids => voted.push(ids));
    component.toggle('a', true);
    component.toggle('b', true);
    expect(component.full()).toBe(true);
    expect(component.canVote()).toBe(true);
    component.vote.emit(component.selection());
    expect(voted).toEqual([['a', 'b']]);
  });

  it('starts from the vote of the viewer and asks for a change before voting again', () => {
    render(poll({ myOptionIds: ['a'] }));
    expect(component.selection()).toEqual(['a']);
    expect(component.canVote()).toBe(false);
    component.toggle('b', true);
    expect(component.canVote()).toBe(true);
  });

  describe('closing the poll', () => {
    const closeButton = (): HTMLButtonElement =>
      element.querySelector<HTMLButtonElement>('button.poll__close')!;
    const modal = (): GenericConfirmModal =>
      fixture.debugElement.query(By.directive(GenericConfirmModal))
        .componentInstance as GenericConfirmModal;

    it('asks first, since closing ends the voting for everyone and cannot be undone', () => {
      render(poll({ canClose: true }));
      const closed: unknown[] = [];
      component.closePoll.subscribe(() => closed.push(true));

      closeButton().click();
      fixture.detectChanges();

      expect(modal().open()).toBe(true);
      expect(modal().destructive()).toBe(true);
      expect(modal().message()).toContain('no se puede deshacer');
      expect(closed).toEqual([]);
    });

    it('closes the poll once the student confirms, and only once', () => {
      render(poll({ canClose: true }));
      const closed: unknown[] = [];
      component.closePoll.subscribe(() => closed.push(true));
      closeButton().click();
      fixture.detectChanges();

      modal().confirm();
      fixture.detectChanges();

      expect(closed).toEqual([true]);
      expect(modal().open()).toBe(false);
    });

    it('leaves the poll open when the confirmation is cancelled', () => {
      render(poll({ canClose: true }));
      const closed: unknown[] = [];
      component.closePoll.subscribe(() => closed.push(true));
      closeButton().click();
      fixture.detectChanges();

      modal().cancel();
      fixture.detectChanges();

      expect(closed).toEqual([]);
      expect(modal().open()).toBe(false);
    });
  });

  it('offers to close only to who may close it, and only while it is open', () => {
    render(poll({ canClose: true }));
    expect(element.textContent).toContain('Cerrar encuesta');
    render(poll({ canClose: false, status: 'CLOSED' }));
    expect(element.textContent).not.toContain('Cerrar encuesta');
    expect(element.textContent).toContain('Cerrada');
    expect(component.canVote()).toBe(false);
  });
});
