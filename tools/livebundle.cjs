// Builds the script injected into the in-app browser's page for live word selection: the pure rules (www/js/engine/livesel.js, `export`
// removed) followed by the page-side code (tools/swift/livepage.js), in one function so nothing leaks into the page's own scripts.
// tools/patch_ios.py does the same join in Python; tests/livesel.test.mjs checks the two agree.
const fs = require('fs'), path = require('path');
const root = path.resolve(__dirname, '..');
function bundle() {
  const rules = fs.readFileSync(path.join(root, 'www/js/engine/livesel.js'), 'utf8').replace(/^export /gm, '');
  const page = fs.readFileSync(path.join(root, 'tools/swift/livepage.js'), 'utf8');
  return `(function(){\n"use strict";\nif (window.__trLive) return;\n${rules}\n${page}\n})();\n`;
}
module.exports = { bundle };
if (require.main === module) process.stdout.write(bundle());
