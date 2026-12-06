import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import type { EditorNode } from '../../domain/graph-editor-projection';
import { emptyRequirementDraft } from '../../domain/requirement-picker';
import { GraphEditorSession } from './graph-editor-session';

describe('GraphEditorSession', () => {
  it('saves a connected prerequisite without creating a draft', () => {
    let succeed = (): void => undefined;
    const store = {
      saveRules: vi.fn((_id: string, _choice: unknown, onOk: () => void) => {
        succeed = onOk;
      }),
    };
    TestBed.configureTestingModule({
      providers: [GraphEditorSession, { provide: RoadmapStore, useValue: store }],
    });
    const session = TestBed.inject(GraphEditorSession);
    const done = vi.fn();
    session.saveRules('target', { op: 'AND', operands: [{ elementId: 'source' }] }, done, vi.fn());
    expect(session.drafts().size).toBe(0);
    expect(session.savingOwner()).toBe('target');
    succeed();
    expect(session.savingOwner()).toBeNull();
    expect(done).toHaveBeenCalledOnce();
  });

  it('keeps drafts on failure and clears them only after confirmation', () => {
    let succeed: () => void = vi.fn();
    let fail: () => void = vi.fn();
    const store = {
      saveRules: vi.fn((_id: string, _choice: unknown, onOk: () => void, onError: () => void) => {
        succeed = onOk;
        fail = onError;
      }),
    };
    TestBed.configureTestingModule({
      providers: [GraphEditorSession, { provide: RoadmapStore, useValue: store }],
    });
    const session = TestBed.inject(GraphEditorSession);
    const draft = { ...emptyRequirementDraft(), minXpText: '10' };
    session.commit('a', draft, emptyRequirementDraft());
    session.saveRules('a', { op: 'AND', operands: [], minXp: 10 }, vi.fn(), () =>
      session.setSaveState('a', 'error', 'failed'),
    );
    expect(session.savingOwner()).toBe('a');
    fail();
    expect(session.drafts().get('a')).toEqual(draft);
    expect(session.saveStates().get('a')?.state).toBe('error');
    session.saveRules('a', { op: 'AND', operands: [], minXp: 10 }, vi.fn(), vi.fn());
    succeed();
    expect(session.savingOwner()).toBeNull();
    expect(session.drafts().has('a')).toBe(false);
    expect(session.saveStates().get('a')?.state).toBe('saved');
  });

  it('drops equivalent drafts and keeps the data fields tied to saved owner values', () => {
    TestBed.configureTestingModule({
      providers: [GraphEditorSession, { provide: RoadmapStore, useValue: {} }],
    });
    const session = TestBed.inject(GraphEditorSession);
    const saved = emptyRequirementDraft();
    session.commit('a', saved, saved);
    expect(session.drafts().size).toBe(0);
    const owner = signal<EditorNode | null>({
      id: 'a',
      name: 'A',
      unitId: 'u',
      unitName: 'U',
      mandatory: true,
      x: 0,
      y: 0,
    });
    const selected = signal<string | null>('a');
    const fields = session.dataFields(owner, selected);
    fields.name.set('Edited');
    owner.set({ ...owner()!, id: 'b', name: 'B', mandatory: false });
    selected.set('b');
    expect(fields.name()).toBe('B');
    expect(fields.mandatory()).toBe(false);
  });
});

describe('connection rule persistence', () => {
  it('sends a typed NODE leaf in a section tree and waits for authoritative reload', () => {
    let accepted = (): void => undefined;
    let confirmed = (): void => undefined;
    const store = {
      saveUnitRules: vi.fn((_id: string, _choice: unknown, onOk: () => void) => {
        accepted = onOk;
      }),
      reloadConfirmed: vi.fn((onOk: () => void) => {
        confirmed = onOk;
      }),
    };
    TestBed.configureTestingModule({
      providers: [GraphEditorSession, { provide: RoadmapStore, useValue: store }],
    });
    const session = TestBed.inject(GraphEditorSession);
    const done = vi.fn();
    const rule = {
      op: 'OR' as const,
      minXp: 20,
      operands: [{ elementId: 'n1', elementType: 'NODE' as const }],
    };
    session.saveConnectionRule('s1', 'section', rule, done, vi.fn());
    expect(store.saveUnitRules).toHaveBeenCalledWith(
      's1',
      expect.objectContaining({ rule }),
      expect.any(Function),
      expect.any(Function),
    );
    accepted();
    expect(session.savingOwner()).toBe('s1');
    expect(done).not.toHaveBeenCalled();
    confirmed();
    expect(session.savingOwner()).toBeNull();
    expect(done).toHaveBeenCalledOnce();
  });

  it('leaves confirmed state untouched when the backend refuses the connection', () => {
    let reject = (_error: unknown): void => undefined;
    const store = {
      saveRules: vi.fn(
        (_id: string, _choice: unknown, _onOk: () => void, onError: (error: unknown) => void) => {
          reject = onError;
        },
      ),
      reloadConfirmed: vi.fn(),
    };
    TestBed.configureTestingModule({
      providers: [GraphEditorSession, { provide: RoadmapStore, useValue: store }],
    });
    const session = TestBed.inject(GraphEditorSession);
    const failed = vi.fn();
    const draft = emptyRequirementDraft();
    session.commit('n2', { ...draft, minXpText: '5' }, draft);
    session.saveConnectionRule(
      'n2',
      'node',
      { op: 'AND', operands: [{ elementId: 'n1', elementType: 'NODE' }] },
      vi.fn(),
      failed,
    );
    reject(new Error('rejected'));
    expect(session.drafts().has('n2')).toBe(true);
    expect(session.saveStates().get('n2')?.state).toBe('error');
    expect(session.savingOwner()).toBeNull();
    expect(failed).toHaveBeenCalledOnce();
    expect(store.reloadConfirmed).toHaveBeenCalledOnce();
  });
});
