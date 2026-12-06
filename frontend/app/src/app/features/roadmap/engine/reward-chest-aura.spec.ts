import { describe, expect, it, vi } from 'vitest';
import { RewardChestAura } from './reward-chest-aura';

describe('reward chest aura', () => {
  it('only lights up when available, and preserves a static ring without effects', () => {
    const aura = new RewardChestAura();
    expect(aura.root.visible).toBe(false);
    aura.setState(true, true, false);
    expect(aura.root.visible).toBe(true);
    expect(aura.glow.visible).toBe(true);
    aura.setState(true, false, false);
    expect(aura.root.visible).toBe(true);
    expect(aura.glow.visible).toBe(false);
    expect(aura.particles.visible).toBe(false);
    aura.setState(false, true, false);
    expect(aura.root.visible).toBe(false);
  });
  it('freezes particles and pulse with reduced motion', () => {
    const aura = new RewardChestAura();
    aura.setState(true, true, true);
    const before = aura.ring.scale.clone();
    aura.update(3);
    expect(aura.ring.scale.equals(before)).toBe(true);
    expect(aura.glow.visible).toBe(false);
    expect(aura.particles.visible).toBe(false);
  });
  it('releases its own geometry and materials', () => {
    const aura = new RewardChestAura();
    const geometry = vi.spyOn(aura.ring.geometry, 'dispose');
    const material = vi.spyOn(aura.ring.material, 'dispose');
    aura.dispose();
    expect(geometry).toHaveBeenCalledOnce();
    expect(material).toHaveBeenCalledOnce();
    expect(aura.root.parent).toBeNull();
  });
});
