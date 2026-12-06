import { prettyJson, promptInputView } from './llm-grading-prompt.models';

describe('llm grading prompt models', () => {
  describe('promptInputView', () => {
    const input = JSON.stringify({
      criteria: [
        { criterion_id: 'a', label: 'Label A', description: 'Desc A', weight: 60.5 },
        { criterion_id: 'b', label: 'Label B', description: 'Desc B', weight: 39.5 },
      ],
      private_instruction_sections: [{ section_id: 's', title: 'Title', content: 'Body' }],
      submission: {
        language: '{{attempt.language}}',
        statement: '{{ attempt.frozen_statement }}',
        files: [{ path: '{{attempt.file_path}}', content: '{{attempt.file_path}}' }],
      },
      execution_evidence: { tests_total: '{{sandbox.tests_total}}' },
      refactoring_evidence: { behavior: { preserved: '{{refactoring.behavior_preserved}}' } },
    });

    it('lists the criteria and the private guidance with their stored names', () => {
      const view = promptInputView(input);

      expect(view?.criteria).toEqual([
        { criterionId: 'a', label: 'Label A', description: 'Desc A', weight: 60.5 },
        { criterionId: 'b', label: 'Label B', description: 'Desc B', weight: 39.5 },
      ]);
      expect(view?.privateSections).toEqual([{ sectionId: 's', title: 'Title', content: 'Body' }]);
    });

    it('collects each marker of an attempt once, in order of appearance', () => {
      expect(promptInputView(input)?.placeholders).toEqual([
        'attempt.language',
        'attempt.frozen_statement',
        'attempt.file_path',
        'sandbox.tests_total',
        'refactoring.behavior_preserved',
      ]);
    });

    it('does not take markers written by the teacher in the criteria for per-attempt data', () => {
      const view = promptInputView(
        JSON.stringify({
          criteria: [{ criterion_id: 'a', label: '{{x.y}}', description: '', weight: 100 }],
        }),
      );

      expect(view?.placeholders).toEqual([]);
    });

    it('tolerates missing and malformed members instead of failing', () => {
      const view = promptInputView(
        JSON.stringify({
          criteria: [{ weight: 'x' }, 'text', null],
          private_instruction_sections: 3,
        }),
      );

      expect(view?.criteria).toEqual([
        { criterionId: '', label: '', description: '', weight: Number.NaN },
      ]);
      expect(view?.privateSections).toEqual([]);
    });

    it('gives nothing for text that is not the expected object', () => {
      expect(promptInputView('not json')).toBeNull();
      expect(promptInputView('[]')).toBeNull();
      expect(promptInputView('{"other": true}')).toBeNull();
      expect(promptInputView('')).toBeNull();
    });
  });

  describe('prettyJson', () => {
    it('re-indents valid JSON', () => {
      expect(prettyJson('{"a":1}')).toBe('{\n  "a": 1\n}');
    });

    it('returns text that is not JSON as it came', () => {
      expect(prettyJson('plain text')).toBe('plain text');
    });
  });
});
