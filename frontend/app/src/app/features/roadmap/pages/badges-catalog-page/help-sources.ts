import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { BADGES_CATALOG_HELP_TOPICS } from './help-topics';

/** Evidence and approval for the short explanation shown on editable teacher badges. */
export const BADGES_CATALOG_HELP_SOURCES: Readonly<
  Record<keyof typeof BADGES_CATALOG_HELP_TOPICS, HelpSources>
> = {
  teacherBadge: [
    'tpi-roadmap@00936055563225017f1689f822fe66ed72a07db1:src/main/java/com/utn/tpi/roadmap/services/BadgeCatalogService.java (L58-L62, L65-L75)',
    'defined by the user, 2026-10-25 (Spanish and English text approved)',
  ],
  teacherBadges: [
    'tpi-front@feature/badges-catalog-polish:src/app/features/ranking/domain/ranking.rules.ts (CASCADE, RF-RNK-11: badges settle a tie first)',
    'defined by the user, 2026-10-30 (the badges are for breaking ties)',
  ],
  suggestedBadges: [
    'tpi-front@fix/badges-info-hints:src/assets/i18n/es.json (former subtitle of the dialog, badges.suggested.panelHelp: choose which to create, change values, edit or remove later)',
    'defined by the user, 2026-11-21 (Spanish and English text approved)',
  ],
  badgeStats: [
    'tpi-front@fix/badges-info-hints:src/assets/i18n/es.json (former summary of the section, badges.stats.summary: how many students earned each badge, which nobody earned, which is earned most)',
    'defined by the user, 2026-11-21 (Spanish and English text approved)',
  ],
  studentBadges: [
    'tpi-front@feature/badges-catalog-polish:src/app/features/ranking/domain/ranking.rules.ts (CASCADE, RF-RNK-11: badges settle a tie first)',
    'defined by the user, 2026-10-30 (the badges are for breaking ties)',
  ],
};
