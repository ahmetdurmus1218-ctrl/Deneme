// Builds dist/studio.html: one self-contained page (Three.js + renderer inlined), written to assets/studio/ for both apps.
import { build } from 'esbuild';
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
const out = await build({ entryPoints: ['src/studio.js'], bundle: true, minify: true, format: 'iife', write: false, target: ['chrome90'], legalComments: 'none' });
const js = out.outputFiles[0].text.replace(/<\/script/gi, '<\\/script');
const page = readFileSync('template.html', 'utf8').replace('/*STUDIO*/', () => js);
mkdirSync('dist', { recursive: true });
writeFileSync('dist/studio.html', page);
// The copy the apps ship (assets/ is an asset dir of both apps).
mkdirSync('../assets/studio', { recursive: true });
writeFileSync('../assets/studio/studio.html', page);
const three = JSON.parse(readFileSync('node_modules/three/package.json', 'utf8')).version;
console.log(`dist/studio.html ${(page.length / 1024).toFixed(0)} KB · three ${three}`);
