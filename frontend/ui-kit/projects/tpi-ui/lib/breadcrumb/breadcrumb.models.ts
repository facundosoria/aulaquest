import { Params, UrlTree } from '@angular/router';
import { GenericIconName } from '../icon/icon-names';

/** One sibling destination in the menu of a breadcrumb item. */
export interface GenericBreadcrumbMenuItem {
  id: string;
  label: string;
  /** Colored dot before the label, e.g. the color of a course. Decorative. */
  dotColor?: string;
  /** Marks the current destination; rendered with `aria-current="page"` and a check mark. */
  current?: boolean;
  /** Link-like closing entry, set apart from the list (e.g. "Ver todos mis cursos"). */
  footer?: boolean;
  /**
   * In-app destination rendered with `routerLink` (no page reload).
   */
  link?: string | UrlTree;
  /** Query parameters added to `link`. */
  queryParams?: Params;
}

export interface GenericBreadcrumbItem {
  id: string;
  label: string;
  href?: string;
  icon?: GenericIconName;
  /** Sibling destinations. When present, a chevron button follows the crumb and opens them. */
  menu?: GenericBreadcrumbMenuItem[];
  /**
   * Accessible name of the chevron button and its menu, e.g. "Cambiar de curso". Optional: without
   * it the name is "<menuLabelPrefix> <label>", which stays distinct from the crumb's own name.
   */
  menuLabel?: string;
  /**
   * In-app destination rendered with `routerLink` (no page reload). Wins over `href`, which
   * stays as the fallback for consumers that do not use the router.
   */
  link?: string | UrlTree;
  /** Query parameters added to `link`. */
  queryParams?: Params;
}
