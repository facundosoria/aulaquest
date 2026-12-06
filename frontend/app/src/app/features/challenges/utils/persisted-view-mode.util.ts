// TODO(T-15): remove this re-export once `courses/cohort-attempts-page` imports
// `core/utils/persisted-view-mode.util` directly (courses is another group's feature).
export {
  persistViewMode,
  readPersistedViewMode,
} from '../../../core/utils/persisted-view-mode.util';
