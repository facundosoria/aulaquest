import { Signal, WritableSignal, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import type { GenericTableRow } from '@2026-p4-fe/ui';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { I18nPort } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { RankingDataPort } from '../../data-access/ranking-data.port';
import type { BackendStudentRankingView } from '../../data-access/ranking-http/backend-ranking.dto';
import type { RankingSettings } from '../../data-access/ranking-settings.transport';
import { RankingSettingsPageComponent } from './ranking-settings-page.component';

interface PreviewState {
  draft: WritableSignal<RankingSettings | undefined>;
  displayedPreview: WritableSignal<BackendStudentRankingView | undefined>;
  rows: Signal<GenericTableRow[]>;
  fieldOptions: readonly { field: string; label: string }[];
  previewFieldHidden(row: GenericTableRow, key: string): boolean;
}

describe('ranking settings threshold-only preview', () => {
  let page: PreviewState;

  beforeEach(() => {
    const params = convertToParamMap({});
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: {} },
        { provide: ToastService, useValue: {} },
        { provide: RankingDataPort, useValue: {} },
        {
          provide: I18nPort,
          useValue: { lang: signal('es'), t: (key: string): string => key },
        },
        {
          provide: ActivatedRoute,
          useValue: { paramMap: of(params), snapshot: { paramMap: params } },
        },
      ],
    });
    page = TestBed.runInInjectionContext(
      () => new RankingSettingsPageComponent(),
    ) as unknown as PreviewState;
  });

  const preview = (): BackendStudentRankingView => ({
    role: 'STUDENT',
    visibility: 'COMPACT',
    me: null,
    top3: [],
    bottom3: [],
    list: [],
    totalEnrolled: 100,
    rankingOrder: 'XP',
    cutoffs: {
      p90: { position: 7, zone: 'p90', xpTotal: 900 },
      p10: { position: 91, zone: 'p10', xpTotal: 100 },
    },
  });

  it.each(['COMPACT', 'FULL'] as const)(
    'keeps two tied first positions in the %s preview',
    visibility => {
      const stats = {
        level: 1,
        badges: 0,
        lostLives: 0,
        completedExercises: 0,
        mandatoryPassedPct: 0,
        tiebreak: 'shared' as const,
      };
      const me = {
        studentId: 'me',
        position: 1,
        percentile: 100,
        zone: 'none' as const,
        xpTotal: 0,
        stats,
      };
      page.displayedPreview.set({
        ...preview(),
        visibility,
        me,
        totalEnrolled: 2,
        cutoffs: null,
        list: [me, { ...me, studentId: 'peer' }],
      });
      expect(page.rows().map(item => item['position'])).toEqual([1, 1]);
    },
  );

  it('uses the backend cutoff positions without requiring student stats or visible candidates', () => {
    page.displayedPreview.set(preview());

    expect(page.rows().map(row => row['id'])).toEqual(['p90', 'p10']);
    expect(page.rows().every(row => typeof row['label'] === 'string')).toBe(true);
  });

  it('omits P90 when the backend has no promotion candidate while preserving P10', () => {
    page.displayedPreview.set({
      ...preview(),
      cutoffs: { p90: null, p10: { position: 91, zone: 'p10' } },
    });

    expect(page.rows().map(row => row['id'])).toEqual(['p10']);
  });

  it('uses the view mode to control peer names', () => {
    expect(page.fieldOptions.map(option => option.field)).not.toContain('NAME');
    page.displayedPreview.set({ ...preview(), visibility: 'COMPACT' });
    expect(page.previewFieldHidden({ id: 'peer' }, 'name')).toBe(true);
    page.displayedPreview.set({ ...preview(), visibility: 'FULL' });
    expect(page.previewFieldHidden({ id: 'peer' }, 'name')).toBe(false);
  });

  it('updates blurred fields from the unsaved teacher selection', () => {
    page.draft.set({
      visibility: 'COMPACT',
      order: 'XP',
      compactHiddenFields: ['NAME', 'LEVEL'],
      fullHiddenFields: [],
    });
    page.displayedPreview.set({ ...preview(), visibility: 'COMPACT', hiddenFields: [] });
    const peer = { id: 'peer' };

    expect(page.previewFieldHidden(peer, 'name')).toBe(true);
    expect(page.previewFieldHidden(peer, 'level')).toBe(true);
    expect(page.previewFieldHidden(peer, 'metric')).toBe(false);
    expect(page.previewFieldHidden({ id: 'self' }, 'name')).toBe(false);

    page.draft.update(settings => ({ ...settings!, compactHiddenFields: [] }));
    expect(page.previewFieldHidden(peer, 'name')).toBe(true);
  });
});
