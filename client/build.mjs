// esbuild で src/main.jsx を dist/ にまとめる。npm install 済みなら普通に、無い環境では NODE_PATH を見る。
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
const here = path.dirname(fileURLToPath(import.meta.url));
const req = createRequire(import.meta.url);
function load(name) {
  const tries = [() => req(name), ...(process.env.NODE_PATH || '').split(path.delimiter).filter(Boolean).map(p => () => createRequire(path.join(p, 'x.js'))(name))];
  for (const t of tries) { try { return t(); } catch { /* next */ } }
  throw new Error(name + ' が見つかりません。client/ で npm install してください。');
}
const esbuild = load('esbuild');
const watch = process.argv.includes('--watch');
const out = path.join(here, 'dist');
fs.rmSync(out, { recursive: true, force: true });
fs.mkdirSync(out, { recursive: true });
const nodePaths = (process.env.NODE_PATH || '').split(path.delimiter).filter(Boolean);
const opts = {
  entryPoints: [path.join(here, 'src/main.jsx')], bundle: true, minify: true, sourcemap: false, format: 'iife', target: ['es2020'],
  outfile: path.join(out, 'app.js'), loader: { '.jsx': 'jsx' }, jsx: 'automatic', nodePaths, logLevel: 'info',
  define: { 'process.env.NODE_ENV': '"production"' },
};
if (watch) { const ctx = await esbuild.context(opts); await ctx.watch(); }
else await esbuild.build(opts);
fs.copyFileSync(path.join(here, 'src/style.css'), path.join(out, 'app.css'));
fs.copyFileSync(path.join(here, 'src/index.html'), path.join(out, 'index.html'));
fs.copyFileSync(path.join(here, 'src/config.js'), path.join(out, 'config.js'));
fs.copyFileSync(path.join(here, 'src/notice.js'), path.join(out, 'notice.js'));   // 管理人からの全体通知(React画面とは独立)
fs.copyFileSync(path.join(here, 'src/docs-link.js'), path.join(out, 'docs-link.js'));   // 視聴者ページドキュメントへの入口(React画面とは独立)
console.log('dist/ に出力しました');
