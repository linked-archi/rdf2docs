#!/usr/bin/env bash
# Builds la-gram's renderer for rdf2docs into src/main/resources/lagram/: renderer.ts and layers.ts bundled with the
# kernel and @linked.archi/la-gram-canvas, Oxigraph's WebAssembly, the kernel's bundled assets, and the licences of
# everything bundled. The jar serves them to headless Chrome while it draws a site's views (LaGramRenderer.kt).
#
# Usage: scripts/la-gram-renderer/build.sh [la-gram-canvas]
#   la-gram-canvas: the package's version on npm, or a packed .tgz of it (la-gram's `npm run build:canvas`, then
#   `npm pack ./dist/canvas`). Default: the version in versions.txt. The kernel is the version package.json pins,
#   which is the one the canvas names as its peer. Needs Node 22 or later.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
out=$(cd "$here/../.." && pwd)/src/main/resources/lagram
canvas=${1:-$(sed -n 's/^la-gram-canvas=//p' "$here/versions.txt")}
case "$canvas" in *.tgz) canvas=$(cd "$(dirname "$canvas")" && pwd)/$(basename "$canvas") ;; *) canvas="@linked.archi/la-gram-canvas@$canvas" ;; esac

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$here/package.json" "$here/package-lock.json" "$here"/*.ts "$work/"
cd "$work"
npm ci --no-audit --no-fund --loglevel=error
npm install --no-save --no-audit --no-fund --loglevel=error "$canvas"

rm -rf "$out"
mkdir -p "$out"
./node_modules/.bin/esbuild renderer.ts --bundle --format=esm --platform=browser --target=es2022 \
  --outfile="$out/renderer.js" --metafile=meta.json --legal-comments=none --log-level=warning
cp node_modules/oxigraph/web_bg.wasm "$here/index.html" "$out/"
cp -R node_modules/@linked.archi/kernel/assets "$out/assets"

# The licence of every package the bundle holds, read from what esbuild bundled; and the canvas' own list of the
# packages inside it, which arrive bundled already.
node --input-type=module - "$out" <<'EOF'
import { readFileSync, readdirSync, writeFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';
const out = process.argv[2];
const meta = JSON.parse(readFileSync('meta.json', 'utf8'));
const packages = new Set();
for (const input of Object.keys(meta.inputs)) {
  const m = /^node_modules\/((?:@[^/]+\/)?[^/]+)\//.exec(input);
  if (m) packages.add(m[1]);
}
packages.add('oxigraph');
const parts = ['Licences of the packages bundled in renderer.js and web_bg.wasm, as each ships them.\n'];
const versions = [];
for (const name of [...packages].sort()) {
  const dir = join('node_modules', name);
  const pkg = JSON.parse(readFileSync(join(dir, 'package.json'), 'utf8'));
  versions.push(`${name}=${pkg.version}`);
  parts.push(`\n${'='.repeat(78)}\n${name} ${pkg.version} (${typeof pkg.license === 'string' ? pkg.license : 'see its package'})\n${'='.repeat(78)}\n`);
  for (const file of readdirSync(dir).filter((f) => /^(licen[cs]e|notice|copying)/i.test(f)).sort()) {
    parts.push(`\n--- ${file}\n\n${readFileSync(join(dir, file), 'utf8').trim()}\n`);
  }
}
const inside = join('node_modules', '@linked.archi/la-gram-canvas', 'third-party-licences.txt');
if (existsSync(inside)) parts.push(`\n${'='.repeat(78)}\nInside @linked.archi/la-gram-canvas\n${'='.repeat(78)}\n\n${readFileSync(inside, 'utf8').trim()}\n`);
writeFileSync(join(out, 'THIRD-PARTY.txt'), parts.join(''));
writeFileSync(join(out, 'VERSIONS'), `${versions.join('\n')}\n`);
EOF
echo "Built $out: $(cat "$out/VERSIONS" | tr '\n' ' ')"
