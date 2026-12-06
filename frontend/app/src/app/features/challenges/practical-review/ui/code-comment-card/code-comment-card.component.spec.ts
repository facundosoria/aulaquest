import { TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { CodeCommentCardComponent } from './code-comment-card.component';

describe('CodeCommentCardComponent', () => {
  it('shows the file name and line, names them for assistive tech and emits on click', () => {
    TestBed.configureTestingModule({
      imports: [CodeCommentCardComponent],
      providers: [provideSystemSettingsTesting(), provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(CodeCommentCardComponent);
    fixture.componentRef.setInput('path', 'src/main/Main.java');
    fixture.componentRef.setInput('line', 12);
    let activations = 0;
    fixture.componentInstance.activate.subscribe(() => activations++);
    fixture.detectChanges();

    const button = (fixture.nativeElement as HTMLElement).querySelector('button');
    expect(button?.textContent).toContain('Main.java');
    expect(button?.textContent).not.toContain('src/main');
    expect(button?.textContent).toContain('Línea 12');
    expect(button?.getAttribute('aria-label')).toContain('Main.java');
    expect(button?.getAttribute('aria-label')).toContain('12');
    button?.click();
    expect(activations).toBe(1);
  });
});
