// node tools/test-shader.mjs  — compiles the filter shader from Gl.java in headless Edge (WebGL 1 = the same language as the phone's).
import { readFileSync, writeFileSync, mkdtempSync, rmSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const java = readFileSync(new URL('../src/app/vantage/Gl.java', import.meta.url), 'utf8');
const literal = name => (0, eval)(java.match(new RegExp(`String ${name} =([\\s\\S]*?");\\r?\\n`))[1]);
const page = `<pre id="out"></pre><script>
const vertex = ${JSON.stringify(literal('VERTEX'))}, fragment = ${JSON.stringify(literal('FRAGMENT').replace('SAMPLER', 'sampler2D'))};
const gl = document.createElement('canvas').getContext('webgl'), p = gl.createProgram(), log = [];
for (const [kind, text] of [[gl.VERTEX_SHADER, vertex], [gl.FRAGMENT_SHADER, fragment]]) {
  const s = gl.createShader(kind); gl.shaderSource(s, text); gl.compileShader(s);
  if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) log.push(gl.getShaderInfoLog(s));
  gl.attachShader(p, s);
}
gl.linkProgram(p);
if (!gl.getProgramParameter(p, gl.LINK_STATUS)) log.push(gl.getProgramInfoLog(p));
document.getElementById('out').textContent = 'RESULT ' + (log.length ? log.join(' | ') : 'OK') + ' END';
</script>`;
const dir = mkdtempSync(join(tmpdir(), 'shader-'));
writeFileSync(join(dir, 'page.html'), page);
const dom = execFileSync('C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
    ['--headless=new', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', `--user-data-dir=${join(dir, 'profile')}`, '--dump-dom', join(dir, 'page.html')],
    { encoding: 'utf8' });
try { rmSync(dir, { recursive: true, force: true }); } catch {}
const result = dom.match(/RESULT ([\s\S]*?) END/)?.[1] ?? 'no result from the browser';
console.log('shader:', result);
process.exit(result === 'OK' ? 0 : 1);
