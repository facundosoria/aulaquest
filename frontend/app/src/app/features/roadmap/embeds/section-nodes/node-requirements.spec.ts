import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../../core/i18n';
import type { Activity, Section } from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { provideRoadmapEditorTesting } from '../roadmap-editor.testing';
import { nodeRequirementsOf } from './node-requirements';

describe('nodeRequirementsOf', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideRoadmapEditorTesting()],
    });
  });

  it('formats an optional node without prerequisites as "Opcional · Abierto al entrar a la unidad"', () => {
    const store = TestBed.inject(RoadmapStore);
    const i18n = TestBed.inject(I18nPort);
    const node: Activity = {
      id: 'node-opt',
      name: 'Lectura opcional',
      type: 'theory',
      isMandatory: false,
      positionX: 0,
      positionY: 0,
    };

    const result = nodeRequirementsOf(node, store, i18n);
    expect(result.isMandatory).toBe(false);
    expect(result.mandatoryLabel).toBe('Opcional');
    expect(result.ruleText).toBe('Abierto al entrar a la unidad');
    expect(result.formatted).toBe('Opcional · Abierto al entrar a la unidad');
  });

  it('formats a mandatory node with single prerequisite as "Obligatorio · Requiere: {name}"', () => {
    const store = TestBed.inject(RoadmapStore);
    const i18n = TestBed.inject(I18nPort);

    const prevNode: Activity = {
      id: 'prev-1',
      name: 'Teoría 1',
      type: 'theory',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
    };
    const node: Activity = {
      id: 'node-req',
      name: 'Desafío 1',
      type: 'practical-challenge',
      isMandatory: true,
      positionX: 100,
      positionY: 0,
    };
    const unit: Section = {
      id: 'unit-1',
      name: 'Unidad 1',
      xpThreshold: 0,
      order: 1,
      activities: [prevNode, node],
    };

    vi.spyOn(store, 'sections').mockReturnValue([unit]);
    vi.spyOn(store, 'connections').mockReturnValue([
      {
        id: 'c1',
        nodeOriginId: 'prev-1',
        nodeDestinationId: 'node-req',
      },
    ]);

    const result = nodeRequirementsOf(node, store, i18n);
    expect(result.isMandatory).toBe(true);
    expect(result.mandatoryLabel).toBe('Obligatorio');
    expect(result.ruleText).toBe('Requiere: Teoría 1');
    expect(result.formatted).toBe('Obligatorio · Requiere: Teoría 1');
  });

  it('formats multiple prerequisites with AND mode as "Obligatorio · Requiere: A, B (todos)"', () => {
    const store = TestBed.inject(RoadmapStore);
    const i18n = TestBed.inject(I18nPort);

    const n1: Activity = {
      id: 'n1',
      name: 'Teoría 1',
      type: 'theory',
      positionX: 0,
      positionY: 0,
      isMandatory: false,
    };
    const n2: Activity = {
      id: 'n2',
      name: 'Práctica 2',
      type: 'practical-challenge',
      positionX: 50,
      positionY: 0,
      isMandatory: false,
    };
    const target: Activity = {
      id: 'target',
      name: 'Desafío Final',
      type: 'practical-challenge',
      isMandatory: true,
      positionX: 100,
      positionY: 0,
    };
    const unit: Section = {
      id: 'unit-1',
      name: 'Unidad 1',
      xpThreshold: 0,
      order: 1,
      activities: [n1, n2, target],
    };

    vi.spyOn(store, 'sections').mockReturnValue([unit]);
    vi.spyOn(store, 'connections').mockReturnValue([
      { id: 'c1', nodeOriginId: 'n1', nodeDestinationId: 'target' },
      { id: 'c2', nodeOriginId: 'n2', nodeDestinationId: 'target' },
    ]);

    const result = nodeRequirementsOf(target, store, i18n);
    expect(result.formatted).toBe('Obligatorio · Requiere: Teoría 1, Práctica 2 (todos)');
  });
});
