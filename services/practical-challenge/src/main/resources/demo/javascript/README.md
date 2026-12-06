# JavaScript challenge base template

This repository supplies the JavaScript starter project materialized at the root
of each generated challenge. Open the project root in the editor:

```text
README.md
index.html
package.json
package-lock.json
vitest.config.js
src/index.js
src/style.css
visible/index.test.js
```

Use Node 22 and run from the project root:

```sh
npm ci
npm start # Vite preview on http://localhost:5173
npm test
```

The committed lockfile pins Vite to 6.4.5 and local Vitest to 5.0.3. Vite
listens on `0.0.0.0:5173`, matching the Desktop preview port contract. Keep the
default `vitest run` reporter: Desktop uses its summary for display only.

## Test boundary for the generator

The example private test is under `tests/hidden`; public tests are under
`visible`. The backend must keep private tests and their helpers on the private
tests branch when generating the student repository. They must never be copied
into `src` or bundled among student files. The Vitest configuration runs both
directories when present; the student checkout contains only public tests.