import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { map, Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { FunctionMode, FunctionModeValue, GatedFunction, ModeList } from './function-modes.models';

const FUNCTION_MODES_URL = '/llm/admin/function-modes';

const quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/** The mode of each gated function (`/llm/admin/function-modes`). */
@Injectable({ providedIn: 'root' })
export class FunctionModesService {
  private readonly http = inject(HttpGenericService);

  /**
   * @param when whether to fetch (platform scope only)
   * @returns the mode of every gated function
   */
  resource(when: () => boolean): HttpResourceRef<ModeList | undefined> {
    return this.http.resource<ModeList>(() =>
      when() ? { url: FUNCTION_MODES_URL, context: quiet() } : undefined,
    );
  }

  /**
   * @param fn the function to change
   * @param mode the new mode
   * @returns the mode as saved
   */
  setMode(fn: GatedFunction, mode: FunctionModeValue): Observable<FunctionMode> {
    return this.http
      .put<FunctionMode, { readonly mode: FunctionModeValue }>(
        `${FUNCTION_MODES_URL}/${fn}`,
        { mode },
        { context: quiet() },
      )
      .pipe(
        map(saved => ({ ...saved, function: saved?.function ?? fn, mode: saved?.mode ?? mode })),
      );
  }
}
