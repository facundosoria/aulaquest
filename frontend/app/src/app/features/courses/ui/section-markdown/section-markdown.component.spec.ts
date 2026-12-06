import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SectionMarkdownComponent } from './section-markdown.component';

describe('SectionMarkdownComponent', () => {
  let fixture: ComponentFixture<SectionMarkdownComponent>;

  const render = (markdown: string, topHeadingLevel?: 2 | 3 | 4 | 5 | 6): HTMLElement => {
    fixture.componentRef.setInput('markdown', markdown);
    if (topHeadingLevel) fixture.componentRef.setInput('topHeadingLevel', topHeadingLevel);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [SectionMarkdownComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(SectionMarkdownComponent);
  });

  it('renders Markdown as HTML and not as the characters the author typed', () => {
    const host = render('# Tema\n\nTexto con **negrita**');

    expect(host.querySelector('h2')?.textContent).toBe('Tema');
    expect(host.querySelector('strong')?.textContent).toBe('negrita');
    expect(host.textContent).not.toContain('**');
    expect(host.textContent).not.toContain('# Tema');
  });

  it('places a # one level under the heading that opens the section', () => {
    const host = render('# Tema', 4);

    expect(host.querySelector('h4')?.textContent).toBe('Tema');
    expect(host.querySelector('h2, h3')).toBeNull();
  });

  it('removes scripts from the text', () => {
    const host = render('Hola\n\n<script>alert("x")</script>');

    expect(host.querySelector('script')).toBeNull();
  });

  it('shows a fenced block with the code block of the UI kit', () => {
    const host = render('```java\nint a = 1;\n```');

    expect(host.querySelector('generic-code-block')).not.toBeNull();
  });
});
