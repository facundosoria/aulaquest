import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';

import { describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';

import { CONTENTS_PATH, ContentCatalogService } from './content-catalog.service';

describe('ContentCatalogService', () => {
  const post = vi.fn();
  const put = vi.fn(() => of({}));
  const get = vi.fn(() => of({}));
  const httpStub = {
    post,
    put,
    get,
    resource: vi.fn((_request?: unknown) => ({ reload: vi.fn() })),
  };

  const service = (): ContentCatalogService => {
    post.mockReset();
    post.mockReturnValue(of({}));
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: httpStub },
        { provide: CohortContextFacade, useValue: { cohort: () => null } },
      ],
    });
    return TestBed.inject(ContentCatalogService);
  };

  const ITEMS = [{ itemVersionId: 10, order: 1, points: 100 }];

  it('envía solo versión y puntajes al endpoint de puntos e impacto', () => {
    const catalog = service();
    catalog.pointsImpact('content-1', ITEMS).subscribe();
    catalog.updatePoints('content-1', ITEMS).subscribe();
    const body = { items: [{ itemVersionId: 10, points: 100 }] };
    expect(post).toHaveBeenCalledWith(
      `${CONTENTS_PATH}/content-1/points/impact`,
      body,
      expect.anything(),
    );
    expect(put).toHaveBeenCalledWith(`${CONTENTS_PATH}/content-1/points`, body, expect.anything());
  });

  it('consulta el historial, restaura y verifica la baja del desafío', () => {
    const catalog = service();
    catalog.historyResource(() => 'challenge-1');
    const historyRequest = httpStub.resource.mock.calls.at(-1)?.[0] as
      (() => { url: string }) | undefined;
    expect(historyRequest?.().url).toBe(`${CONTENTS_PATH}/by-challenge/challenge-1/history`);
    catalog.restore('challenge-1', 'content-1', 7).subscribe();
    expect(post).toHaveBeenCalledWith(
      `${CONTENTS_PATH}/by-challenge/challenge-1/restore`,
      { contentId: 'content-1', history_id: 7 },
      expect.anything(),
    );
    catalog.deactivationCheck('challenge-1').subscribe();
    expect(get).toHaveBeenCalledWith(
      `${CONTENTS_PATH}/by-challenge/challenge-1/deactivation-check`,
      expect.anything(),
    );
  });

  describe('compose (HU71)', () => {
    it('leaves the grade scale out, so the backend keeps 100, with the points on 100', () => {
      service().compose('challenge-1', ITEMS).subscribe();

      expect(post).toHaveBeenCalledWith(
        CONTENTS_PATH,
        {
          challengeId: 'challenge-1',
          items: ITEMS,
          presentationMode: 'CLASSIC',
          navigation: 'FREE',
          levelKind: 'WALKWAY',
          shuffleQuestions: false,
        },
        expect.anything(),
      );
    });
  });

  describe('navigation and level (HU74)', () => {
    it('sends the navigation and the level the professor chose', () => {
      service().compose('challenge-1', ITEMS, 'ARCADE', 'FORWARD_ONLY', 'TOWER').subscribe();

      expect(post).toHaveBeenCalledWith(
        CONTENTS_PATH,
        {
          challengeId: 'challenge-1',
          items: ITEMS,
          presentationMode: 'ARCADE',
          navigation: 'FORWARD_ONLY',
          levelKind: 'TOWER',
          shuffleQuestions: false,
        },
        expect.anything(),
      );
    });

    it('sends a free walkway when none is given', () => {
      service().compose('challenge-1', ITEMS, 'ARCADE').subscribe();

      expect(post.mock.calls[0]?.[1]).toMatchObject({ navigation: 'FREE', levelKind: 'WALKWAY' });
    });
  });

  describe('random question order (HU100)', () => {
    it('sends the random order when the professor turned it on', () => {
      service().compose('challenge-1', ITEMS, 'CLASSIC', 'FREE', 'WALKWAY', true).subscribe();

      expect(post.mock.calls[0]?.[1]).toMatchObject({ shuffleQuestions: true });
    });

    it("keeps the professor's order when nothing is said (CA4)", () => {
      service().compose('challenge-1', ITEMS).subscribe();

      expect(post.mock.calls[0]?.[1]).toMatchObject({ shuffleQuestions: false });
    });
  });

  describe('course of the composition (HU51)', () => {
    it('sends the course of the authoring context only when there is one', () => {
      const cohort = '786b5411-3abe-42a7-a49d-f42f64d6d001';
      const catalog = service();
      catalog
        .compose('challenge-1', ITEMS, 'CLASSIC', 'FREE', 'WALKWAY', false, cohort)
        .subscribe();
      catalog.compose('challenge-1', ITEMS).subscribe();

      expect(post.mock.calls[0]?.[1]).toMatchObject({
        courseCohortId: cohort,
        shuffleQuestions: false,
      });
      expect(post.mock.calls[1]?.[1]).not.toHaveProperty('courseCohortId');
    });
  });
});
