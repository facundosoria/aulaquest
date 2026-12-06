import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import pt from '../../../../../assets/i18n/pt.json';

import { previewExecutionErrorKey } from './preview-execution-error';

describe('preview execution errors', () => {
  it.each([
    ['GIT_CONFIGURATION', 'gitConfiguration'],
    ['SNAPSHOT_CREATION', 'snapshotCreation'],
    ['SNAPSHOT_PERSISTENCE', 'snapshotPersistence'],
    ['SANDBOX_DISPATCH', 'sandboxDispatch'],
  ] as const)('translates %s in all supported languages', (stage, key) => {
    expect(previewExecutionErrorKey(`PRACTICAL_PREVIEW_${stage}_FAILED`)).toBe(
      `practicalAuthoringV2.previewErrors.${key}`,
    );
    for (const dictionary of [es, en, pt]) {
      expect(dictionary.practicalAuthoringV2.previewErrors[key].trim()).not.toBe('');
    }
  });

  it('translates the local-mode draft refusal in all supported languages', () => {
    expect(previewExecutionErrorKey('PRACTICAL_PREVIEW_LOCAL_DRAFT_UNSUPPORTED')).toBe(
      'practicalAuthoringV2.previewErrors.localDraftUnsupported',
    );
    for (const dictionary of [es, en, pt]) {
      expect(dictionary.practicalAuthoringV2.previewErrors.localDraftUnsupported.trim()).not.toBe(
        '',
      );
    }
  });

  it('translates the refactoring compilation failure apart from infrastructure failures', () => {
    expect(previewExecutionErrorKey('PRACTICAL_REFACTORING_PREVIEW_COMPILATION_FAILED')).toBe(
      'practicalAuthoringV2.previewErrors.compilationFailed',
    );
    for (const dictionary of [es, en, pt]) {
      expect(dictionary.practicalAuthoringV2.previewErrors.compilationFailed.trim()).not.toBe('');
    }
  });

  it('leaves missing and unknown codes to the existing generic fallback', () => {
    expect(previewExecutionErrorKey(undefined)).toBeUndefined();
    expect(previewExecutionErrorKey(null)).toBeUndefined();
    expect(previewExecutionErrorKey('UNKNOWN_ERROR')).toBeUndefined();
  });
});
