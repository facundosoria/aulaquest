import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import {
  GenericAchievementBadge,
  GenericAvatar,
  GenericBadgeShowcase,
  GenericCoinCounter,
  GenericInsigniaIcon,
  GenericCoursePill,
  GenericLevelBadge,
  GenericMascot,
  GENERIC_MASCOT_MOODS,
  GENERIC_MASCOTS,
  GenericRankingLeaderboard,
  GenericRankingRow,
  GenericStreakFlame,
  GenericXpBar,
  INSIGNIA_KINDS,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Gamificación. */
import { KitUses } from '../kit-uses';

import { EventLine } from '../event-line';

@Component({
  selector: 'tpi-showcase-gamification',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EventLine,
    KitUses,
    GenericAvatar,
    GenericBadgeShowcase,
    GenericCoinCounter,
    GenericInsigniaIcon,
    GenericCoursePill,
    GenericLevelBadge,
    GenericMascot,
    GenericRankingLeaderboard,
    GenericStreakFlame,
    GenericXpBar,
  ],
  templateUrl: './gamification.page.html',
})
export class GamificationPage {
  readonly gamificationEvent = signal('');
  readonly coursePillOpen = signal(false);
  readonly mascots = GENERIC_MASCOTS;
  readonly mascotMoods = GENERIC_MASCOT_MOODS;
  readonly insignias: GenericAchievementBadge[] = [
    {
      id: 'perfect',
      label: 'Sección perfecta',
      art: 'shield',
      earned: true,
      description: 'Completaste una sección entera sin perder vidas.',
    },
    {
      id: 'first-try',
      label: 'A la primera',
      art: 'target',
      earned: true,
      description: 'Superaste un nodo sin usar reintentos.',
    },
    {
      id: 'second-chance',
      label: 'Segunda oportunidad',
      art: 'heart',
      color: 'var(--accent-danger-fill)',
      earned: true,
      description: 'Recuperaste una vida perdida.',
    },
    {
      id: 'xp-gold',
      label: 'Hito de XP · Oro',
      art: 'trophy',
      color: 'var(--accent-gold-fill)',
      earned: false,
      description: 'Alcanzaste el tercer umbral de XP del curso.',
    },
  ];

  readonly insigniaKinds = INSIGNIA_KINDS;
  readonly rankingRows: GenericRankingRow[] = [
    {
      id: 'u1',
      rank: 1,
      name: 'Ana Gómez',
      xp: 940,
      mandatoryProgress: 100,
      livesLost: 0,
      tags: [{ label: 'P90', tone: 'success' }],
    },
    { id: 'u2', rank: 2, name: 'Bruno Pérez', xp: 810, mandatoryProgress: 85, livesLost: 1 },
    { id: 'u3', rank: 3, name: 'Carla Ruiz', xp: 690, mandatoryProgress: 70, livesLost: 3 },
    { id: 'u4', rank: 4, name: 'Dante Silva', xp: 520, mandatoryProgress: 50, livesLost: 2 },
  ];
}
