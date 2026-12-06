import '@angular/compiler';
import { ChangeDetectionStrategy, Component, input, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChatPanelView } from '../../data-access/chat-panel.models';
import { ChatPanelComponent } from './chat-panel.component';

@Component({
  selector: 'app-chat-panel-host',
  standalone: true,
  imports: [ChatPanelComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-chat-panel [view]="view()" (back)="registerBack()" (closed)="registerClose()">
      <span class="projected-tools" chatPanelTools>Tools</span>
      <p class="projected-content">Content</p>
      <span class="projected-footer" chatPanelFooter>Footer</span>
    </app-chat-panel>
  `,
})
class ChatPanelHostComponent {
  readonly view = input<ChatPanelView>('list');
  readonly backCount = signal(0);

  readonly closeCount = signal(0);
  registerBack(): void {
    this.backCount.update(count => count + 1);
  }
  registerClose(): void {
    this.closeCount.update(count => count + 1);
  }
}

describe('ChatPanelComponent', () => {
  let fixture: ComponentFixture<ChatPanelHostComponent>;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatPanelHostComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatPanelHostComponent);
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
  });

  function render(view: ChatPanelView): HTMLElement {
    fixture.componentRef.setInput('view', view);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders the title of the open chat without a section eyebrow', () => {
    const element = render('list');

    expect(element.querySelector('.panel-eyebrow')).toBeNull();
    expect(element.querySelector('h2')?.textContent?.trim()).toBe('Mensajes');
  });

  it('offers a named close control in both views and emits it once', () => {
    const element = render('list');
    const close = element.querySelector<HTMLButtonElement>('.panel-close');

    expect(close?.getAttribute('aria-label')).toBe('Cerrar mensajes');
    close?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.closeCount()).toBe(1);

    render('conversation');
    expect(element.querySelector('.panel-close')).not.toBeNull();
  });

  it('shows the footer only in the list view', () => {
    const element = render('list');
    expect(element.querySelector('.panel-footer .projected-footer')).not.toBeNull();

    render('conversation');
    expect(element.querySelector('.projected-footer')).toBeNull();
  });

  it('hides the back control and renders the tools in the list view', () => {
    const element = render('list');

    expect(element.querySelector('.panel-back')).toBeNull();
    expect(element.querySelector('.projected-tools')).not.toBeNull();
  });

  it('shows the back control with an accessible name and hides the tools in the conversation view', () => {
    const element = render('conversation');
    const back = element.querySelector('.panel-back');

    expect(back).not.toBeNull();
    expect(back?.getAttribute('aria-label')).toBe('Volver a la lista');
    expect(back?.querySelector('generic-icon')).not.toBeNull();
    expect(back?.querySelector('svg path[d="M19 12H5"]')).toBeNull();
    expect(element.querySelector('.projected-tools')).toBeNull();
  });

  it('emits back once when the back control is clicked', () => {
    const element = render('conversation');

    element.querySelector<HTMLButtonElement>('.panel-back')?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.backCount()).toBe(1);
  });

  it('renders the projected content in both views', () => {
    const element = render('list');
    expect(element.querySelector('.projected-content')).not.toBeNull();

    render('conversation');
    expect(element.querySelector('.projected-content')).not.toBeNull();
  });
});
