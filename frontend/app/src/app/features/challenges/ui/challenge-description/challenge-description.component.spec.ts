import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { LoggerService } from '../../../../core/logger/logger.service';

import { ChallengeDescriptionComponent } from './challenge-description.component';

describe('ChallengeDescriptionComponent', () => {
  let fixture: ComponentFixture<ChallengeDescriptionComponent>;

  function render(description: string | null): HTMLElement {
    fixture.componentRef.setInput('description', description);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    return host.querySelector<HTMLElement>('.challenge-description-html')!;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ChallengeDescriptionComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(ChallengeDescriptionComponent);
  });

  it('renders an HTML description with its format instead of its tags', () => {
    const body = render('<p>Hola <strong>mundo</strong></p><ul><li>uno</li></ul>');
    expect(body.textContent).toBe('Hola mundouno');
    expect(body.querySelector('strong')?.textContent).toBe('mundo');
    expect(body.querySelectorAll('li').length).toBe(1);
    expect(body.innerHTML).not.toContain('&lt;p&gt;');
  });

  it('turns a plain text description saved before the redesign into paragraphs', () => {
    const body = render('Primera línea\nSegunda\n\nOtro párrafo con 2 < 3 y a > b');
    expect(body.querySelectorAll('p').length).toBe(2);
    expect(body.querySelector('br')).not.toBeNull();
    expect(body.textContent).toContain('2 < 3 y a > b');
  });

  it('drops scripts, event handlers and unsafe links', () => {
    const body = render(
      '<p onclick="bad()">Texto</p><script>bad()</script><a href="javascript:bad()">x</a>',
    );
    expect(body.querySelector('script')).toBeNull();
    expect(body.querySelector('[onclick]')).toBeNull();
    expect(body.querySelector('a')?.hasAttribute('href')).toBe(false);
  });

  it('opens safe links in a new tab without access to the opener', () => {
    const link = render('<p><a href="https://example.org">sitio</a></p>').querySelector('a')!;
    expect(link.getAttribute('href')).toBe('https://example.org');
    expect(link.getAttribute('rel')).toBe('noopener noreferrer');
  });

  it('keeps the allowed inline styles of the professor and drops the unsafe ones', () => {
    const body = render(
      '<div style="background:#080816;color:#e2e8f0;position:fixed;background-image:url(x)">' +
        '<h1 style="color:#00f5ff">Título</h1></div>',
    );
    const box = body.querySelector<HTMLElement>('div')!;
    expect(box.style.backgroundColor).not.toBe('');
    expect(box.style.color).not.toBe('');
    expect(box.style.position).toBe('');
    expect(box.getAttribute('style')).not.toContain('url(');
    expect(body.querySelector<HTMLElement>('h1')!.style.color).not.toBe('');
  });

  it('renders nothing for an empty description', () => {
    expect(render(null).innerHTML).toBe('');
  });

  it('warns the student and logs it, without the content, when the guard refuses the markup', () => {
    const logger = TestBed.inject(LoggerService);
    const error = vi.spyOn(logger, 'error').mockImplementation(() => undefined);
    const parse = DOMParser.prototype.parseFromString;
    let calls = 0;
    const spy = vi.spyOn(DOMParser.prototype, 'parseFromString').mockImplementation(function (
      this: DOMParser,
      text,
      type,
    ) {
      // Each sanitization reads the text twice (DOMPurify, then the link pass): the fourth read is the
      // body of the second sanitization.
      const sanitizedRead = text === '<p>secreto del profesor</p>';
      if (sanitizedRead) calls += 1;
      return parse.call(this, sanitizedRead && calls === 4 ? '<p>changed</p>' : text, type);
    });
    try {
      render('<p>secreto del profesor</p>');
      fixture.detectChanges();
    } finally {
      spy.mockRestore();
    }
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('[data-testid="description-as-text"]')).not.toBeNull();
    expect(host.querySelector('.challenge-description-html')?.textContent).toBe(
      'secreto del profesor',
    );
    expect(error).toHaveBeenCalledTimes(1);
    expect(JSON.stringify(error.mock.calls)).not.toContain('secreto');
  });

  it('shows no notice for a description that passes the guard', () => {
    render('<p>Hola</p>');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[data-testid="description-as-text"]'),
    ).toBeNull();
  });
});
