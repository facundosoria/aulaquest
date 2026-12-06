import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { RobotSkinOwnershipService } from './robot-skin-ownership.service';

const URL = '/api/market/students/me/robot-skins';

/** Lets the resource send its request and publish the answer. */
async function settle(): Promise<void> {
  TestBed.tick();
  await new Promise(resolve => setTimeout(resolve));
  TestBed.tick();
}

describe('RobotSkinOwnershipService', () => {
  let service: RobotSkinOwnershipService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [RobotSkinOwnershipService, provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(RobotSkinOwnershipService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('asks nothing until a skin is on screen', async () => {
    await settle();
    http.expectNone(URL);
    expect(service.owns('ROBOT_SKIN_RED')).toBe(false);
  });

  it('asks once and tells which skins are owned', async () => {
    service.request();
    await settle();
    service.request();
    await settle();

    const req = http.expectOne(URL);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ owned: ['ROBOT_SKIN_RED', 'ROBOT_SKIN_UNKNOWN'] });
    await settle();

    expect(service.owns('ROBOT_SKIN_RED')).toBe(true);
    expect(service.owns('ROBOT_SKIN_GOLD')).toBe(false);
    expect(service.owned().size).toBe(1);
    expect(service.failed()).toBe(false);
  });

  it('blocks nothing when the request fails', async () => {
    service.request();
    await settle();
    http.expectOne(URL).flush('boom', { status: 500, statusText: 'Server Error' });
    await settle();

    expect(service.failed()).toBe(true);
    expect(service.owns('ROBOT_SKIN_RED')).toBe(false);
  });

  it('asks again on refresh, but only after the first request', async () => {
    service.refresh();
    await settle();
    http.expectNone(URL);

    service.request();
    await settle();
    http.expectOne(URL).flush({ owned: [] });
    await settle();

    service.refresh();
    await settle();
    http.expectOne(URL).flush({ owned: ['ROBOT_SKIN_GOLD'] });
    await settle();
    expect(service.owns('ROBOT_SKIN_GOLD')).toBe(true);
  });
});
