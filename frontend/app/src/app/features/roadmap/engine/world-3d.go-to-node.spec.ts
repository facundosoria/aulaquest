import '@angular/compiler';
import { beforeEach, describe, expect, it, vi, type Mock } from 'vitest';
import { World3dService } from './world-3d.service';

interface GoToNodeInternals {
  layout: unknown;
  charController: { char: object };
  callbacks: { isOpenNode: (id: string) => boolean };
  camController: { mode: string } | undefined;
  nodeSpot: (nodeId: string) => { x: number; z: number; fogNode: string } | null;
  walkTo: (x: number, z: number) => void;
  pendingWalk: { walk: () => void; until: number } | null;
  startPendingWalk: () => void;
  runPendingWalk: () => void;
}

describe('World3dService.goToNode', () => {
  let world: World3dService;
  let internals: GoToNodeInternals;
  let walkTo: Mock<(x: number, z: number) => void>;
  let open: boolean;

  beforeEach(() => {
    open = true;
    world = Object.create(World3dService.prototype) as World3dService;
    internals = world as unknown as GoToNodeInternals;
    walkTo = vi.fn<(x: number, z: number) => void>();
    internals.layout = {};
    internals.charController = { char: {} };
    internals.callbacks = { isOpenNode: (): boolean => open };
    internals.camController = { mode: 'follow' };
    internals.nodeSpot = (): { x: number; z: number; fogNode: string } => ({
      x: 4,
      z: 7,
      fogNode: 'n-1',
    });
    internals.walkTo = walkTo;
    internals.pendingWalk = null;
  });

  it('walks to an open node at once when the camera is on the character', () => {
    expect(world.goToNode('n-1')).toBe('walking');
    expect(walkTo).toHaveBeenCalledWith(4, 7);
  });

  it('also walks to a locked node, to show where it is, and still says it is locked', () => {
    open = false;
    expect(world.goToNode('n-1')).toBe('fogged');
    expect(walkTo).toHaveBeenCalledWith(4, 7);
  });

  it('holds the walk while the camera shows the node and while it comes back', () => {
    internals.camController = { mode: 'focus' };
    expect(world.goToNode('n-1')).toBe('walking');
    expect(walkTo).not.toHaveBeenCalled();

    // the camera finished its shot but is still returning: the route would be cleared every frame
    internals.camController = { mode: 'returning' };
    internals.startPendingWalk();
    expect(walkTo).not.toHaveBeenCalled();

    internals.camController = { mode: 'follow' };
    internals.startPendingWalk();
    expect(walkTo).toHaveBeenCalledTimes(1);
    expect(walkTo).toHaveBeenCalledWith(4, 7);

    // it runs once
    internals.startPendingWalk();
    expect(walkTo).toHaveBeenCalledTimes(1);
  });

  it('holds the walk for a locked node as well', () => {
    open = false;
    internals.camController = { mode: 'focus' };
    expect(world.goToNode('n-1')).toBe('fogged');
    expect(walkTo).not.toHaveBeenCalled();
    internals.camController = { mode: 'follow' };
    internals.startPendingWalk();
    expect(walkTo).toHaveBeenCalledWith(4, 7);
  });

  it('drops a walk that waited too long for a camera that never came back', () => {
    internals.pendingWalk = { walk: (): void => walkTo(1, 1), until: performance.now() - 1 };
    internals.camController = { mode: 'follow' };
    internals.startPendingWalk();
    expect(walkTo).not.toHaveBeenCalled();
    expect(internals.pendingWalk).toBeNull();
  });

  it('says there is no place for a node the map does not have, and does not walk', () => {
    internals.nodeSpot = (): null => null;
    expect(world.goToNode('milestone')).toBe('nowhere');
    expect(walkTo).not.toHaveBeenCalled();
  });

  it('is not ready before the world is built', () => {
    internals.layout = null;
    expect(world.goToNode('n-1')).toBe('notReady');
  });
});
