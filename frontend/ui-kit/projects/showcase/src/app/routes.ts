import { Routes } from '@angular/router';

export const ROUTES: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'foundations' },
  {
    path: 'foundations',
    title: 'Fundamentos · UI Kit',
    loadComponent: () => import('./pages/foundations.page').then(m => m.FoundationsPage),
  },
  {
    path: 'widget-tokens',
    title: 'Tokens Aula Quest · UI Kit',
    loadComponent: () => import('./pages/widget-tokens.page').then(m => m.WidgetTokensPage),
  },
  {
    path: 'actions',
    title: 'Acciones · UI Kit',
    loadComponent: () => import('./pages/actions.page').then(m => m.ActionsPage),
  },
  {
    path: 'status',
    title: 'Etiquetas · UI Kit',
    loadComponent: () => import('./pages/status.page').then(m => m.StatusPage),
  },
  {
    path: 'feedback',
    title: 'Avisos y carga · UI Kit',
    loadComponent: () => import('./pages/feedback.page').then(m => m.FeedbackPage),
  },
  {
    path: 'forms',
    title: 'Formularios · UI Kit',
    loadComponent: () => import('./pages/forms.page').then(m => m.FormsPage),
  },
  {
    path: 'selection',
    title: 'Selección · UI Kit',
    loadComponent: () => import('./pages/selection.page').then(m => m.SelectionPage),
  },
  {
    path: 'navigation',
    title: 'Navegación · UI Kit',
    loadComponent: () => import('./pages/navigation.page').then(m => m.NavigationPage),
  },
  {
    path: 'containers',
    title: 'Contenedores · UI Kit',
    loadComponent: () => import('./pages/containers.page').then(m => m.ContainersPage),
  },
  {
    path: 'overlays',
    title: 'Superposiciones · UI Kit',
    loadComponent: () => import('./pages/overlays.page').then(m => m.OverlaysPage),
  },
  {
    path: 'data',
    title: 'Datos · UI Kit',
    loadComponent: () => import('./pages/data.page').then(m => m.DataPage),
  },
  {
    path: 'extras',
    title: 'Colaboración y datos · UI Kit',
    loadComponent: () => import('./pages/extras.page').then(m => m.ExtrasPage),
  },
  {
    path: 'technical',
    title: 'Contenido técnico · UI Kit',
    loadComponent: () => import('./pages/technical.page').then(m => m.TechnicalPage),
  },
  {
    path: 'gamification',
    title: 'Gamificación · UI Kit',
    loadComponent: () => import('./pages/gamification.page').then(m => m.GamificationPage),
  },
  {
    path: 'economy',
    title: 'Economía e ítems · UI Kit',
    loadComponent: () => import('./pages/economy.page').then(m => m.EconomyPage),
  },
  {
    path: 'learning',
    title: 'Aprendizaje · UI Kit',
    loadComponent: () => import('./pages/learning.page').then(m => m.LearningPage),
  },
  {
    path: 'market-capabilities',
    title: 'Market variants - UI Kit',
    loadComponent: () =>
      import('./pages/market-capabilities.page').then(m => m.MarketCapabilitiesPage),
  },
  { path: '**', redirectTo: 'foundations' },
];
