import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { GenericTooltip } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CommentButtonComponent } from './comment-button.component';

describe('CommentButtonComponent', () => {
  let fixture: ComponentFixture<CommentButtonComponent>;
  let component: CommentButtonComponent;

  const fakeDictionary = {
    'community.thread.comments.add': 'Comentar',
    'community.thread.comments.toggleAria': 'Comentar. Comentarios: {{ count }}',
    'community.thread.comments.countAria': 'Comentarios: {{ count }}',
    'community.thread.comments.toggleConversationAria':
      'Comentar. Respuestas y comentarios: {{ count }}',
    'community.thread.comments.countConversationAria': 'Respuestas y comentarios: {{ count }}',
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CommentButtonComponent],
      providers: [provideFakeI18n(fakeDictionary)],
    }).compileComponents();

    fixture = TestBed.createComponent(CommentButtonComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('count', 3);
    fixture.detectChanges();
  });

  it('renders the icon button with its counter and an accessible name', () => {
    const button = (fixture.nativeElement as HTMLElement).querySelector('button');
    expect(button).not.toBeNull();
    expect(button?.getAttribute('aria-label')).toBe('Comentar. Comentarios: 3');
    expect(button?.textContent).toContain('3');
    expect(button?.getAttribute('aria-expanded')).toBe('false');
  });

  it('exposes the tooltip text', () => {
    const tooltip = fixture.debugElement.query(By.directive(GenericTooltip));
    expect((tooltip.componentInstance as GenericTooltip).text()).toBe('Comentar');
  });

  it('reflects the open composer in aria-expanded', () => {
    fixture.componentRef.setInput('expanded', true);
    fixture.detectChanges();

    const button = (fixture.nativeElement as HTMLElement).querySelector('button');
    expect(button?.getAttribute('aria-expanded')).toBe('true');
  });

  it('emits toggled when the button is clicked', () => {
    const toggled = vi.fn();
    component.toggled.subscribe(toggled);

    (fixture.nativeElement as HTMLElement).querySelector('button')?.click();

    expect(toggled).toHaveBeenCalledTimes(1);
  });

  it('shows a plain counter without a button when commenting is not allowed', () => {
    fixture.componentRef.setInput('interactive', false);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('button')).toBeNull();
    expect(compiled.textContent).toContain('3');
    expect(compiled.textContent).toContain('Comentarios: 3');
  });

  it('words the accessible name as answers and comments for the conversation variant', () => {
    fixture.componentRef.setInput('label', 'conversation');
    fixture.detectChanges();

    const button = (fixture.nativeElement as HTMLElement).querySelector('button');
    expect(button?.getAttribute('aria-label')).toBe('Comentar. Respuestas y comentarios: 3');
  });

  it('words the plain counter as answers and comments for the conversation variant', () => {
    fixture.componentRef.setInput('label', 'conversation');
    fixture.componentRef.setInput('interactive', false);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Respuestas y comentarios: 3',
    );
  });
});
