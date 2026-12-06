import { ApplicationRef } from '@angular/core';
import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';

import { SubmissionDiff } from '../../data-access/attempt-feedback.models';
import { CODE_TOKENIZER, SubmissionCodeViewerComponent } from './submission-code-viewer.component';

const diff: SubmissionDiff = {
  attemptId: 'a1',
  baseSha: 'a'.repeat(40),
  submittedSha: 'b'.repeat(40),
  truncated: false,
  files: [
    {
      path: 'src/Calc.java',
      previousPath: null,
      status: 'MODIFIED',
      additions: 1,
      deletions: 0,
      patch: '@@ -1,2 +1,3 @@\n int a;\n+int b;\n int c;',
    },
  ],
};

describe('SubmissionCodeViewerComponent highlighting with a late tokenizer', () => {
  it('colours every row, hunk-adjacent rows included, once the tokenizer resolves', async () => {
    let release: () => void = () => undefined;
    const gate = new Promise<void>(resolve => (release = resolve));
    const fakeTokenizer = (text: string): { offset: number; type: string }[][] =>
      text.split('\n').map(line => (line === '' ? [] : [{ offset: 0, type: 'keyword.java' }]));

    TestBed.configureTestingModule({
      imports: [SubmissionCodeViewerComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideFakeI18n(),
        {
          provide: CODE_TOKENIZER,
          useValue: (): Promise<typeof fakeTokenizer> => gate.then(() => fakeTokenizer),
        },
      ],
    });
    const fixture: ComponentFixture<SubmissionCodeViewerComponent> = TestBed.createComponent(
      SubmissionCodeViewerComponent,
    );
    fixture.componentRef.setInput('changesState', 'ready');
    fixture.componentRef.setInput('filesState', 'ready');
    fixture.componentRef.setInput('languageCode', 'JAVA');
    fixture.componentRef.setInput('diff', diff);
    fixture.detectChanges();

    release();
    await new Promise(resolve => setTimeout(resolve, 0));
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const rows = Array.from(root.querySelectorAll<HTMLElement>('.row[data-file="src/Calc.java"]'));
    expect(rows.length).toBe(3);
    for (const row of rows) {
      expect(row.querySelector('.tok-keyword')).not.toBeNull();
    }
  });
});
