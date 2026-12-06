import { PersonalKeyActivation } from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { gradingKeyOf } from './grading-key';

const grader = (patch: Partial<PersonalKeyActivation> = {}): PersonalKeyActivation => ({
  function: 'practical_grader',
  ownerUserId: 'u1',
  mine: true,
  status: 'ACTIVE',
  model: {
    modelDeploymentId: 'd1',
    modelId: 'qwen3.8-max',
    credentialId: 'k1',
    credentialName: 'OpenCode Go',
  },
  updatedAt: '2026-11-17T10:00:00Z',
  ...patch,
});

describe('gradingKeyOf', () => {
  it('uses the organization key when nobody activated one', () => {
    expect(gradingKeyOf([])).toEqual({ kind: 'organization', model: null, issue: null });
  });

  it('prefers the active key of the teacher and names its model', () => {
    expect(gradingKeyOf([grader()])).toEqual({
      kind: 'personal',
      model: 'qwen3.8-max',
      issue: null,
    });
  });

  it('ignores the activations of other functions', () => {
    expect(gradingKeyOf([grader({ function: 'tutor' })]).kind).toBe('organization');
  });

  it('tells apart the key of another teacher of the course', () => {
    expect(gradingKeyOf([grader({ mine: false, model: null })]).kind).toBe('other');
  });

  it('falls back to the organization key and says why when the key of the teacher fails', () => {
    expect(gradingKeyOf([grader({ status: 'SUSPENDED' })]).issue).toBe('suspended');
    expect(gradingKeyOf([grader({ allowed: false })]).issue).toBe('notAllowed');
    expect(gradingKeyOf([grader({ status: 'UNAVAILABLE' })]).issue).toBe('unavailable');
    expect(gradingKeyOf([grader({ model: null })]).kind).toBe('organization');
  });
});
