import { describe, expect, it } from 'vitest';

import { ChallengeType } from '../practical-challenges/data-access/practical-challenges.models';
import {
  type AuthoringDestination,
  challengeAuthoringDestination,
} from './challenge-authoring-destination.util';

function destination(practicalType: string, programmingLanguage = 'JAVA'): AuthoringDestination {
  return challengeAuthoringDestination({
    challenge: { id: 'challenge-1', type: 'PRACTICAL' },
    context: { origin: 'course', courseCohortId: 'cohort-1' },
    practicalType,
    programmingLanguage,
  });
}

describe('challengeAuthoringDestination', () => {
  it('opens the answer key editor of a SQL-only exercise', () => {
    expect(destination(ChallengeType.SqlQuery, 'SQL').commands).toEqual([
      '/challenges',
      'practical',
      'setup',
      'challenge-1',
    ]);
  });

  it('opens the template editor when SQL is the database of a Java project', () => {
    // SQL next to Java never moves the modality: the challenge is authored in its project, and the
    // H2 database travels inside it instead of in an answer key.
    expect(destination(ChallengeType.AlgorithmsWithAutomaticTests).commands).toEqual([
      '/challenges',
      'practical',
      'edit',
      'challenge-1',
    ]);
  });

  it('opens the answer key editor of the other key-authored types', () => {
    expect(destination(ChallengeType.BugHunting).commands).toContain('setup');
    expect(destination(ChallengeType.CodeCompletion).commands).toContain('setup');
  });

  it('opens the practical setup page with the VPCR workbench for VPCR', () => {
    const result = destination(ChallengeType.VirtualPeerCodeReview);
    expect(result.commands).toEqual(['/challenges', 'practical', 'setup', 'challenge-1']);
    expect(result.queryParams['origin']).toBe('course');
  });
  it('keeps the language of a SQL exercise when it travels to the editor', () => {
    expect(destination(ChallengeType.SqlQuery, 'SQL').queryParams['language']).toBe('SQL');
  });
});
