import { dirname, join } from 'node:path';
import { Language, Parser, type Tree } from 'web-tree-sitter';

export type SourceLanguage = 'java' | 'csharp';

/** Dónde están los archivos WASM: el runtime de tree-sitter y una gramática por lenguaje. */
export interface GrammarAssets {
  readonly runtime: string;
  readonly java: string;
  readonly csharp: string;
}

/**
 * Ubica los archivos WASM a partir de un `require.resolve` (el de la app o el de un test). El runtime
 * de tree-sitter está junto al punto de entrada del paquete.
 */
export function resolveGrammarAssets(resolve: (id: string) => string): GrammarAssets {
  return {
    runtime: join(dirname(resolve('web-tree-sitter')), 'tree-sitter.wasm'),
    java: resolve('tree-sitter-wasms/out/tree-sitter-java.wasm'),
    csharp: resolve('tree-sitter-wasms/out/tree-sitter-c_sharp.wasm'),
  };
}

export interface GrammarLoader {
  /** Parsea un texto. El caller libera el árbol con `tree.delete()`. */
  parse(language: SourceLanguage, text: string): Promise<Tree>;
}

/**
 * Carga tree-sitter (WASM, sin código nativo: corre igual en el main de Electron y en los tests) la
 * primera vez que se usa y reutiliza el parser. Las gramáticas son las de Java y C#.
 */
export function createGrammarLoader(assets: GrammarAssets): GrammarLoader {
  let ready: Promise<{ parser: Parser; languages: Record<SourceLanguage, Language> }> | undefined;

  function load() {
    ready ??= (async () => {
      await Parser.init({ locateFile: () => assets.runtime });
      const [java, csharp] = await Promise.all([
        Language.load(assets.java),
        Language.load(assets.csharp),
      ]);
      return { parser: new Parser(), languages: { java, csharp } };
    })();
    return ready;
  }

  return {
    async parse(language, text) {
      const { parser, languages } = await load();
      parser.setLanguage(languages[language]);
      const tree = parser.parse(text);
      if (tree === null) throw new Error('tree-sitter returned no tree');
      return tree;
    },
  };
}
