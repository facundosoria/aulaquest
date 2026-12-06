import { GradingPlanDocument, GradingPlanItem } from './grading-plan.models';
import { approvalCarriesOver, approvedSources, predictPublish } from './publish-preview';

describe('predictPublish', () => {
  const system: GradingPlanItem = {
    itemId: 'correctness',
    source: 'DETERMINISTIC',
    refType: 'DIMENSION',
    refId: 'CORRECTNESS',
    weight: 90,
    priority: 1,
    minimum: null,
    configuration: { label: '', description: '', params: {} },
  };
  const ai = (
    itemId: string,
    label = 'Explica',
    description = 'Explica su solución',
  ): GradingPlanItem => ({
    itemId,
    source: 'NON_DETERMINISTIC',
    refType: 'LLM_CRITERION',
    refId: itemId,
    weight: 10,
    priority: 1,
    minimum: null,
    configuration: { label, description, params: {} },
  });
  const plan = (
    items: GradingPlanItem[],
    extra: Partial<GradingPlanDocument> = {},
  ): GradingPlanDocument => ({
    schemaVersion: 1,
    language: 'JAVA',
    passingThreshold: 60,
    items,
    instructionSections: [],
    ...extra,
  });
  const saved = plan([system, ai('explica')]);

  it('activates at once a plan without AI criteria', () => {
    expect(predictPublish(plan([system]), [])).toEqual({ activatesNow: true, aiItemIds: [] });
  });

  it('keeps an approved prompt when only the threshold, a weight or a minimum changes', () => {
    const draft = plan(
      [
        { ...system, weight: 80, minimum: 50 },
        { ...ai('explica'), weight: 20, priority: 3 },
      ],
      { passingThreshold: 66 },
    );
    expect(predictPublish(draft, [{ document: saved, pendingItemIds: [] }])).toEqual({
      activatesNow: true,
      aiItemIds: [],
    });
  });

  it('waits for a new AI criterion', () => {
    const draft = plan([system, ai('explica'), ai('nombres', 'Nombres', 'Claros')]);
    expect(predictPublish(draft, [{ document: saved, pendingItemIds: [] }])).toEqual({
      activatesNow: false,
      aiItemIds: ['nombres'],
    });
  });

  it('waits for a criterion whose name or description changed, and only for it', () => {
    const both = plan([system, ai('explica'), ai('nombres', 'Nombres', 'Claros')]);
    const draft = plan([system, ai('explica', 'Explica bien'), ai('nombres', 'Nombres', 'Claros')]);
    expect(predictPublish(draft, [{ document: both, pendingItemIds: [] }]).aiItemIds).toEqual([
      'explica',
    ]);
    const described = plan([
      system,
      ai('explica', 'Explica', 'Otra cosa'),
      ai('nombres', 'Nombres', 'Claros'),
    ]);
    expect(predictPublish(described, [{ document: both, pendingItemIds: [] }]).aiItemIds).toEqual([
      'explica',
    ]);
  });

  it('waits for every AI criterion when the prompt instructions or the sections change', () => {
    const both = plan([system, ai('explica'), ai('nombres', 'Nombres', 'Claros')]);
    const rules = plan([...both.items], { promptInstructions: 'Mis reglas' });
    expect(predictPublish(rules, [{ document: both, pendingItemIds: [] }]).aiItemIds).toEqual([
      'explica',
      'nombres',
    ]);
    const sections = plan([...both.items], {
      instructionSections: [{ sectionId: 'tone', title: 'Tono', content: 'Amable' }],
    });
    expect(predictPublish(sections, [{ document: both, pendingItemIds: [] }]).aiItemIds).toEqual([
      'explica',
      'nombres',
    ]);
  });

  it('keeps waiting for a criterion the backend still lists as pending', () => {
    expect(predictPublish(saved, [{ document: saved, pendingItemIds: ['explica'] }])).toEqual({
      activatesNow: false,
      aiItemIds: ['explica'],
    });
    expect(
      approvalCarriesOver(ai('explica'), saved, [{ document: saved, pendingItemIds: ['explica'] }]),
    ).toBe(false);
  });

  it('never carries an approval without a saved candidate', () => {
    expect(predictPublish(saved, []).aiItemIds).toEqual(['explica']);
  });

  describe('content already approved in the active version', () => {
    // Active version: platform rules, approved. Candidate: own rules, pending.
    const active = plan([system, ai('explica')]);
    const candidate = plan([system, ai('explica')], { promptInstructions: 'Mis reglas' });
    const sources = approvedSources({
      candidate: { planVersionId: 'v-2', version: 2, createdAt: '', document: candidate },
      active: { planVersionId: 'v-1', version: 1, createdAt: '', document: active },
      pendingPromptItemIds: ['explica'],
    });

    it('activates at once when the rules are restored to the platform text', () => {
      const restored = plan([system, ai('explica')], { promptInstructions: null });
      expect(predictPublish(restored, sources)).toEqual({ activatesNow: true, aiItemIds: [] });
    });

    it('keeps waiting while the draft still carries the pending rules', () => {
      expect(predictPublish(candidate, sources).aiItemIds).toEqual(['explica']);
    });

    it('activates at once when a description is typed back to its approved text', () => {
      const pendingDescription = plan([system, ai('explica', 'Explica', 'Otra cosa')]);
      const revertSources = approvedSources({
        candidate: {
          planVersionId: 'v-2',
          version: 2,
          createdAt: '',
          document: pendingDescription,
        },
        active: { planVersionId: 'v-1', version: 1, createdAt: '', document: active },
        pendingPromptItemIds: ['explica'],
      });
      expect(predictPublish(pendingDescription, revertSources).activatesNow).toBe(false);
      expect(predictPublish(active, revertSources).activatesNow).toBe(true);
    });

    it('lists the active version only when it is not the candidate', () => {
      const same = { planVersionId: 'v-1', version: 1, createdAt: '', document: active };
      expect(
        approvedSources({ candidate: same, active: same, pendingPromptItemIds: [] }).length,
      ).toBe(1);
      expect(approvedSources(undefined)).toEqual([]);
    });
  });
});
