import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ProviderCard } from '../../../09-llm-providers/data-access/llm-provider.models';
import {
  AssignableEvaluationTeamFunction,
  EvaluationTeamMember,
} from '../../data-access/evaluation-team.models';
import { choicesOf } from '../../data-access/function-models.models';
import {
  EvaluationTeamCardComponent,
  EvaluationTeamSelection,
} from './evaluation-team-card.component';

const CARDS: readonly ProviderCard[] = [
  {
    id: 'c1',
    providerKey: 'openai-compatible',
    displayName: 'copilot',
    configuration: {},
    mask: '••••1',
    state: 'ACTIVE',
    createdAt: '2026-11-01T00:00:00Z',
    rotatedAt: null,
    models: [
      { id: 'd-deepseek', modelId: 'deepseek-v4.1-flash', kind: 'chat', limitsCertified: true },
      { id: 'd-qwen', modelId: 'qwen3.8-flash', kind: 'chat', limitsCertified: false },
    ],
    usage: [],
  },
  {
    id: 'c2',
    providerKey: 'openai-compatible',
    displayName: 'copilot luna',
    configuration: {},
    mask: '••••2',
    state: 'ACTIVE',
    createdAt: '2026-11-01T00:00:00Z',
    rotatedAt: null,
    models: [{ id: 'd-luna', modelId: 'gpt-6-luna', kind: 'chat', limitsCertified: false }],
    usage: [],
  },
];

function emptyMember(fn: AssignableEvaluationTeamFunction): EvaluationTeamMember {
  return {
    function: fn,
    modelDeploymentId: null,
    credentialId: null,
    credentialName: null,
    providerKey: null,
    modelId: null,
    limitsCertified: false,
    limitsSource: null,
  };
}

describe('EvaluationTeamCardComponent', () => {
  let fixture: ComponentFixture<EvaluationTeamCardComponent>;
  let card: EvaluationTeamCardComponent;
  let savedEvents: EvaluationTeamSelection[];

  function render(
    fn: AssignableEvaluationTeamFunction = 'evaluator_b',
    options: {
      member?: EvaluationTeamMember;
      principalModel?: string | null;
      sameFamilySavedWarning?: boolean;
      cards?: readonly ProviderCard[];
      canWrite?: boolean;
      discovered?: Readonly<Record<string, readonly { modelId: string; kind: 'chat' }[]>>;
    } = {},
  ): HTMLElement {
    savedEvents = [];
    const cards = options.cards ?? CARDS;
    TestBed.configureTestingModule({
      imports: [EvaluationTeamCardComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
    fixture = TestBed.createComponent(EvaluationTeamCardComponent);
    card = fixture.componentInstance;
    fixture.componentRef.setInput('fn', fn);
    fixture.componentRef.setInput('member', options.member ?? emptyMember(fn));
    fixture.componentRef.setInput(
      'principalModel',
      options.principalModel ?? 'deepseek-v4.1-flash',
    );
    fixture.componentRef.setInput(
      'sameFamilySavedWarning',
      options.sameFamilySavedWarning ?? false,
    );
    fixture.componentRef.setInput('cards', cards);
    fixture.componentRef.setInput(
      'choices',
      choicesOf(cards, options.discovered ?? {}, 'platform'),
    );
    fixture.componentRef.setInput('canWrite', options.canWrite ?? true);
    card.saveRequested.subscribe(event => savedEvents.push(event));
    fixture.detectChanges();
    TestBed.tick();
    return fixture.nativeElement as HTMLElement;
  }

  for (const [fn, expectedName] of [
    ['evaluator_b', 'Segundo evaluador (Modelo B)'],
    ['evaluator_arbiter', 'Árbitro de evaluación'],
    ['calibration_copilot', 'Copiloto de calibración'],
  ] as const) {
    it(`shows a clear visible card name for ${fn} without leaking technical keys`, () => {
      const host = render(fn);
      const text = host.textContent ?? '';
      expect(text).toContain(expectedName);
      expect(text).not.toContain(fn);
      expect(text).not.toContain('CALIBRATION_COPILOT');
      expect(text).not.toContain('EVALUATOR_ARBITER');
    });
  }

  it('offers only the models of the picked credential and includes discovered models', () => {
    render('evaluator_b', {
      discovered: { c1: [{ modelId: 'new-chat', kind: 'chat' }] },
    });

    card.pickCredential('c1');

    expect(card.modelOptions().map(option => option.label)).toEqual([
      'deepseek-v4.1-flash',
      'qwen3.8-flash',
      'new-chat',
    ]);
  });

  it('offers a new active credential with discovered models even when none is registered', () => {
    const fresh = { ...CARDS[0], models: [] };
    render('evaluator_b', {
      cards: [fresh],
      discovered: { c1: [{ modelId: 'new-chat', kind: 'chat' }] },
    });

    expect(card.credentialOptions().some(option => option.value === 'c1')).toBe(true);
    card.pickCredential('c1');
    expect(card.deploymentId()).toBe('c1|new-chat');
  });

  it('chooses the only model of a credential right away', () => {
    render('calibration_copilot');

    card.pickCredential('c2');

    expect(card.deploymentId()).toBe('d-luna');
    expect(card.dirty()).toBe(true);
  });

  it('asks to confirm a change of Model B and emits save once confirmed', () => {
    render('evaluator_b');
    card.openDrawer();
    card.pickCredential('c2');

    card.requestSave();
    expect(savedEvents).toEqual([]);
    expect(card.confirmOpen()).toBe(true);

    card.confirmChange();
    expect(savedEvents).toEqual([{ credentialId: 'c2', deploymentId: 'd-luna' }]);
  });

  it('asks to confirm a change of the arbiter with the recalibration notice', () => {
    const host = render('evaluator_arbiter');
    card.openDrawer();
    card.pickCredential('c1');
    card.pickModel('d-qwen');
    fixture.detectChanges();

    card.requestSave();
    fixture.detectChanges();

    expect(card.confirmOpen()).toBe(true);
    expect(host.textContent).toContain('van a recibir un aviso para recalibrar');
  });

  it('saves the calibration copilot directly without asking for confirmation', () => {
    render('calibration_copilot');
    card.pickCredential('c2');

    card.requestSave();

    expect(card.confirmOpen()).toBe(false);
    expect(savedEvents).toEqual([{ credentialId: 'c2', deploymentId: 'd-luna' }]);
  });

  it('does not save when the user only has read permissions', () => {
    render('calibration_copilot', { canWrite: false });
    card.pickCredential('c2');

    card.requestSave();

    expect(savedEvents).toEqual([]);
  });

  it('shows limits status on the card and links to providers in the drawer when missing', () => {
    const host = render('evaluator_b', {
      member: {
        function: 'evaluator_b',
        modelDeploymentId: 'd-luna',
        credentialId: 'c2',
        credentialName: 'copilot luna',
        providerKey: 'openai-compatible',
        modelId: 'gpt-6-luna',
        limitsCertified: false,
        limitsSource: null,
      },
    });
    card.openDrawer();
    fixture.detectChanges();

    expect(host.textContent).toContain('gpt-6-luna');
    expect(host.textContent).toContain('Sin límites cargados');
    expect(host.querySelector('a[href="/admin/llm/providers"]')).not.toBeNull();
  });

  it('warns in plain Spanish when Model B is from the same family as the main evaluator', () => {
    const host = render('evaluator_b', { principalModel: 'gpt-6' });
    expect(host.textContent).not.toContain('Misma familia');

    card.pickCredential('c2');
    fixture.detectChanges();

    expect(host.textContent).toContain('Misma familia que el evaluador principal');
    expect(host.textContent).not.toContain('EVALUATOR_B_SAME_FAMILY');
  });

  it('keeps showing the backend same-family warning for the saved Model B', () => {
    const host = render('evaluator_b', {
      member: {
        function: 'evaluator_b',
        modelDeploymentId: 'd-qwen',
        credentialId: 'c1',
        credentialName: 'copilot',
        providerKey: 'openai-compatible',
        modelId: 'qwen3.8-flash',
        limitsCertified: false,
        limitsSource: null,
      },
      sameFamilySavedWarning: true,
    });

    expect(host.textContent).toContain('Misma familia que el evaluador principal');
  });

  it('asks before discarding unsaved edits when closing the drawer', () => {
    render('calibration_copilot');
    card.openDrawer();
    card.pickCredential('c2');

    card.requestClose();
    expect(card.confirmingDiscard()).toBe(true);
    expect(card.drawerOpen()).toBe(true);

    card.confirmDiscard();
    expect(card.confirmingDiscard()).toBe(false);
    expect(card.drawerOpen()).toBe(false);
    expect(card.dirty()).toBe(false);
  });

  it('keeps the drawer open with the picked selection when a save fails', () => {
    render('calibration_copilot');
    card.openDrawer();
    card.pickCredential('c2');

    card.requestSave();
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();
    TestBed.tick();

    // Backend failed: busy returns to false without member changing.
    fixture.componentRef.setInput('busy', false);
    fixture.detectChanges();
    TestBed.tick();

    expect(card.drawerOpen()).toBe(true);
    expect(card.saving()).toBe(false);
    expect(card.dirty()).toBe(true);
    expect(card.deploymentId()).toBe('d-luna');
  });

  it('closes the drawer automatically once the saved member matches the draft', () => {
    render('calibration_copilot');
    card.openDrawer();
    card.pickCredential('c2');

    card.requestSave();
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();
    TestBed.tick();

    fixture.componentRef.setInput('member', {
      function: 'calibration_copilot',
      modelDeploymentId: 'd-luna',
      credentialId: 'c2',
      credentialName: 'copilot luna',
      providerKey: 'openai-compatible',
      modelId: 'gpt-6-luna',
      limitsCertified: false,
      limitsSource: null,
    });
    fixture.componentRef.setInput('busy', false);
    fixture.detectChanges();
    TestBed.tick();

    expect(card.drawerOpen()).toBe(false);
    expect(card.saving()).toBe(false);
    expect(card.dirty()).toBe(false);
  });

  it('emits moveRequested when reordering via keyboard arrows on the drag handle', () => {
    render('evaluator_b');
    const moves: (-1 | 1)[] = [];
    card.moveRequested.subscribe(offset => moves.push(offset));
    const event = { preventDefault: vi.fn() } as unknown as Event;

    card.onMoveKey(event, -1);
    card.onMoveKey(event, 1);

    expect(event.preventDefault).toHaveBeenCalledTimes(2);
    expect(moves).toEqual([-1, 1]);
  });
});
