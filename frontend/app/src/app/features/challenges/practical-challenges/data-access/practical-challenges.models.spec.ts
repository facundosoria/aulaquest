import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  AttemptStatus,
  ChallengeType,
  CorrectionReason,
  EvaluationStatus,
  EvaluationVerdict,
  CREATABLE_WORKSPACE_TYPES,
  FORM_PRACTICAL_TYPES,
  SUPPORTED_PRACTICAL_MODALITIES,
  isCreatableWorkspaceType,
  fixedLanguageOf,
  ProgrammingLanguage,
  isSupportedModality,
} from './practical-challenges.models';

describe('Practical challenge models', () => {
  it('lists every type the form has a flow for, workspace types first', () => {
    expect(FORM_PRACTICAL_TYPES).toEqual([
      ...CREATABLE_WORKSPACE_TYPES,
      ChallengeType.SqlQuery,
      ChallengeType.VirtualPeerCodeReview,
      ChallengeType.BugHunting,
      ChallengeType.CodeCompletion,
    ]);
  });
  it('keeps the SQL query in SQL', () => {
    expect(fixedLanguageOf(ChallengeType.SqlQuery)).toBe(ProgrammingLanguage.Sql);
    expect(fixedLanguageOf(ChallengeType.AlgorithmsWithAutomaticTests)).toBeUndefined();
  });
  it('mirrors every challenge type of the microservice', () => {
    expect(Object.values(ChallengeType) as string[]).toEqual([
      'ALGORITHMS_WITH_AUTOMATIC_TESTS',
      'REFACTORING',
      'TIMED_HACKATHON',
      'ARCHITECTURE_AND_MICROSERVICES_MODELING',
      'CODE_COMPLETION',
      'BUG_HUNTING',
      'BUG_FIXING',
      'VIRTUAL_PEER_CODE_REVIEW',
      'SOKOBAN_CODE_GATES',
      'SQL_QUERY',
    ]);
  });

  describe('isCreatableWorkspaceType', () => {
    it('accepts the workspace types the challenge form creates', () => {
      expect(CREATABLE_WORKSPACE_TYPES).toEqual([
        ChallengeType.AlgorithmsWithAutomaticTests,
        ChallengeType.BugFixing,
        ChallengeType.Refactoring,
        ChallengeType.ArchitectureAndMicroservicesModeling,
      ]);
      expect(isCreatableWorkspaceType('BUG_FIXING')).toBe(true);
      expect(isCreatableWorkspaceType('ARCHITECTURE_AND_MICROSERVICES_MODELING')).toBe(true);
      expect(isCreatableWorkspaceType('ALGORITHMS_WITH_AUTOMATIC_TESTS')).toBe(true);
      expect(isCreatableWorkspaceType('REFACTORING')).toBe(true);
    });

    it('accepts the SQL query the form creates, which is not a workspace modality', () => {
      expect(isCreatableWorkspaceType('SQL_QUERY')).toBe(true);
      expect(isSupportedModality('SQL_QUERY')).toBe(false);
    });

    it('accepts the SQL query the form creates, which is not a workspace modality', () => {
      expect(isCreatableWorkspaceType('SQL_QUERY')).toBe(true);
      expect(isSupportedModality('SQL_QUERY')).toBe(false);
    });

    it('rejects the inline types, the types without a flow and missing values', () => {
      expect(isCreatableWorkspaceType('BUG_HUNTING')).toBe(false);
      expect(isCreatableWorkspaceType('TIMED_HACKATHON')).toBe(false);
      expect(isCreatableWorkspaceType(undefined)).toBe(false);
    });
  });

  it('has an end-user label for every modality', () => {
    for (const modality of Object.values(ChallengeType)) {
      expect(spanishI18n().has(`practicalLabels.modality.${modality}`)).toBe(true);
    }
  });

  describe('isSupportedModality', () => {
    it('accepts a modality the workspace can host', () => {
      expect(SUPPORTED_PRACTICAL_MODALITIES).toContain(ChallengeType.AlgorithmsWithAutomaticTests);
      expect(isSupportedModality(ChallengeType.AlgorithmsWithAutomaticTests)).toBe(true);
      expect(isSupportedModality(ChallengeType.BugFixing)).toBe(true);
    });

    it('accepts the architecture modeling modality', () => {
      expect(SUPPORTED_PRACTICAL_MODALITIES).toEqual([
        ChallengeType.AlgorithmsWithAutomaticTests,
        ChallengeType.BugFixing,
        ChallengeType.ArchitectureAndMicroservicesModeling,
      ]);
      expect(isSupportedModality(ChallengeType.ArchitectureAndMicroservicesModeling)).toBe(true);
    });

    it('rejects a known modality that is not hostable yet', () => {
      expect(isSupportedModality(ChallengeType.Refactoring)).toBe(false);
    });

    it('rejects unknown or missing values', () => {
      expect(isSupportedModality('SOMETHING_ELSE')).toBe(false);
      expect(isSupportedModality('')).toBe(false);
      expect(isSupportedModality(null)).toBe(false);
      expect(isSupportedModality(undefined)).toBe(false);
    });
  });

  it('mirrors every evaluation status of the microservice', () => {
    expect(Object.values(EvaluationStatus) as string[]).toEqual([
      'PARTIAL_PENDING',
      'COMPLETED',
      'NO_COMPILE',
      'ERROR',
    ]);
  });

  it('has an end-user label for every attempt status, evaluation status and verdict', () => {
    const i18n = spanishI18n();
    for (const status of Object.values(AttemptStatus)) {
      expect(i18n.has(`practicalUi.attemptStatus.${status}`)).toBe(true);
    }
    for (const status of Object.values(EvaluationStatus)) {
      expect(i18n.has(`practicalUi.evaluationStatus.${status}`)).toBe(true);
    }
    for (const verdict of Object.values(EvaluationVerdict)) {
      expect(i18n.has(`practicalUi.evaluationVerdict.${verdict}`)).toBe(true);
    }
  });

  it('mirrors every correction reason of the microservice with a label', () => {
    expect(Object.values(CorrectionReason) as string[]).toEqual([
      'STUDENT_NO_COMPILE',
      'ENVIRONMENT_COMPILE_ERROR',
      'STUDENT_JVM_EXIT',
      'ENVIRONMENT_UNEXPECTED_EXIT',
      'RETRY_EXHAUSTED',
    ]);
    for (const reason of Object.values(CorrectionReason)) {
      expect(spanishI18n().has(`practicalLabels.correctionReason.${reason}`)).toBe(true);
    }
  });
});
