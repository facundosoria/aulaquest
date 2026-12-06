import { it, vi } from 'vitest';
import {
  NODE_DRAFT_KEY,
  NodeDraftStorage,
  type NodeDraft,
  type NodeWizardDraft,
} from './node-draft.storage';

const DRAFT: NodeDraft = {
  unitId: 'unit-1',
  courseSectionId: 'section-1',
  intent: 'challenge',
  knownIds: ['material-1'],
  savedAt: Date.now(),
  form: {
    heading: 'roadmapNodes.newChallengeHeading',
    title: 'Bucles',
    description: 'Practicar for',
    url: '',
    isMandatory: false,
    nodeType: 'theoretical-challenge',
    challengeId: 'challenge-1',
    difficulty: 'BASIC',
    livesPolicy: 'RECOVERY',
    available: false,
    iconKey: 'generic_star',
    usesAi: true,
  },
};

describe('NodeDraftStorage', () => {
  let storage: NodeDraftStorage;

  beforeEach(() => {
    sessionStorage.clear();
    storage = new NodeDraftStorage();
  });

  afterEach(() => sessionStorage.clear());

  it('preserves optional contextual prerequisite fields and accepts old wizard drafts', () => {
    const wizard = {
      sectionId: 'unit-1',
      nodeType: 'theoretical-challenge' as const,
      position: '__end',
      name: '',
      description: '',
      contentId: '',
      challengeId: '',
      difficulty: 'BASIC' as const,
      isMandatory: true,
      livesPolicy: 'STANDARD' as const,
      usesAi: false,
      available: true,
      availableFromField: '',
      availableUntilField: '',
      allowedRetriesField: '',
      timeLimitField: '',
      ruleIds: [],
      ruleMode: 'AND' as const,
    };
    expect(storage.save({ ...DRAFT, wizard })).toBe(true);
    expect(storage.peek('unit-1')?.wizard).toEqual(wizard);
    const contextual = {
      ...wizard,
      prerequisiteId: 'section-2',
      prerequisiteKind: 'section' as const,
    };
    expect(storage.save({ ...DRAFT, wizard: contextual })).toBe(true);
    expect(storage.peek('unit-1')?.wizard).toEqual(contextual);
    sessionStorage.setItem(
      NODE_DRAFT_KEY,
      JSON.stringify({ ...DRAFT, wizard: { ...wizard, prerequisiteKind: 'invalid' } }),
    );
    expect(storage.peek('unit-1')).toBeNull();
  });

  it('preserves availability, limits, item effects and prerequisites on the authoring roundtrip', () => {
    const draft: NodeDraft = {
      ...DRAFT,
      nodeId: 'existing-node',
      form: {
        ...DRAFT.form,
        availableFrom: '2026-10-24T13:00:00Z',
        availableUntil: '2026-10-25T13:00:00Z',
        allowedRetries: 0,
        timeLimitMinutes: 30,
        allowedItemEffects: ['ABSORB_FAILURE'],
        ruleIds: ['previous-node'],
        ruleMode: 'OR',
      },
    };
    expect(storage.save(draft)).toBe(true);
    expect(storage.take(draft.unitId)).toEqual(draft);
  });

  it('reports a storage refusal so the caller can keep the editor mounted', () => {
    const set = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('storage unavailable');
    });
    expect(storage.save(DRAFT)).toBe(false);
    set.mockRestore();
  });

  it.each([
    { allowedRetries: -1 },
    { timeLimitMinutes: '30' },
    { allowedItemEffects: ['unknown'] },
    { ruleIds: [4] },
  ])('rejects malformed restored fields: %s', fields => {
    sessionStorage.setItem(
      NODE_DRAFT_KEY,
      JSON.stringify({ ...DRAFT, form: { ...DRAFT.form, ...fields } }),
    );
    expect(storage.take(DRAFT.unitId)).toBeNull();
  });

  it('can restore a challenge draft repeatedly until the editor explicitly clears it', () => {
    storage.save(DRAFT);
    expect(storage.peek(DRAFT.unitId)).toEqual(DRAFT);
    expect(storage.peek('another-unit')).toBeNull();
    expect(storage.peek(DRAFT.unitId)).toEqual(DRAFT);
    storage.clear();
    expect(storage.peek(DRAFT.unitId)).toBeNull();
  });

  it('hands over the draft of its unit once', () => {
    storage.save(DRAFT);

    expect(storage.take(DRAFT.unitId)).toEqual(DRAFT);
    expect(storage.take(DRAFT.unitId)).toBeNull();
  });

  it('says which sections wait for the draft: its Courses section and its roadmap unit', () => {
    storage.save(DRAFT);

    expect(storage.waitingSectionIds()).toEqual(['section-1', 'unit-1']);
  });

  it('points a unit of its own roadmap, without Courses section, at its roadmap unit', () => {
    storage.save({ ...DRAFT, courseSectionId: '' });

    expect(storage.waitingSectionIds()).toEqual(['unit-1']);
  });

  it('drops a draft whose node type is not one the editor knows', () => {
    sessionStorage.setItem(
      NODE_DRAFT_KEY,
      JSON.stringify({ ...DRAFT, form: { ...DRAFT.form, nodeType: 'not-a-node' } }),
    );

    expect(storage.take(DRAFT.unitId)).toBeNull();
  });

  it('drops a draft whose difficulty is not one the editor knows', () => {
    sessionStorage.setItem(
      NODE_DRAFT_KEY,
      JSON.stringify({ ...DRAFT, form: { ...DRAFT.form, difficulty: 'bad key!' } }),
    );

    expect(storage.take(DRAFT.unitId)).toBeNull();
  });

  it('keeps whether the node uses the AI, and accepts a draft saved before that field', () => {
    storage.save(DRAFT);
    expect(storage.take(DRAFT.unitId)?.form.usesAi).toBe(true);

    const { usesAi: _dropped, ...withoutAi } = DRAFT.form;
    storage.save({ ...DRAFT, form: withoutAi });
    expect(storage.take(DRAFT.unitId)?.form.usesAi).toBeUndefined();
  });

  it('accepts a wizard draft whose node inherits the challenge AI setting', () => {
    const wizard: NodeWizardDraft = {
      sectionId: 'unit-1',
      nodeType: 'practical-challenge',
      position: '__end',
      name: 'Practice',
      description: '',
      contentId: '',
      challengeId: '',
      difficulty: 'BASIC',
      isMandatory: true,
      livesPolicy: 'STANDARD',
      usesAi: null,
      available: true,
      availableFromField: '',
      availableUntilField: '',
      allowedRetriesField: '',
      timeLimitField: '',
      ruleIds: [],
      ruleMode: 'AND',
    };
    expect(storage.save({ ...DRAFT, wizard })).toBe(true);
    expect(storage.peek('unit-1')?.wizard?.usesAi).toBeNull();
  });

  it('keeps «always available» in the form and the wizard, and drops a draft where it is not a boolean', () => {
    const wizard: NodeWizardDraft = {
      sectionId: 'unit-1',
      nodeType: 'theory',
      position: '__end',
      name: 'Reading',
      description: '',
      contentId: '',
      challengeId: '',
      difficulty: 'BASIC',
      isMandatory: true,
      livesPolicy: 'STANDARD',
      usesAi: null,
      available: true,
      alwaysAvailable: true,
      availableFromField: '',
      availableUntilField: '',
      allowedRetriesField: '',
      timeLimitField: '',
      ruleIds: [],
      ruleMode: 'AND',
    };
    const draft: NodeDraft = { ...DRAFT, wizard, form: { ...DRAFT.form, alwaysAvailable: true } };
    expect(storage.save(draft)).toBe(true);
    expect(storage.take(DRAFT.unitId)).toEqual(draft);

    // A draft saved before the switch existed has no such field and is still restored.
    expect(storage.save(DRAFT)).toBe(true);
    expect(storage.take(DRAFT.unitId)?.form.alwaysAvailable).toBeUndefined();

    sessionStorage.setItem(
      NODE_DRAFT_KEY,
      JSON.stringify({ ...DRAFT, form: { ...DRAFT.form, alwaysAvailable: 'yes' } }),
    );
    expect(storage.take(DRAFT.unitId)).toBeNull();
    sessionStorage.setItem(
      NODE_DRAFT_KEY,
      JSON.stringify({ ...DRAFT, wizard: { ...wizard, alwaysAvailable: 'yes' } }),
    );
    expect(storage.take(DRAFT.unitId)).toBeNull();
  });
});
