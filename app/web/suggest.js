// The crop scorer (smartcrop.js, MIT) run as it is. The app runs the AI file and hands the three results here.
import smartcrop from 'sc/smartcrop';
import { LEARNED_CNN_PACKED } from 'sc/learned-cnn-weights';
import { decodeF16 } from 'sc/learned';
import { boxes, pickTwo } from './pick.js';

const floats = (b64) => {
  const s = atob(b64);
  const b = new Uint8Array(s.length);
  for (let i = 0; i < s.length; i++) b[i] = s.charCodeAt(i);
  return new Float32Array(b.buffer);
};

// resampleInto and the projection are copied from plugins/onnx/cnn.ts (that file only runs on a PC).
function resampleInto(src, c, sw, sh, dst, dw, dh, C, co) {
  const sx = sw / dw, sy = sh / dh;
  for (let y = 0; y < dh; y++) {
    const fy = Math.max(0, (y + 0.5) * sy - 0.5);
    const y0 = Math.min(sh - 1, Math.floor(fy)), y1 = Math.min(sh - 1, y0 + 1), wy = fy - y0;
    for (let x = 0; x < dw; x++) {
      const fx = Math.max(0, (x + 0.5) * sx - 0.5);
      const x0 = Math.min(sw - 1, Math.floor(fx)), x1 = Math.min(sw - 1, x0 + 1), wx = fx - x0;
      const o = (y * dw + x) * C + co;
      for (let k = 0; k < c; k++) {
        const b = k * sw * sh;
        dst[o + k] = (src[b + y0 * sw + x0] * (1 - wx) + src[b + y0 * sw + x1] * wx) * (1 - wy) +
          (src[b + y1 * sw + x0] * (1 - wx) + src[b + y1 * sw + x1] * wx) * wy;
      }
    }
  }
}

// taps: [[base64 floats, channels, height, width] x3]; W x H is the size the AI file saw.
function featureMap(taps, W, H) {
  const gw = W / 16, gh = H / 16, R = 448;
  const raw = new Float32Array(gw * gh * R);
  let co = 0;
  for (const [b64, c, h, w] of taps) {
    resampleInto(floats(b64), c, w, h, raw, gw, gh, R, co);
    co += c;
  }
  if (co !== R) throw new Error('unexpected AI file output');
  const p = LEARNED_CNN_PACKED, all = decodeF16(p.projection), C = p.channels;
  const data = new Float32Array(gw * gh * C);
  for (let i = 0; i < gw * gh; i++)
    for (let k = 0; k < R; k++) {
      const v = raw[i * R + k] - all[k];
      if (v === 0) continue;
      for (let c = 0; c < C; c++) data[i * C + c] += v * all[R + k * C + c];
    }
  return { width: gw, height: gh, channels: C, data };
}

window.suggest = async (jpeg, taps, netW, netH, zoom) => {
  try {
    const img = new Image();
    img.src = 'data:image/jpeg;base64,' + jpeg;
    await img.decode();
    const W = img.width, H = img.height;
    const result = await smartcrop.crop(img, {
      scorer: 'learned', candidates: boxes(W, H, zoom),
      featureMap: featureMap(taps, netW, netH), cnnModel: LEARNED_CNN_PACKED,
    });
    app.done(JSON.stringify(pickTwo(result.crops, W, H, zoom)));
  } catch (e) {
    app.fail(String((e && e.stack) || e));
  }
};
