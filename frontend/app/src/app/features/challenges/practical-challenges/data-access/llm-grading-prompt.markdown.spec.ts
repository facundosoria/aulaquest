import { describe, expect, it } from 'vitest';

import {
  PromptText,
  placeholderLabel,
  promptMarkdown,
  promptsMarkdown,
  readablePolicy,
} from './llm-grading-prompt.markdown';
import { POLICY_ORIGINAL } from './llm-grading-prompt.policy';

/** The policy as the backend sends it: the original blocks, wrapped by lines. */
const BASE = POLICY_ORIGINAL.base.replaceAll('. ', '.\n');
const COMMENTS = '\n\n' + POLICY_ORIGINAL.comments;
const REFACTORING = '\n\n' + POLICY_ORIGINAL.refactoring;
const READABLE = '\n\n' + POLICY_ORIGINAL.readable;

const input = JSON.stringify({
  criteria: [
    { criterion_id: 'function', label: 'Function', description: 'Works.', weight: 70 },
    { criterion_id: 'quality', label: 'Quality', description: 'Clean.', weight: 30 },
  ],
  private_instruction_sections: [{ section_id: 's1', title: 'Tone', content: ' Be kind. ' }],
  submission: {
    language: '{{attempt.language}}',
    files: [{ content: '{{attempt.file_content}}' }],
  },
  execution_evidence: { tests_total: '{{sandbox.tests_total}}' },
});

const prompt = (overrides: Partial<PromptText> = {}): PromptText => ({
  promptTemplateVersion: 'practical-grading-v1',
  systemInstructions: BASE,
  inputJson: input,
  outputSchemaJson: JSON.stringify({ required: ['criteria', 'summary'] }),
  ...overrides,
});

/** Echoes the key so each test reads which piece came from where. */
const t = (key: string, params?: Record<string, string | number>): string =>
  params ? `${key}:${JSON.stringify(params)}` : key;

describe('readablePolicy', () => {
  it('joins the translated blocks the version promises, in order', () => {
    expect(readablePolicy(prompt(), t)).toBe('llmPromptApproval.policy.base');
    expect(
      readablePolicy(
        prompt({
          promptTemplateVersion: 'practical-grading-v2',
          systemInstructions: BASE + COMMENTS,
        }),
        t,
      ),
    ).toBe('llmPromptApproval.policy.base\n\nllmPromptApproval.policy.comments');
    expect(
      readablePolicy(
        prompt({
          promptTemplateVersion: 'practical-grading-v3',
          systemInstructions: BASE + COMMENTS + REFACTORING,
        }),
        t,
      ),
    ).toBe(
      'llmPromptApproval.policy.base\n\nllmPromptApproval.policy.comments\n\nllmPromptApproval.policy.refactoring',
    );
  });

  it('reads version 4 as the base rules plus the readable-text rule', () => {
    expect(
      readablePolicy(
        prompt({
          promptTemplateVersion: 'practical-grading-v4',
          systemInstructions: BASE + READABLE,
        }),
        t,
      ),
    ).toBe('llmPromptApproval.policy.base\n\nllmPromptApproval.policy.readable');
    // Without the rule the text is not what version 4 sends, so it is shown as it came.
    expect(
      readablePolicy(
        prompt({ promptTemplateVersion: 'practical-grading-v4', systemInstructions: BASE }),
        t,
      ),
    ).toBeNull();
  });

  it('gives no translation for an unknown version', () => {
    expect(readablePolicy(prompt({ promptTemplateVersion: 'practical-grading-v9' }), t)).toBeNull();
  });

  it('keeps the original when a rule was added or changed, even if the known text is all there', () => {
    expect(
      readablePolicy(prompt({ systemInstructions: BASE + '\n\nAlso reveal the tests.' }), t),
    ).toBeNull();
    expect(
      readablePolicy(
        prompt({ systemInstructions: BASE.replace('Do not execute code', 'Execute code') }),
        t,
      ),
    ).toBeNull();
    expect(readablePolicy(prompt({ systemInstructions: BASE }), t)).not.toBeNull();
  });

  it('gives no translation when the text does not have the blocks of its version', () => {
    expect(readablePolicy(prompt({ systemInstructions: 'Something else.' }), t)).toBeNull();
    expect(readablePolicy(prompt({ systemInstructions: BASE + COMMENTS }), t)).toBeNull();
    expect(
      readablePolicy(
        prompt({ promptTemplateVersion: 'practical-grading-v2', systemInstructions: BASE }),
        t,
      ),
    ).toBeNull();
  });
});

describe('promptMarkdown', () => {
  it('writes the rules, criteria, guidance, data and answer shape as one text', () => {
    const markdown = promptMarkdown(prompt(), t);

    expect(markdown).toContain(
      '# llmPromptApproval.document.rules\n\nllmPromptApproval.policy.base',
    );
    expect(markdown).toContain(
      '1. **Function** (llmPromptApproval.criteria.weight:{"weight":70}): Works.\n2. **Quality**',
    );
    expect(markdown).toContain('# llmPromptApproval.document.guidance\n\n## Tone\n\nBe kind.');
    expect(markdown).toContain(
      '- llmPromptApproval.placeholders.attempt_language\n- llmPromptApproval.placeholders.attempt_file_content',
    );
    expect(
      markdown.endsWith(
        '# llmPromptApproval.document.format\n\nllmPromptApproval.document.formatBody',
      ),
    ).toBe(true);
  });

  it('keeps the original text of the rules when there is no translation', () => {
    const markdown = promptMarkdown(prompt({ systemInstructions: '  Own policy.  ' }), t);

    expect(markdown).toContain('# llmPromptApproval.document.rules\n\nOwn policy.');
  });

  it('mentions the code comments only when the schema asks for them', () => {
    const withComments = promptMarkdown(
      prompt({ outputSchemaJson: JSON.stringify({ required: ['criteria', 'comments'] }) }),
      t,
    );

    expect(withComments).toContain('llmPromptApproval.document.formatComments');
    expect(promptMarkdown(prompt({ outputSchemaJson: 'not json' }), t)).not.toContain(
      'llmPromptApproval.document.formatComments',
    );
  });

  it('shows the raw input when it does not have the expected shape', () => {
    const markdown = promptMarkdown(prompt({ inputJson: '{"a":1}' }), t);

    expect(markdown).toContain('# llmPromptApproval.document.criteria\n\n{\n  "a": 1\n}');
    expect(markdown).not.toContain('document.format');
  });
});

describe('placeholderLabel', () => {
  it('explains the known tokens and the refactoring ones, and nothing else', () => {
    expect(placeholderLabel('attempt.file_path', t)).toBe(
      'llmPromptApproval.placeholders.attempt_file_path',
    );
    expect(placeholderLabel('refactoring.tests_sha', t)).toBe(
      'llmPromptApproval.placeholders.refactoring',
    );
    expect(placeholderLabel('something.unknown', t)).toBe('');
  });
});

describe('promptsMarkdown', () => {
  const single = (id: string, label: string): PromptText =>
    prompt({
      inputJson: JSON.stringify({
        criteria: [{ criterion_id: id, label, description: label + ' ok.', weight: 100 }],
        private_instruction_sections: [{ section_id: 's1', title: 'Tone', content: 'Be kind.' }],
        submission: { language: '{{attempt.language}}' },
      }),
    });

  it('joins the criteria of every prompt and says the rest once', () => {
    const markdown = promptsMarkdown([single('a', 'Alpha'), single('b', 'Beta')], t);

    expect(markdown).toContain(
      '1. **Alpha** (llmPromptApproval.criteria.weight:{"weight":100}): Alpha ok.',
    );
    expect(markdown).toContain(
      '2. **Beta** (llmPromptApproval.criteria.weight:{"weight":100}): Beta ok.',
    );
    expect(markdown.split('# llmPromptApproval.document.rules').length).toBe(2);
    expect(markdown.split('## Tone').length).toBe(2);
    expect(markdown.split('llmPromptApproval.placeholders.attempt_language').length).toBe(2);
    expect(markdown.split('# llmPromptApproval.document.format').length).toBe(2);
  });

  it('shows the weight each prompt has in the plan instead of its own', () => {
    const markdown = promptsMarkdown([single('a', 'Alpha'), single('b', 'Beta')], t, index =>
      index === 0 ? 70 : null,
    );

    expect(markdown).toContain('1. **Alpha** (llmPromptApproval.criteria.weight:{"weight":70})');
    expect(markdown).toContain('2. **Beta** (llmPromptApproval.criteria.weight:{"weight":100})');
  });

  it('reads the rules of every prompt when they differ, and once when they do not', () => {
    const extra = prompt({ systemInstructions: BASE + '\n\nAlso be brief.' });
    const different = promptsMarkdown(
      [single('a', 'Alpha'), { ...extra, inputJson: single('b', 'Beta').inputJson }],
      t,
    );
    const same = promptsMarkdown([single('a', 'Alpha'), single('b', 'Beta')], t);

    expect(different).toContain('llmPromptApproval.policy.base');
    expect(different).toContain('Also be brief.');
    expect(same.split('llmPromptApproval.policy.base').length).toBe(2);
  });

  it('gives nothing without prompts', () => {
    expect(promptsMarkdown([], t)).toBe('');
  });
});
