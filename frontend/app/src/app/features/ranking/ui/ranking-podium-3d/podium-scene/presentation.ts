import type { RankingPodiumStageStep } from '../ranking-podium-3d.models';

type Tier = RankingPodiumStageStep['tier'];
export interface PodiumPresentationFrame {
  /** Null for the final pullback to the complete podium. */
  tier: Tier | null;
  progress: number;
}

/** A visible-time sequence. Hidden tabs pause with the scene; no timers or extra render loop. */
export class PodiumPresentation {
  private shots: { tier: Tier | null; seconds: number }[] = [];
  private elapsed = 0;

  start(steps: readonly RankingPodiumStageStep[]): PodiumPresentationFrame | null {
    this.shots = (['bronze', 'silver', 'gold'] as const)
      .filter(tier =>
        steps.some(step => step.tier === tier && step.label && step.position !== null),
      )
      .map(tier => ({ tier, seconds: tier === 'gold' ? 9 : 6 }));
    if (this.shots.length) this.shots.push({ tier: null, seconds: 4 });
    this.elapsed = 0;
    return this.advance(0);
  }

  advance(dt: number): PodiumPresentationFrame | null {
    this.elapsed += Math.max(0, dt);
    let time = this.elapsed;
    for (const shot of this.shots) {
      if (time < shot.seconds) return { tier: shot.tier, progress: time / shot.seconds };
      time -= shot.seconds;
    }
    this.stop();
    return null;
  }

  stop(): void {
    this.shots = [];
    this.elapsed = 0;
  }
}
