import { ApiError } from '../../../core/models/problem-details.model';
import {
  normalizeQuestionTag,
  parseQuestionTags,
  questionServerErrors,
  validateQuestion,
} from './question-editor.validation';

describe('question editor validation', () => {
  const valid = { title: 'How does Spring work?', contentMarkdown: '**Hello**', tags: ['java'] };

  it('matches backend UTF-16 title/body and Unicode whitespace rules', () => {
    expect(validateQuestion(valid)).toEqual({});
    expect(validateQuestion({ ...valid, title: '😀'.repeat(5) })).toEqual({});
    expect(
      validateQuestion({ ...valid, title: '\u00a0'.repeat(10), contentMarkdown: '\u2003' }),
    ).toEqual({ title: 'title', contentMarkdown: 'body' });
    expect(validateQuestion({ ...valid, contentMarkdown: 'x'.repeat(30001) })).toEqual({
      contentMarkdown: 'body',
    });
    expect(validateQuestion({ ...valid, title: 'Valid title\0' })).toEqual({ title: 'title' });
  });

  it('normalizes tags without losing programming punctuation and rejects expanded or empty names', () => {
    expect(normalizeQuestionTag('  ÁNGULAR\u2003C++  ')).toBe('angular-c++');
    expect(parseQuestionTags('java, Spring Boot,')).toEqual(['java', 'Spring Boot']);
    expect(normalizeQuestionTag('\ufeff')).toBe('\ufeff');
    expect(normalizeQuestionTag('\u001cJava\u001d')).toBe('java');
    expect(normalizeQuestionTag('java\u001cspring')).toBe('java\u001cspring');
    expect(validateQuestion({ ...valid, tags: ['😀'.repeat(50)] })).toEqual({});
    expect(validateQuestion({ ...valid, tags: [] })).toEqual({});
    for (const tags of [
      Array.from({ length: 6 }, () => 'java'),
      ['😀'.repeat(51)],
      ['가'.repeat(26)],
      ['\u0301'],
      ['a\0'],
    ]) {
      expect(validateQuestion({ ...valid, tags })).toEqual({ tags: 'tags' });
    }
  });

  it('maps wire field values after interception and ignores untrusted message text', () => {
    const problem = {
      type: 'validation-failed',
      title: 'Invalid',
      status: 422,
      detail: '',
      instance: '',
      requestId: '',
      errors: [
        { field: 'content_markdown', code: 'VALIDATION', params: {}, message: 'raw body' },
        { field: 'tags[0].<list element>', code: 'VALIDATION', params: {}, message: 'raw tags' },
      ],
    };
    const failure = new ApiError(problem, 'validation-failed');
    expect(questionServerErrors(failure)).toEqual({
      contentMarkdown: 'serverField',
      tags: 'serverField',
    });
  });
});
