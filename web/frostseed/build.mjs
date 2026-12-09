// Builds web/frostseed/index.html: the shell with every module inlined as one script.
// usage: node build.mjs [--min]   (--min minifies with esbuild when it is available)
import { readFileSync, writeFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const ORDER = ['util', 'texgen', 'level', 'meshgen', 'content', 'models', 'gfx', 'audio', 'input', 'fx', 'ai', 'game', 'scene', 'hud', 'main'];
let js = ORDER.map(n => `// ==== ${n}.js ====\n` + readFileSync(join(here, 'src', n + '.js'), 'utf8')).join('\n');
js = `'use strict';\n{\n${js}\n}`;

if (process.argv.includes('--min')) {
  try {
    js = execFileSync('npx', ['--yes', 'esbuild@0.24.0', '--minify', '--target=es2019', '--loader=js'], { input: js, maxBuffer: 1 << 26 }).toString();
  } catch (e) { console.warn('esbuild unavailable, writing unminified build'); }
}
if (js.includes('</script')) throw new Error('script text contains a closing script tag');
const shell = readFileSync(join(here, 'shell.html'), 'utf8');
const html = shell.replace('<!--SCRIPTS-->', () => `<script>\n${js}\n</script>`);
writeFileSync(join(here, 'index.html'), html);
console.log(`index.html: ${(html.length / 1024).toFixed(1)} KB (script ${(js.length / 1024).toFixed(1)} KB)`);
