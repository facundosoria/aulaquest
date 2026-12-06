import { describe, expect, it } from 'vitest';

import { courseSlotsOf, evaluatorSlotsOf, placesFull, placesTaken } from './evaluator-slots';
import { EvaluatorDeployment } from './function-models.models';

function deployment(id: string, slot: number | null, extra: Partial<EvaluatorDeployment> = {}) {
  return {
    id,
    credentialId: `c-${id}`,
    credentialName: `Cred ${id}`,
    modelId: `model-${id}`,
    state: 'CANDIDATE',
    createdAt: '2026-01-01T00:00:00Z',
    candidateSlot: slot,
    ...extra,
  } satisfies EvaluatorDeployment;
}

describe('evaluator slots (administrator)', () => {
  it('shows only the principal when no candidate holds a place', () => {
    const active = deployment('a', 1, { state: 'ACTIVE' });
    const slots = evaluatorSlotsOf([active], active, null);
    expect(slots.map(slot => [slot.id, slot.role])).toEqual([['a', 'inUse']]);
    expect(placesTaken(slots)).toBe(1);
    expect(placesFull(slots)).toBe(false);
  });

  it('puts the principal first and lists a model once even if both reads name it', () => {
    const active = deployment('a', 2, { state: 'ACTIVE' });
    const slots = evaluatorSlotsOf([deployment('c', 3), active, deployment('b', 1)], active, null);
    expect(slots.map(slot => slot.id)).toEqual(['a', 'b', 'c']);
    expect(slots.map(slot => slot.role)).toEqual(['inUse', 'candidate', 'candidate']);
  });

  it('is full with the principal and two candidates', () => {
    const active = deployment('a', 1, { state: 'ACTIVE' });
    const slots = evaluatorSlotsOf([active, deployment('b', 2), deployment('c', 3)], active, null);
    expect(placesTaken(slots)).toBe(3);
    expect(placesFull(slots)).toBe(true);
  });

  it('skips a disabled model and one that holds no place', () => {
    const active = deployment('a', 1, { state: 'ACTIVE' });
    const slots = evaluatorSlotsOf(
      [deployment('b', 2, { state: 'DISABLED' }), deployment('c', null)],
      active,
      null,
    );
    expect(slots.map(slot => slot.id)).toEqual(['a']);
  });

  it('does not count a principal that holds no place, but shows it', () => {
    const active = deployment('a', null, { state: 'ACTIVE' });
    const slots = evaluatorSlotsOf([deployment('b', 1), deployment('c', 2)], active, null);
    expect(slots[0]).toMatchObject({ id: 'a', role: 'inUse', slot: null });
    expect(placesTaken(slots)).toBe(2);
  });

  it('marks the candidate the calibration starts on and the one tested in chat', () => {
    const active = deployment('a', 1, { state: 'ACTIVE' });
    const verified = deployment('b', 2, { chatVerifiedAt: '2026-02-01T00:00:00Z' });
    const slots = evaluatorSlotsOf([verified, deployment('c', 3)], active, 'b');
    expect(slots.find(slot => slot.id === 'b')).toMatchObject({ chosen: true, chatVerified: true });
    expect(slots.find(slot => slot.id === 'c')).toMatchObject({
      chosen: false,
      chatVerified: false,
    });
    // The principal is never "chosen to calibrate".
    expect(evaluatorSlotsOf([], active, 'a')[0].chosen).toBe(false);
  });

  it('shows nothing when there is no evaluator and no candidate', () => {
    expect(evaluatorSlotsOf([], null, null)).toEqual([]);
  });
});

describe('evaluator slots (teacher, read only)', () => {
  it('marks the principal by its source and lists the candidates', () => {
    const slots = courseSlotsOf([
      { id: 'c2', model_id: 'm2', provider_key: 'openai', candidate_slot: 2, source: 'CANDIDATE' },
      {
        id: 'a',
        model_id: 'm1',
        credential_name: 'Main',
        candidate_slot: 1,
        source: 'PLATFORM_ACTIVE',
      },
    ]);
    expect(slots.map(slot => [slot.id, slot.role])).toEqual([
      ['a', 'inUse'],
      ['c2', 'candidate'],
    ]);
    expect(slots[0].label).toBe('m1 · Main');
  });

  it('shows the model assigned to the course apart when it is not a candidate', () => {
    const slots = courseSlotsOf([
      { id: 'own', model_id: 'm9', candidate_slot: null, source: 'COURSE_ASSIGNED' },
      { id: 'a', model_id: 'm1', candidate_slot: 1, source: 'PLATFORM_ACTIVE' },
    ]);
    expect(slots.map(slot => slot.role)).toEqual(['inUse', 'course']);
    expect(placesTaken(slots)).toBe(1);
  });

  it('never shows the course model as a waiting candidate when it also holds a place', () => {
    const slots = courseSlotsOf([
      { id: 'own', model_id: 'm9', candidate_slot: 1, source: 'COURSE_ASSIGNED' },
      { id: 'b', model_id: 'm2', candidate_slot: 2, source: 'CANDIDATE' },
    ]);
    expect(slots.map(slot => [slot.id, slot.role])).toEqual([
      ['b', 'candidate'],
      ['own', 'course'],
    ]);
    expect(placesTaken(slots)).toBe(2);
  });

  it('marks no principal when an older back sends no source', () => {
    const slots = courseSlotsOf([
      { id: 'a', model_id: 'm1', candidate_slot: 1 },
      { id: 'b', model_id: 'm2', candidate_slot: 2 },
    ]);
    expect(slots.every(slot => slot.role === 'candidate')).toBe(true);
  });

  it('leaves out a model that is neither principal, candidate nor the course own', () => {
    expect(courseSlotsOf([{ id: 'x', model_id: 'm', candidate_slot: null }])).toEqual([]);
  });
});
