import { Injectable } from '@angular/core';
import { PreloadingStrategy, Route } from '@angular/router';
import { Observable, of } from 'rxjs';

/**
 * Loads in the background, once the app is up, the lazy routes the sidebar leads to: the ones that
 * declare `data: { preload: true }` (the role's sections and, inside a course, its tabs). The rest
 * keeps loading on demand, so the first screen is not delayed by chunks nobody may open.
 */
@Injectable({ providedIn: 'root' })
export class ShellPreloadStrategy implements PreloadingStrategy {
  preload(route: Route, load: () => Observable<unknown>): Observable<unknown> {
    return route.data?.['preload'] === true ? load() : of(null);
  }
}
