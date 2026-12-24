import fs from 'node:fs';
import path from 'node:path';

const targetFontsDir = path.resolve('target/generated-resources/frontend/static/fonts');
fs.mkdirSync(targetFontsDir, { recursive: true });

const fontFiles = [
  ['node_modules/@fontsource/wix-madefor-display/files/wix-madefor-display-latin-600-normal.woff2', 'wix-madefor-display-600.woff2'],
  ['node_modules/@fontsource/wix-madefor-display/files/wix-madefor-display-latin-700-normal.woff2', 'wix-madefor-display-700.woff2'],
  ['node_modules/@fontsource/instrument-sans/files/instrument-sans-latin-400-normal.woff2', 'instrument-sans-400.woff2'],
  ['node_modules/@fontsource/instrument-sans/files/instrument-sans-latin-600-normal.woff2', 'instrument-sans-600.woff2'],
  ['node_modules/@fontsource/red-hat-mono/files/red-hat-mono-latin-500-normal.woff2', 'red-hat-mono-500.woff2'],
  ['node_modules/@fontsource/red-hat-mono/files/red-hat-mono-latin-600-normal.woff2', 'red-hat-mono-600.woff2'],
  ['node_modules/material-symbols/material-symbols-outlined.woff2', 'material-symbols-outlined.woff2'],
];

for (const [src, dest] of fontFiles) {
  const srcPath = path.resolve(src);
  if (!fs.existsSync(srcPath)) {
    throw new Error(`Missing expected font asset: ${srcPath}`);
  }
  fs.copyFileSync(srcPath, path.join(targetFontsDir, dest));
}

const htmxDest = path.resolve('src/main/resources/static/js/htmx.min.js');
const htmxSrc = path.resolve('node_modules/htmx.org/dist/htmx.min.js');
if (!fs.existsSync(htmxDest) && fs.existsSync(htmxSrc)) {
  fs.mkdirSync(path.dirname(htmxDest), { recursive: true });
  fs.copyFileSync(htmxSrc, htmxDest);
}

console.log(`Copied ${fontFiles.length} self-hosted font/icon assets to ${targetFontsDir}`);
