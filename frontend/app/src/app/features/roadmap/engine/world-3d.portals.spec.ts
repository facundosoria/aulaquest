import '@angular/compiler';
import { beforeEach, describe, expect, it, vi, type Mock } from 'vitest';
import { World3dService } from './world-3d.service';

interface FakePortal {
  spot: { zoneId: string };
  state: string;
  dispose: Mock<() => void>;
}

interface PortalInternals {
  portals: Map<string, FakePortal>;
  lastNearPortalId: string | null;
  buildPortalAt: (spot: { zoneId: string }, state: string) => FakePortal;
  placePortals: (layout: { portals?: { zoneId: string }[] }) => void;
}

function fakePortal(zoneId: string, state: string): FakePortal {
  return { spot: { zoneId }, state, dispose: vi.fn<() => void>() };
}

describe('World3dService zone portals (HU-58)', () => {
  let world: World3dService;
  let internals: PortalInternals;

  beforeEach(() => {
    world = Object.create(World3dService.prototype) as World3dService;
    internals = world as unknown as PortalInternals;
    internals.portals = new Map([
      ['z1', fakePortal('z1', 'open')],
      ['z2', fakePortal('z2', 'open')],
    ]);
    internals.lastNearPortalId = 'z1';
    internals.buildPortalAt = (spot, state): FakePortal => fakePortal(spot.zoneId, state);
  });

  it('releases a portal before rebuilding it in its new state, and only that one', () => {
    const [first, second] = [...internals.portals.values()];

    world.setPortalStates(new Map([['z1', 'complete']]));

    expect(first.dispose).toHaveBeenCalledOnce();
    expect(second.dispose).not.toHaveBeenCalled();
    expect(internals.portals.get('z1')!.state).toBe('complete');
  });

  it("releases every portal of the previous island when the layout's portals are placed", () => {
    const previous = [...internals.portals.values()];

    internals.placePortals({ portals: [{ zoneId: 'z3' }] });

    for (const portal of previous) expect(portal.dispose).toHaveBeenCalledOnce();
    expect([...internals.portals.keys()]).toEqual(['z3']);
    expect(internals.lastNearPortalId).toBeNull();
  });
});
