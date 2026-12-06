import { describe, expect, it } from 'vitest';
import {
  editedNodeFromEditor,
  newNodeFromEditor,
  nodeEditNeedsFullReplace,
  toEditorBiome,
  toRoadmapBiome,
  dateTimeFieldValue,
} from './editor-mappers';
import type { EditableActivity } from '../../data-access/roadmap/roadmap.models';
import type { EditorResult } from './entity-editor-dialog.component';

function result(overrides: Partial<EditorResult> = {}): EditorResult {
  return { title: 'Título', description: '', ...overrides };
}

function activity(overrides: Partial<EditableActivity> = {}): EditableActivity {
  return {
    id: 'n-1',
    name: 'Nodo',
    type: 'theory',
    isMandatory: true,
    allowedRetries: 0,
    positionX: 0,
    positionY: 0,
    ...overrides,
  };
}

describe('newNodeFromEditor', () => {
  it('passes selected item effects to the post-creation save', () => {
    const dto = newNodeFromEditor(
      result({
        nodeType: 'practical-challenge',
        allowedItemEffects: ['ABSORB_FAILURE'],
      }),
    );
    expect(dto.allowedItemEffects).toEqual(['ABSORB_FAILURE']);
  });
  it('reads isMandatory from the dialog for a content node', () => {
    const dto = newNodeFromEditor(result({ nodeType: 'theory', isMandatory: false }));
    expect(dto.isMandatory).toBe(false);
  });

  it('defaults a content node to mandatory when the dialog does not say (checkbox starts checked)', () => {
    const dto = newNodeFromEditor(result({ nodeType: 'theory', isMandatory: undefined }));
    expect(dto.isMandatory).toBe(true);
  });

  it('reads mandatory from the dialog for a challenge node too', () => {
    const dto = newNodeFromEditor(result({ nodeType: 'practical-challenge', isMandatory: false }));
    expect(dto.isMandatory).toBe(false);
  });

  it('reads mandatory from the dialog for a boss too', () => {
    const dto = newNodeFromEditor(result({ nodeType: 'boss', isMandatory: false }));
    expect(dto.isMandatory).toBe(false);
  });

  it('reads the lives policy from the dialog for a challenge node (T-41.3)', () => {
    const dto = newNodeFromEditor(
      result({ nodeType: 'practical-challenge', livesPolicy: 'RECOVERY' }),
    );
    expect(dto.livesPolicy).toBe('RECOVERY');
  });

  it('drops the lives policy for non-challenge nodes (backend only accepts STANDARD there)', () => {
    const dto = newNodeFromEditor(result({ nodeType: 'theory', livesPolicy: 'RECOVERY' }));
    expect(dto.livesPolicy).toBeUndefined();
  });

  it('creates nodes as available unless the dialog says otherwise (T-41.3)', () => {
    expect(newNodeFromEditor(result({})).available).toBe(true);
    expect(newNodeFromEditor(result({ available: false })).available).toBe(false);
  });

  it('reads the icon from the dialog for a challenge node (HU-43, T-43.3)', () => {
    const dto = newNodeFromEditor(
      result({ nodeType: 'practical-challenge', iconKey: 'generic_sword' }),
    );
    expect(dto.iconKey).toBe('generic_sword');
  });

  it('drops the icon for non-challenge nodes (HU-43)', () => {
    const dto = newNodeFromEditor(result({ nodeType: 'theory', iconKey: 'generic_sword' }));
    expect(dto.iconKey).toBeUndefined();
  });

  it('reads the difficulty of a challenge node and drops it for a reading node', () => {
    expect(
      newNodeFromEditor(result({ nodeType: 'practical-challenge', difficulty: 'ADVANCED' }))
        .difficulty,
    ).toBe('ADVANCED');
    expect(
      newNodeFromEditor(result({ nodeType: 'theory', difficulty: 'ADVANCED' })).difficulty,
    ).toBe(undefined);
  });

  it('never takes the retries from the dialog: they belong to the Motor (P-23)', () => {
    // Sending 1 here would override the Motor's default for every new node; absent means no override.
    expect(newNodeFromEditor(result({ nodeType: 'practical-challenge' })).allowedRetries).toBe(
      undefined,
    );
  });

  it('carries whether the new node uses the AI, inheriting when the dialog does not say', () => {
    expect(newNodeFromEditor(result({ usesAi: true })).usesAi).toBe(true);
    expect(newNodeFromEditor(result({ usesAi: false })).usesAi).toBe(false);
    // No override: the challenge and the cohort decide, which is not the same as «off».
    expect(newNodeFromEditor(result({})).usesAi).toBeNull();
  });

  it('carries the AI assistants of the new node, and no override when absent', () => {
    expect(newNodeFromEditor(result({ aiRoles: ['TUTOR'] })).aiRoles).toEqual(['TUTOR']);
    expect(newNodeFromEditor(result({ aiRoles: [] })).aiRoles).toEqual([]);
    expect('aiRoles' in newNodeFromEditor(result({}))).toBe(false);
  });
});

describe('editedNodeFromEditor', () => {
  it('updates isMandatory from the dialog for a content node', () => {
    const current = activity({ type: 'theory', isMandatory: true });
    const dto = editedNodeFromEditor(result({ nodeType: 'theory', isMandatory: false }), current);
    expect(dto.isMandatory).toBe(false);
  });

  it('keeps the current value for a content node when the dialog does not say', () => {
    const current = activity({ type: 'theory', isMandatory: false });
    const dto = editedNodeFromEditor(
      result({ nodeType: 'theory', isMandatory: undefined }),
      current,
    );
    expect(dto.isMandatory).toBe(false);
  });

  it('keeps the current value for a non-content node regardless of the dialog', () => {
    const current = activity({ type: 'boss', isMandatory: true });
    const dto = editedNodeFromEditor(result({ nodeType: 'boss', isMandatory: false }), current);
    expect(dto.isMandatory).toBe(false);
  });

  it('updates the lives policy from the dialog for a challenge node (T-41.3)', () => {
    const current = activity({ type: 'practical-challenge', livesPolicy: 'STANDARD' });
    const dto = editedNodeFromEditor(
      result({ nodeType: 'practical-challenge', livesPolicy: 'RECOVERY' }),
      current,
    );
    expect(dto.livesPolicy).toBe('RECOVERY');
  });

  it('keeps the current lives policy when the dialog does not say (T-41.3)', () => {
    const current = activity({ type: 'practical-challenge', livesPolicy: 'RECOVERY' });
    const dto = editedNodeFromEditor(
      result({ nodeType: 'practical-challenge', livesPolicy: undefined }),
      current,
    );
    expect(dto.livesPolicy).toBe('RECOVERY');
  });

  it('resets the lives policy to STANDARD when the node stops being a challenge (T-41.3)', () => {
    const current = activity({ type: 'practical-challenge', livesPolicy: 'RECOVERY' });
    const dto = editedNodeFromEditor(result({ nodeType: 'theory' }), current);
    expect(dto.livesPolicy).toBe('STANDARD');
  });

  it('updates the difficulty of a challenge node, keeping the current one when absent', () => {
    const current = activity({ type: 'practical-challenge', difficulty: 'BASIC' });
    expect(
      editedNodeFromEditor(
        result({ nodeType: 'practical-challenge', difficulty: 'MEDIUM' }),
        current,
      ).difficulty,
    ).toBe('MEDIUM');
    expect(
      editedNodeFromEditor(result({ nodeType: 'practical-challenge' }), current).difficulty,
    ).toBe('BASIC');
  });

  it('updates availability from the dialog, keeping the current value when absent (T-41.3)', () => {
    const current = activity({ available: true });
    expect(editedNodeFromEditor(result({ available: false }), current).available).toBe(false);
    expect(editedNodeFromEditor(result({ available: undefined }), current).available).toBe(true);
  });

  it('updates the icon from the dialog, keeping the current one when absent (HU-43)', () => {
    const current = activity({ type: 'practical-challenge', iconKey: 'generic_star' });
    expect(
      editedNodeFromEditor(
        result({ nodeType: 'practical-challenge', iconKey: 'generic_gem' }),
        current,
      ).iconKey,
    ).toBe('generic_gem');
    expect(editedNodeFromEditor(result({ nodeType: 'practical-challenge' }), current).iconKey).toBe(
      'generic_star',
    );
  });

  it('drops the icon when the node stops being a challenge (HU-43)', () => {
    const current = activity({ type: 'practical-challenge', iconKey: 'generic_star' });
    expect(editedNodeFromEditor(result({ nodeType: 'theory' }), current).iconKey).toBeUndefined();
  });
});

describe('material of a reading node (T-04.3)', () => {
  it('carries the chosen material of a new reading node', () => {
    const dto = newNodeFromEditor(result({ nodeType: 'theory', contentId: 'mat-1' }));
    expect(dto.contentId).toBe('mat-1');
  });

  it('carries the change of an edited reading node: a material, unlink or keep', () => {
    const current = activity({ contentId: 'mat-1' });
    const edit = (contentId: string | null | undefined): string | null | undefined =>
      editedNodeFromEditor(result({ nodeType: 'theory', contentId }), current).contentId;

    expect(edit('mat-2')).toBe('mat-2');
    expect(edit(null)).toBeNull();
    expect(edit(undefined)).toBeUndefined();
  });

  it('never sends a material for a node that is not a reading', () => {
    const chosen = result({ nodeType: 'practical-challenge', contentId: 'mat-1' });

    expect(newNodeFromEditor(chosen).contentId).toBeUndefined();
    expect(editedNodeFromEditor(chosen, activity()).contentId).toBeUndefined();
  });
});

describe('biome round trip (editor <-> roadmap)', () => {
  it('keeps every editor biome when it is saved and reopened', () => {
    for (const biome of [
      'meadow',
      'desert',
      'snow',
      'lava',
      'space',
      'japan',
      'cyberpunk',
      'zombie',
      'cemetery',
      'pirate',
    ] as const) {
      expect(toEditorBiome(toRoadmapBiome(biome))).toBe(biome);
    }
  });

  it('maps the space biome to the roadmap Space folder', () => {
    expect(toRoadmapBiome('space')).toBe('Space');
    expect(toEditorBiome('Space')).toBe('space');
  });

  it('maps the japan biome to the roadmap Japan folder', () => {
    expect(toRoadmapBiome('japan')).toBe('Japan');
    expect(toEditorBiome('Japan')).toBe('japan');
  });

  it('maps the zombie biome to the roadmap Zombie folder', () => {
    expect(toRoadmapBiome('zombie')).toBe('Zombie');
    expect(toEditorBiome('Zombie')).toBe('zombie');
  });

  it('maps the cemetery biome to the roadmap Cemetery name', () => {
    expect(toRoadmapBiome('cemetery')).toBe('Cemetery');
    expect(toEditorBiome('Cemetery')).toBe('cemetery');
  });

  it('maps the pirate biome to the roadmap pirate name', () => {
    expect(toRoadmapBiome('pirate')).toBe('pirate');
    expect(toEditorBiome('pirate')).toBe('pirate');
  });
});

describe('editedNodeFromEditor limits', () => {
  it('clears saved challenge limits when their seeded fields are empty', () => {
    const current = activity({
      type: 'practical-challenge',
      allowedRetries: 4,
      timeLimitMinutes: 35,
    });
    const dto = editedNodeFromEditor(
      result({ nodeType: 'practical-challenge', allowedRetries: null, timeLimitMinutes: null }),
      current,
    );

    expect(dto.allowedRetries).toBeNull();
    expect(dto.timeLimitMinutes).toBeNull();
  });

  it('keeps saved challenge limits when their seeded values are unchanged', () => {
    const current = activity({
      type: 'practical-challenge',
      allowedRetries: 4,
      timeLimitMinutes: 35,
    });
    const dto = editedNodeFromEditor(
      result({ nodeType: 'practical-challenge', allowedRetries: 4, timeLimitMinutes: 35 }),
      current,
    );

    expect(dto.allowedRetries).toBe(4);
    expect(dto.timeLimitMinutes).toBe(35);
  });
});

describe('dateTimeFieldValue', () => {
  it('keeps the current time and can add the default week', () => {
    const now = new Date(2026, 9, 25, 18, 42);
    expect(dateTimeFieldValue(now)).toBe('2026-10-25T18:42');
    expect(dateTimeFieldValue(now, 7)).toBe('2026-11-01T18:42');
  });
});

describe('nodeEditNeedsFullReplace', () => {
  const challenge = activity({
    type: 'practical-challenge',
    challengeId: 'ch-1',
    availableFrom: '2026-10-23T10:00:00Z',
    availableUntil: '2026-10-24T10:00:00Z',
    allowedRetries: 2,
    timeLimitMinutes: 45,
  });

  it('patches when the window and the limits did not change', () => {
    const edit = result({
      nodeType: 'practical-challenge',
      // The same instants, written with milliseconds: they are the same bound.
      availableFrom: '2026-10-23T10:00:00.000Z',
      availableUntil: '2026-10-24T10:00:00.000Z',
      allowedRetries: 2,
      timeLimitMinutes: 45,
    });

    expect(nodeEditNeedsFullReplace(edit, challenge)).toBe(false);
  });

  it('replaces the node when a bound changed or was emptied', () => {
    const laterUntil = result({
      nodeType: 'practical-challenge',
      availableFrom: '2026-10-23T10:00:00Z',
      availableUntil: '2026-10-26T10:00:00Z',
      allowedRetries: 2,
      timeLimitMinutes: 45,
    });
    const withoutFrom = result({
      nodeType: 'practical-challenge',
      availableUntil: '2026-10-24T10:00:00Z',
      allowedRetries: 2,
      timeLimitMinutes: 45,
    });

    expect(nodeEditNeedsFullReplace(laterUntil, challenge)).toBe(true);
    expect(nodeEditNeedsFullReplace(withoutFrom, challenge)).toBe(true);
  });

  it('replaces the node when the retries or the time limit changed or were emptied', () => {
    const moreRetries = result({
      nodeType: 'practical-challenge',
      availableFrom: '2026-10-23T10:00:00Z',
      availableUntil: '2026-10-24T10:00:00Z',
      allowedRetries: 5,
      timeLimitMinutes: 45,
    });
    const cleared = result({
      nodeType: 'practical-challenge',
      availableFrom: '2026-10-23T10:00:00Z',
      availableUntil: '2026-10-24T10:00:00Z',
      allowedRetries: null,
      timeLimitMinutes: null,
    });

    expect(nodeEditNeedsFullReplace(moreRetries, challenge)).toBe(true);
    expect(nodeEditNeedsFullReplace(cleared, challenge)).toBe(true);
  });

  it('replaces the node when it stops being a challenge, so its limits and challenge go away', () => {
    const theory = result({ nodeType: 'theory', availableFrom: '2026-10-23T10:00:00Z' });

    expect(nodeEditNeedsFullReplace(theory, challenge)).toBe(true);
  });

  it('patches a reading node that only changed its name', () => {
    const reading = activity({ type: 'theory', allowedRetries: undefined });

    expect(nodeEditNeedsFullReplace(result({ nodeType: 'theory' }), reading)).toBe(false);
  });
});

describe('editedNodeFromEditor and the write it asks for', () => {
  it('flags the full replacement only when the window or the limits were touched', () => {
    const current = activity({
      type: 'practical-challenge',
      challengeId: 'ch-1',
      availableFrom: '2026-10-23T10:00:00Z',
      allowedRetries: 2,
      timeLimitMinutes: 45,
    });

    expect(
      editedNodeFromEditor(
        result({
          nodeType: 'practical-challenge',
          availableFrom: '2026-10-23T10:00:00Z',
          allowedRetries: 2,
          timeLimitMinutes: 45,
        }),
        current,
      ).replaceBoundaries,
    ).toBe(false);

    expect(
      editedNodeFromEditor(
        result({
          nodeType: 'practical-challenge',
          availableFrom: '2026-10-23T10:00:00Z',
          allowedRetries: 3,
          timeLimitMinutes: 45,
        }),
        current,
      ).replaceBoundaries,
    ).toBe(true);
  });
});
