import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { VoteButtonsComponent } from './vote-buttons.component';

describe('VoteButtonsComponent', () => {
  let fixture: ComponentFixture<VoteButtonsComponent>;
  let component: VoteButtonsComponent;

  const fakeDictionary = {
    'community.votes.upvote': 'Votar a favor',
    'community.votes.downvote': 'Votar en contra',
    'community.votes.score': 'Puntuación: {{ score }}',
    'community.votes.ownContent': 'No podés votar tu propio contenido',
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [VoteButtonsComponent],
      providers: [provideFakeI18n(fakeDictionary)],
    }).compileComponents();

    fixture = TestBed.createComponent(VoteButtonsComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('score', 10);
    fixture.componentRef.setInput('myVote', 0);
    fixture.componentRef.setInput('disabled', false);
    fixture.componentRef.setInput('isVoting', false);
    fixture.detectChanges();
  });

  it('renders initial score and unpressed buttons', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const scoreEl = compiled.querySelector('.community-vote-score');
    expect(scoreEl?.querySelector('[aria-hidden="true"]')?.textContent?.trim()).toBe('10');
    expect(scoreEl?.querySelector('.tpi-sr-only')?.textContent?.trim()).toBe('Puntuación: 10');

    const buttons = compiled.querySelectorAll<HTMLButtonElement>('button');
    expect(buttons.length).toBe(2);
    expect(buttons[0].getAttribute('aria-pressed')).toBe('false');
    expect(buttons[1].getAttribute('aria-pressed')).toBe('false');
  });

  it('emits +1 when upvote button is clicked', () => {
    const voteSpy = vi.fn();
    component.vote.subscribe(voteSpy);

    const compiled = fixture.nativeElement as HTMLElement;
    const upvoteBtn = compiled.querySelectorAll<HTMLButtonElement>('button')[0];
    upvoteBtn.click();

    expect(voteSpy).toHaveBeenCalledWith(1);
  });

  it('emits -1 when downvote button is clicked', () => {
    const voteSpy = vi.fn();
    component.vote.subscribe(voteSpy);

    const compiled = fixture.nativeElement as HTMLElement;
    const downvoteBtn = compiled.querySelectorAll<HTMLButtonElement>('button')[1];
    downvoteBtn.click();

    expect(voteSpy).toHaveBeenCalledWith(-1);
  });

  it('reflects active upvote state with aria-pressed and classes', () => {
    fixture.componentRef.setInput('myVote', 1);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const buttons = compiled.querySelectorAll<HTMLButtonElement>('button');
    expect(buttons[0].getAttribute('aria-pressed')).toBe('true');
    expect(buttons[0].classList.contains('is-active-up')).toBe(true);

    const scoreEl = compiled.querySelector('.community-vote-score');
    expect(scoreEl?.classList.contains('is-upvoted')).toBe(true);
  });

  it('reflects active downvote state with aria-pressed and classes', () => {
    fixture.componentRef.setInput('myVote', -1);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const buttons = compiled.querySelectorAll<HTMLButtonElement>('button');
    expect(buttons[1].getAttribute('aria-pressed')).toBe('true');
    expect(buttons[1].classList.contains('is-active-down')).toBe(true);

    const scoreEl = compiled.querySelector('.community-vote-score');
    expect(scoreEl?.classList.contains('is-downvoted')).toBe(true);
  });

  it('disables both buttons without emitting and explains why when the content is own', () => {
    fixture.componentRef.setInput('ownContent', true);
    fixture.detectChanges();

    const voteSpy = vi.fn();
    component.vote.subscribe(voteSpy);

    const compiled = fixture.nativeElement as HTMLElement;
    const buttons = compiled.querySelectorAll<HTMLButtonElement>('button');
    expect(buttons[0].disabled).toBe(true);
    expect(buttons[1].disabled).toBe(true);
    expect(compiled.querySelector('[title]')).toBeNull();
    expect(compiled.querySelector('.community-vote-own')?.textContent?.trim()).toBe(
      'No podés votar tu propio contenido',
    );

    component.onUpvote();
    component.onDownvote();
    expect(voteSpy).not.toHaveBeenCalled();
  });

  it('leaves the buttons enabled and on content from someone else', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const buttons = compiled.querySelectorAll<HTMLButtonElement>('button');
    expect(buttons[0].disabled).toBe(false);
    expect(buttons[1].disabled).toBe(false);
    expect(compiled.querySelector('[title]')).toBeNull();
    expect(compiled.querySelector('.community-vote-own')).toBeNull();
  });

  it('stacks the buttons by default and lays them in a row when horizontal', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const pill = compiled.querySelector('.community-vote-pill');
    expect(pill?.classList.contains('is-vertical')).toBe(true);

    fixture.componentRef.setInput('orientation', 'horizontal');
    fixture.detectChanges();
    expect(pill?.classList.contains('is-vertical')).toBe(false);

    fixture.componentRef.setInput('orientation', 'vertical');
    fixture.detectChanges();

    expect(pill?.classList.contains('is-vertical')).toBe(true);
    const order = Array.from(pill?.children ?? []).map(child =>
      child.classList.contains('community-vote-score') ? 'score' : child.tagName.toLowerCase(),
    );
    expect(order.slice(0, 3)).toEqual(['button', 'score', 'button']);
  });

  it('does not emit when disabled is true', () => {
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    const voteSpy = vi.fn();
    component.vote.subscribe(voteSpy);

    const compiled = fixture.nativeElement as HTMLElement;
    const buttons = compiled.querySelectorAll<HTMLButtonElement>('button');
    buttons[0].click();
    buttons[1].click();

    expect(voteSpy).not.toHaveBeenCalled();
    expect(buttons[0].disabled).toBe(true);
    expect(buttons[1].disabled).toBe(true);
  });

  it('does not emit when isVoting is true', () => {
    fixture.componentRef.setInput('isVoting', true);
    fixture.detectChanges();

    const voteSpy = vi.fn();
    component.vote.subscribe(voteSpy);

    const compiled = fixture.nativeElement as HTMLElement;
    const buttons = compiled.querySelectorAll<HTMLButtonElement>('button');
    buttons[0].click();
    buttons[1].click();

    expect(voteSpy).not.toHaveBeenCalled();
    expect(buttons[0].disabled).toBe(true);
    expect(buttons[1].disabled).toBe(true);
  });
});
