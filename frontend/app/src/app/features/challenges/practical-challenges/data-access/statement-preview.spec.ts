import { ChallengeType } from './practical-challenges.models';
import {
  rendersStatementAsMarkdown,
  STATEMENT_PREVIEW_TYPES,
  supportsStatementPreview,
} from './statement-preview';

describe('statement-preview', () => {
  it('lists the architecture modeling type as the only previewable type today', () => {
    expect(STATEMENT_PREVIEW_TYPES).toEqual([ChallengeType.ArchitectureAndMicroservicesModeling]);
  });

  it('supports the preview for the architecture modeling type', () => {
    expect(supportsStatementPreview('ARCHITECTURE_AND_MICROSERVICES_MODELING')).toBe(true);
  });

  it('does not support the preview for the other challenge types', () => {
    expect(supportsStatementPreview(ChallengeType.AlgorithmsWithAutomaticTests)).toBe(false);
    expect(supportsStatementPreview(ChallengeType.Refactoring)).toBe(false);
    expect(supportsStatementPreview(ChallengeType.TimedHackathon)).toBe(false);
  });

  it('does not support the preview for an unknown, empty or missing type', () => {
    expect(supportsStatementPreview('SOMETHING_ELSE')).toBe(false);
    expect(supportsStatementPreview('')).toBe(false);
    expect(supportsStatementPreview(null)).toBe(false);
    expect(supportsStatementPreview(undefined)).toBe(false);
  });

  describe('rendersStatementAsMarkdown', () => {
    it('renders the architecture modeling statement, which has an authoring preview', () => {
      expect(rendersStatementAsMarkdown(ChallengeType.ArchitectureAndMicroservicesModeling)).toBe(
        true,
      );
    });

    it('renders the algorithms statement, which is the README of its template repository', () => {
      expect(rendersStatementAsMarkdown(ChallengeType.AlgorithmsWithAutomaticTests)).toBe(true);
    });

    it('shows the statement of the other challenge types as typed', () => {
      expect(rendersStatementAsMarkdown(ChallengeType.Refactoring)).toBe(false);
      expect(rendersStatementAsMarkdown(ChallengeType.TimedHackathon)).toBe(false);
    });

    it('shows the statement as typed for an unknown, empty or missing type', () => {
      expect(rendersStatementAsMarkdown('SOMETHING_ELSE')).toBe(false);
      expect(rendersStatementAsMarkdown('')).toBe(false);
      expect(rendersStatementAsMarkdown(null)).toBe(false);
      expect(rendersStatementAsMarkdown(undefined)).toBe(false);
    });
  });
});
