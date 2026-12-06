import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { InvitationCodeChipComponent } from './invitation-code-chip.component';

describe('InvitationCodeChipComponent', () => {
  let fixture: ComponentFixture<InvitationCodeChipComponent>;
  let component: InvitationCodeChipComponent;
  let host: HTMLElement;

  function render(code: string, layout: 'inline' | 'box' = 'inline'): void {
    fixture.componentRef.setInput('code', code);
    fixture.componentRef.setInput('layout', layout);
    fixture.detectChanges();
  }

  /** The navigator's own clipboard before any stub, so each test leaves it as it found it. */
  const ownClipboard = Object.getOwnPropertyDescriptor(navigator, 'clipboard');

  function stubClipboard(writeText: (text: string) => Promise<void>): void {
    // defineProperty and not assignment: another spec may leave clipboard read-only.
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
  }

  afterEach(() => {
    if (ownClipboard) {
      Object.defineProperty(navigator, 'clipboard', ownClipboard);
    } else {
      // Drops the stub, so the prototype's clipboard shows through again.
      Reflect.deleteProperty(navigator, 'clipboard');
    }
  });

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [InvitationCodeChipComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(InvitationCodeChipComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
  });

  it('shows the code with its caption and copy button', () => {
    render('FRONT-2026');

    expect(host.querySelector('.invitation-code')?.textContent).toContain('FRONT-2026');
    expect(host.textContent).toContain('Copiar');
  });

  it('labels only the framed box for screen readers', () => {
    render('FRONT-2026', 'inline');
    expect(host.querySelector('.invitation')?.getAttribute('aria-label')).toBeNull();

    render('FRONT-2026', 'box');
    expect(host.classList).toContain('box');
    expect(host.querySelector('.invitation')?.getAttribute('aria-label')).toBeTruthy();
  });

  it('copies the code to the clipboard', async () => {
    render('FRONT-2026');
    let copiedText = '';
    stubClipboard((text: string) => {
      copiedText = text;
      return Promise.resolve();
    });

    await component.copy();

    expect(copiedText).toBe('FRONT-2026');
    expect(component.copied()).toBe(true);
  });

  it('handles a clipboard failure gracefully', async () => {
    render('FRONT-2026');
    stubClipboard(() => Promise.reject(new Error('Permission denied')));

    await component.copy();

    expect(component.copied()).toBe(false);
  });

  it('does nothing without a code', async () => {
    render('');

    await component.copy();

    expect(component.copied()).toBe(false);
  });
});
