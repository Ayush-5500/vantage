// Makes assets/suggest.js and assets/cnn-taps.onnx. Run again only if the crop code or web/ changes:
//   node tools/make-assets.mjs <folder that has node_modules with esbuild>
import { createRequire } from 'node:module';
import { readFileSync, writeFileSync, copyFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { createHash } from 'node:crypto';
import { pickTwo, boxes, isSoft } from '../web/pick.js';
import assert from 'node:assert';

const esbuild = createRequire(resolve(process.argv[2], 'x.js'))('esbuild');
const model = '../model/smartcrop.js-source';

// Checks first.
assert(!isSoft(1) && !isSoft(3) && !isSoft(3.5) && isSoft(2) && isSoft(6) && !isSoft(0.6));
const all = boxes(480, 640, 1);
assert(all.every((b) => b.x >= 0 && b.y >= 0 && b.x + b.width <= 480.01 && b.y + b.height <= 640.01));
assert(all.some((b) => Math.abs(480 / b.width - 3) < 0.01), '3x is offered from 1x');
const two = pickTwo(all.map((b, i) => ({ ...b, score: { total: i === 0 ? 9 : i === all.length - 1 ? 8 : 0 } })), 480, 640, 1);
assert(two.length === 2 && two[0].cx < 0.5 && two[1].cx > 0.5);

await esbuild.build({
  entryPoints: ['web/suggest.js'], bundle: true, format: 'iife', minify: true, target: 'es2020', charset: 'utf8',
  outfile: 'assets/suggest.js', alias: { sc: resolve(model, 'src') },
});

const bytes = readFileSync('../model/cnn.onnx');
assert.equal(createHash('sha256').update(bytes).digest('hex'), '454e6f46e8273a5fe7b78d3b339f6c3f7e006a301b9d2837bc1098cd6f3c6086');
const { patchOnnx } = await import('../../model/smartcrop.js-source/plugins/onnx/onnx-patch.ts');
writeFileSync('assets/cnn-taps.onnx', patchOnnx(new Uint8Array(bytes), ['365', '426', '624']));

copyFileSync(join(model, 'LICENSE'), 'assets/LICENSE-smartcrop.txt');
console.log('assets made');
