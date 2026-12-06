#!/usr/bin/env node

const { execFileSync } = require('node:child_process');
const { mkdtemp, readdir, rm, writeFile } = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');
const angularBuildPath = path.join(__dirname, '../node_modules/@angular/build');
const { ComponentStylesheetBundler } = require(
  path.join(angularBuildPath, 'src/tools/esbuild/angular/component-stylesheets.js'),
);
const { getSupportedBrowsers } = require(
  path.join(angularBuildPath, 'src/utils/supported-browsers.js'),
);
const { transformSupportedBrowsersToTargets } = require(
  path.join(angularBuildPath, 'src/tools/esbuild/target.js'),
);

const root = process.cwd();
const base = '9ea4b684d25e92ca158cc3c650c7d9dd6ed57e44';
const featureRoot = path.join(root, 'src/app/features/challenges/theoretical-challenges');
const limitBytes = 4000;
const baselineFiles = [
  'src/app/features/challenges/theoretical-challenges/pages/compose-quiz-page/compose-quiz-page.component.css',
  'src/app/features/challenges/theoretical-challenges/ui/arcade-walkway/arcade-walkway.component.css',
  'src/app/features/challenges/theoretical-challenges/ui/theory-item-form/theory-item-form.component.css',
  'src/app/features/challenges/theoretical-challenges/ui/rosco-creator/rosco-creator.component.css',
];

async function cssFiles(directory) {
  const entries = await readdir(directory, { withFileTypes: true });
  const nested = await Promise.all(
    entries.map(entry => {
      const entryPath = path.join(directory, entry.name);
      return entry.isDirectory()
        ? cssFiles(entryPath)
        : entry.name.endsWith('.css')
          ? [entryPath]
          : [];
    }),
  );
  return nested.flat();
}

function bundlerOptions(workspaceRoot) {
  return {
    workspaceRoot,
    optimization: true,
    inlineFonts: false,
    sourcemap: false,
    sourcesContent: false,
    outputNames: { bundles: '[name]', media: 'media/[name]' },
    target: transformSupportedBrowsersToTargets(getSupportedBrowsers(root, { warn() {} })),
    cacheOptions: { enabled: false, path: '', basePath: '' },
  };
}

async function bundle(cssPath, workspaceRoot = root) {
  const bundler = new ComponentStylesheetBundler(bundlerOptions(workspaceRoot), 'css', false);
  try {
    const result = await bundler.bundleFile(cssPath);
    if (result.errors?.length) {
      throw new Error(
        `${path.relative(root, cssPath)}: ${result.errors.map(error => error.text).join('; ')}`,
      );
    }
    return Buffer.byteLength(result.contents, 'utf8');
  } finally {
    await bundler.dispose();
  }
}

async function main() {
  const currentFiles = (await cssFiles(featureRoot)).sort();
  const measured = await Promise.all(
    currentFiles.map(async file => ({
      file: path.relative(root, file).replaceAll(path.sep, '/'),
      bytes: await bundle(file),
    })),
  );

  const tempRoot = await mkdtemp(path.join(os.tmpdir(), 'g04-style-baseline-'));
  const baseline = [];
  try {
    for (const relativePath of baselineFiles) {
      let source;
      try {
        source = execFileSync('git', ['show', `${base}:${relativePath}`], {
          cwd: root,
          encoding: 'utf8',
        });
      } catch {
        continue;
      }
      const tempFile = path.join(tempRoot, path.basename(relativePath));
      await writeFile(tempFile, source, 'utf8');
      baseline.push({ file: relativePath, bytes: await bundle(tempFile, tempRoot) });
    }
  } finally {
    await rm(tempRoot, { recursive: true, force: true });
  }

  const angularBuildPackage = require(path.join(angularBuildPath, 'package.json'));
  console.log(
    `Angular component CSS: ${angularBuildPackage.version}; optimized esbuild bundle; UTF-8 bytes; limit ${limitBytes}.`,
  );
  console.log('\nBaseline at ' + base.slice(0, 8) + ':');
  for (const item of baseline) console.log(`${item.bytes}\t${item.file}`);
  console.log('\nCurrent component styles:');
  for (const item of measured) console.log(`${item.bytes}\t${item.file}`);
  const over = measured.filter(item => item.bytes > limitBytes);
  if (over.length) {
    console.error(`\n${over.length} stylesheet(s) exceed ${limitBytes} bytes.`);
    process.exitCode = 1;
  }
}

main().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
