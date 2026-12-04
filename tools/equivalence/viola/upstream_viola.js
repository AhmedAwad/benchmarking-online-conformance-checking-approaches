// Upstream side for VIOLA: drives the ORIGINAL E-GSM engine (SMARTifact /
// PASO, bitbucket.org/polimiisgroup/egsmengine, modules/GSMManager.js) in
// process, as Server.py does over HTTP, and scores with validator.py's logic.
//
// Per case (Server.py: groupby Case_ID): GSMManager.reset(), start(siena.xml,
// infoModel.xsd); per event (one window): updateInfoModel2('SensorData', ts,
// message) with message = every feature 0 except f_<activity> = 1 (models
// from build_models.py). Stage-open notifications (FeedbackHandler) are
// captured synchronously instead of over HTTP and fed to validator.py's
// counting: an activity counts once per label when its `<a>_run` stage opens
// and matches the label, with the compliance last notified for stage <a>.
// Cases are independent engine runs, so cases are replayed one after the
// other and per-event results written back in stream order.
//
// LogManager / CommunicationManager / FeedbackHandler are stubbed (file
// logging, DDS, HTTP), and snapshot writes (saveState) are disabled; none of
// them influence the engine state.
//
// Usage: node upstream_viola.js <egsmengine dir> <equivalence dir>
'use strict';
const path = require('path');
const fs = require('fs');
const Module = require('module');

const engineDir = path.resolve(process.argv[2]);
const eqDir = path.resolve(process.argv[3]);

const notes = [];
const noop = () => {};
const logStub = new Proxy({ debugLog: [] }, { get: (t, k) => (k in t ? t[k] : noop) });
function stub(rel, exportsObj) {
  const file = path.join(engineDir, 'modules', rel);
  const m = new Module(file);
  m.filename = file;
  m.loaded = true;
  m.exports = exportsObj;
  require.cache[file] = m;
}
stub('LogManager.js', logStub);
stub('CommunicationManager.js', { init: noop });
stub('FeedbackHandler.js', {
  notifyStageOpen: (stage, compliance) => notes.push([stage, compliance]),
  notifyStageClosed: noop,
  resetNonce: noop,
});
const realWriteFile = fs.writeFile;
fs.writeFile = (p, d, cb) => { if (typeof cb === 'function') cb(null); };
const realMkdir = fs.mkdirSync;
fs.mkdirSync = (p, o) => { try { return realMkdir(p, o); } catch (e) { if (e.code !== 'EEXIST') throw e; } };
fs.mkdirSync(path.join(process.cwd(), 'snapshot'), { recursive: true });

const GSM = require(path.join(engineDir, 'modules', 'GSMManager.js'));

for (const name of fs.readdirSync(eqDir).sort()) {
  const d = path.join(eqDir, name);
  if (!fs.statSync(d).isDirectory() || !fs.existsSync(path.join(d, 'viola-siena.xml'))) continue;
  const features = fs.readFileSync(path.join(d, 'viola-features.txt'), 'utf8').split(/\r?\n/).filter(Boolean);
  const events = fs.readFileSync(path.join(d, 'events.tsv'), 'utf8').split(/\r?\n/).filter(Boolean)
    .map((l, i) => { const p = l.split('\t'); return { i, c: p[0], a: p[1].replace(/ /g, '_') }; });
  const byCase = new Map();
  for (const e of events) { if (!byCase.has(e.c)) byCase.set(e.c, []); byCase.get(e.c).push(e); }
  const out = new Array(events.length);
  const t0 = Date.now();
  for (const [, evs] of byCase) {
    GSM.reset();
    GSM.start(path.join(d, 'viola-siena.xml'), path.join(d, 'viola-infoModel.xsd'));
    // validator.py per-case state
    const actConf = {};
    let label = '', activity = '', ot = 0, oo = 0;
    for (const e of evs) {
      notes.length = 0;
      const msg = {};
      for (const f of features) msg[f] = 0;
      msg['f_' + e.a] = 1;
      GSM.updateInfoModel2('SensorData', Date.now(), msg);
      // event row (Label = activity), then the notification rows
      if (e.a !== label && e.a !== '') { label = e.a; activity = ''; }
      for (const [rec, conf] of notes) {
        if (rec !== activity + '_run' && rec.slice(-3) === 'run') {
          if (rec.slice(0, -4) === label) {
            activity = rec.slice(0, -4);
            if (actConf[activity] === 'onTime') ot++; else oo++;
          }
        }
        if (rec.slice(-3) !== 'run' && rec !== '' && rec !== 'Process') actConf[rec] = conf;
      }
      const score = ot + oo === 0 ? 'NaN' : String(ot / (ot + oo));
      out[e.i] = e.i + '\t' + oo + '\t' + score + '\tfalse\t' + notes.map(n => n[0] + ':' + n[1]).join(' ');
    }
  }
  fs.writeFileSync(path.join(d, 'up-VIOLA.tsv'), out.join('\n') + '\n');
  console.log('upstream VIOLA: ' + name + ' ' + events.length + ' events, ' + (Date.now() - t0) + ' ms');
}
