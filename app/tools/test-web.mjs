// Runs the app's Suggest page on sample photos in headless Edge, the same engine family as the phone's WebView.
//   node tools/test-web.mjs <folder with node_modules: onnxruntime-node, @napi-rs/canvas> <temp folder>
import { createRequire } from 'node:module';
import { readFileSync, writeFileSync, readdirSync } from 'node:fs';
import { resolve, join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { execFileSync } from 'node:child_process';

const need = createRequire(resolve(process.argv[2], 'x.js'));
const ort = need('onnxruntime-node');
const { createCanvas, loadImage } = need('@napi-rs/canvas');
const tmp = resolve(process.argv[3]);
const session = await ort.InferenceSession.create('assets/cnn-taps.onnx');
const bundle = readFileSync('assets/suggest.js', 'utf8');
let bad = 0;

for (const f of readdirSync('../comparison/photos').sort()) {
  const img = await loadImage(readFileSync(`../comparison/photos/${f}`));
  // The phone hands over a 480x640 picture (3:4); cut the middle of the photo to that shape.
  const [W, H] = img.width > img.height ? [640, 480] : [480, 640];
  const s = Math.max(W / img.width, H / img.height);
  const frame = createCanvas(W, H);
  frame.getContext('2d').drawImage(img, (W - img.width * s) / 2, (H - img.height * s) / 2, img.width * s, img.height * s);

  // Same sums as Suggest.java: short side 256, sides rounded to 32.
  const round32 = (v) => Math.max(32, Math.round(v / 32) * 32);
  const nw = round32((W * 256) / Math.min(W, H)), nh = round32((H * 256) / Math.min(W, H));
  const small = createCanvas(nw, nh).getContext('2d');
  small.drawImage(frame, 0, 0, nw, nh);
  const px = small.getImageData(0, 0, nw, nh).data;
  const input = new Float32Array(3 * nw * nh);
  const mean = [0.485, 0.456, 0.406], std = [0.229, 0.224, 0.225];
  for (let i = 0; i < nw * nh; i++) for (let c = 0; c < 3; c++) input[c * nw * nh + i] = (px[i * 4 + c] / 255 - mean[c]) / std[c];
  const out = await session.run({ input: new ort.Tensor('float32', input, [1, 3, nh, nw]) });
  const taps = ['365', '426', '624'].map((n) => [Buffer.from(out[n].data.buffer, out[n].data.byteOffset, out[n].data.byteLength).toString('base64'), ...out[n].dims.slice(1)]);

  const jpeg = (await frame.encode('jpeg', 92)).toString('base64');
  const page = join(tmp, 'page.html');
  writeFileSync(page, `<meta charset="utf-8"><pre id="r">waiting</pre><script>
    const show = (s) => (document.getElementById('r').textContent = s);
    window.app = { done: (s) => show('DONE ' + s), fail: (s) => show('FAIL ' + s) };</script>
    <script>${bundle.replace(/<\/script/g, '<\\/script')}</script>
    <script>suggest(${JSON.stringify(jpeg)}, ${JSON.stringify(taps)}, ${nw}, ${nh}, 1)</script>`);
  const dom = execFileSync('C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
    ['--headless=new', '--disable-gpu', `--user-data-dir=${join(tmp, 'edge')}`, '--virtual-time-budget=60000', '--dump-dom', pathToFileURL(page).href],
    { encoding: 'utf8', maxBuffer: 1 << 26, stdio: ['ignore', 'pipe', 'ignore'] });
  const line = dom.match(/<pre id="r">([\s\S]*?)<\/pre>/)[1];
  if (!line.startsWith('DONE')) bad++;
  console.log(f, line);
}
if (bad) throw new Error(bad + ' photos failed');
