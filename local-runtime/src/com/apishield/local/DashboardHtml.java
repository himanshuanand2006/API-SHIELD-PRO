package com.apishield.local;

public final class DashboardHtml {

    private DashboardHtml() {}

    public static String html(String demoApiKey) {
        String prefix = demoApiKey == null ? "" : demoApiKey.substring(0, Math.min(14, demoApiKey.length()));
        return html(demoApiKey, prefix);
    }

    public static String html(String demoApiKey, String demoKeyPrefix) {
        return """
<!doctype html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>API Shield Pro — Live Gateway Console</title>
  <style>
    * { box-sizing: border-box; font-family: "Segoe UI", Arial, sans-serif; }
    body { margin: 0; background: #f8fafc; color: #0f172a; display: flex; min-height: 100vh; }
    aside { width: 250px; background: #0f172a; color: #f8fafc; padding: 20px; display: flex; flex-direction: column; }
    aside h1 { margin: 0; font-size: 18px; }
    aside p { margin: 4px 0 22px 0; font-size: 12px; color: #94a3b8; }
    .nav-btn { width: 100%; text-align: left; padding: 10px 12px; border: none; border-radius: 6px;
               background: transparent; color: #cbd5e1; font-size: 14px; font-weight: 600; cursor: pointer; margin-bottom: 6px; }
    .nav-btn.active { background: #1e3a8a; color: #ffffff; }
    .nav-btn:hover:not(.active) { background: #1e293b; }
    main { flex: 1; padding: 24px 32px; max-width: 1180px; }
    .grid-4 { display: grid; grid-template-columns: repeat(4, minmax(160px, 1fr)); gap: 16px; margin-bottom: 20px; }
    .card { background: #ffffff; border: 1px solid #e2e8f0; border-radius: 8px; padding: 16px; margin-bottom: 18px; }
    .kpi-lbl { font-size: 11px; text-transform: uppercase; color: #64748b; font-weight: 700; letter-spacing: 0.4px; }
    .kpi-val { font-size: 28px; font-weight: 800; margin-top: 8px; color: #1b365d; }
    .kpi-val.red { color: #b91c1c; }
    .kpi-val.green { color: #15803d; }
    table { width: 100%; border-collapse: collapse; font-size: 13px; }
    th { background: #f1f5f9; text-align: left; padding: 9px 10px; border-bottom: 1px solid #cbd5e1; color: #334155; }
    td { padding: 8px 10px; border-bottom: 1px solid #f1f5f9; }
    .mono { font-family: Consolas, monospace; font-size: 12px; }
    .btn { padding: 8px 14px; border: none; border-radius: 6px; font-size: 13px; font-weight: 600; cursor: pointer; }
    .btn-primary { background: #1b365d; color: #fff; }
    .btn-danger { background: #b91c1c; color: #fff; }
    .btn-warn { background: #b45309; color: #fff; }
    .btn-outline { background: #fff; border: 1px solid #cbd5e1; color: #0f172a; }
    .row { display: flex; gap: 10px; flex-wrap: wrap; align-items: end; }
    input, select { padding: 8px 10px; border: 1px solid #cbd5e1; border-radius: 6px; font-size: 13px; }
    .badge-ok { color: #15803d; font-weight: 700; }
    .badge-bad { color: #b91c1c; font-weight: 700; }
    .sim-bar { background: #eef4fa; border: 1px solid #bfdbfe; border-radius: 8px; padding: 14px 16px; margin-bottom: 18px; }
    .msg-err { margin-top: 10px; padding: 8px 12px; border-radius: 6px; background: #fef2f2; border: 1px solid #fecaca; color: #991b1b; font-size: 12px; }
    .msg-ok { margin-top: 10px; padding: 8px 12px; border-radius: 6px; background: #ecfdf5; border: 1px solid #a7f3d0; color: #065f46; font-size: 12px; }
    .hidden { display: none; }
    pre { background: #0f172a; color: #e2e8f0; padding: 10px 12px; border-radius: 6px; font-size: 12px; overflow-x: auto; }
  </style>
</head>
<body>
  <aside>
    <h1>API Shield Pro</h1>
    <p>Live Local Gateway Runtime</p>
    <button class="nav-btn active" onclick="showTab('overview', this)">Traffic Overview</button>
    <button class="nav-btn" onclick="showTab('policies', this)">Rate-Limit Policies</button>
    <button class="nav-btn" onclick="showTab('keys', this)">API Keys</button>
    <button class="nav-btn" onclick="showTab('ip', this)">IP Allow / Block Rules</button>
    <button class="nav-btn" onclick="showTab('logs', this)">Security Audit Logs</button>
    <div style="margin-top:auto;font-size:11px;color:#94a3b8;border-top:1px solid #1e293b;padding-top:12px;">
      Demo Key Prefix:<br><span class="mono" style="color:#e2e8f0;word-break:break-all;">__DEMO_PREFIX__...</span>
    </div>
  </aside>

  <main>
    <div class="sim-bar">
      <div style="font-weight:700;color:#1b365d;margin-bottom:8px;">Live Gateway Traffic Tester (Calls /api/products, /api/orders &amp; /api/payments through full filter chain)</div>
      <div class="row" style="margin-bottom:10px;">
        <select id="simPath">
          <option value="/api/products">GET /api/products</option>
          <option value="/api/orders">GET /api/orders</option>
          <option value="/api/payments">GET /api/payments</option>
        </select>
        <input id="testerKey" type="password" placeholder="X-API-Key (pre-loaded or paste issued key)" style="min-width:260px;" />
        <input id="testerIp" type="text" value="10.10.0.5" placeholder="Client IP (X-Forwarded-For)" style="width:165px;" />
        <button class="btn btn-outline" onclick="useDemoKey()">Use Demo Key</button>
      </div>
      <div class="row">
        <button class="btn btn-primary" onclick="sendNormal()">Send Request</button>
        <button class="btn btn-outline" onclick="sendInvalidKey()">Test Invalid Key (401)</button>
        <button class="btn btn-warn" onclick="sendBurst()">Simulate 15-Req Burst (Triggers 429)</button>
        <button class="btn btn-danger" onclick="sendBruteForce()">Simulate Invalid Key Flood (401 + Auto-Ban 403)</button>
        <button class="btn btn-outline" onclick="resetDemo()">Reset Demo State</button>
        <button class="btn btn-outline" onclick="refreshAll()">Refresh Telemetry</button>
      </div>
      <pre id="simOut" class="hidden" style="margin-top:10px;"></pre>
    </div>

    <section id="tab-overview">
      <div class="grid-4">
        <div class="card"><div class="kpi-lbl">Total Requests</div><div id="kpiTotal" class="kpi-val">0</div></div>
        <div class="card"><div class="kpi-lbl">Allowed Proxied</div><div id="kpiAllowed" class="kpi-val green">0</div></div>
        <div class="card"><div class="kpi-lbl">Blocked (401/403/429)</div><div id="kpiBlocked" class="kpi-val red">0</div></div>
        <div class="card"><div class="kpi-lbl">Active API Keys</div><div id="kpiKeys" class="kpi-val">0</div></div>
      </div>
      <div class="card">
        <h3 style="margin:0 0 12px 0;">Recent Security Events</h3>
        <table>
          <thead><tr><th>Time</th><th>Client IP</th><th>Request</th><th>Event Type</th><th>Rule</th><th>Status</th></tr></thead>
          <tbody id="overviewEvents"></tbody>
        </table>
      </div>
    </section>

    <section id="tab-policies" class="hidden">
      <div class="card">
        <h3 style="margin:0 0 12px 0;">Create Rate-Limit Policy</h3>
        <div class="row">
          <input id="pName" placeholder="Policy name (e.g. strict-pay)" />
          <select id="pAlgo"><option value="TOKEN_BUCKET">TOKEN_BUCKET</option><option value="SLIDING_WINDOW">SLIDING_WINDOW</option></select>
          <input id="pMax" type="number" min="1" value="10" style="width:90px" title="Max Requests" />
          <input id="pWin" type="number" min="1" value="60" style="width:90px" title="Window Seconds" />
          <input id="pBurst" type="number" min="1" value="10" style="width:90px" title="Burst Capacity" />
          <input id="pRefill" type="number" min="0.1" step="0.1" value="2" style="width:90px" title="Refill/sec" />
          <button class="btn btn-primary" onclick="createPolicy()">Save Policy</button>
        </div>
        <div id="policyFeedback" class="hidden"></div>
      </div>
      <div class="card">
        <h3 style="margin:0 0 12px 0;">Configured Policies</h3>
        <table>
          <thead><tr><th>Name</th><th>Algorithm</th><th>Max / Window</th><th>Burst / Refill</th><th>Status</th></tr></thead>
          <tbody id="policiesBody"></tbody>
        </table>
      </div>
    </section>

    <section id="tab-keys" class="hidden">
      <div class="card">
        <h3 style="margin:0 0 12px 0;">Issue New API Key</h3>
        <div class="row">
          <input id="kClient" placeholder="Client name (e.g. Web Storefront)" style="min-width:220px;" />
          <select id="kPolicy"></select>
          <button class="btn btn-primary" onclick="issueKey()">+ Issue Key</button>
        </div>
        <div id="keyFeedback" class="hidden"></div>
        <div id="newKeyWrap" class="hidden" style="margin-top:10px;">
          <pre id="newKeyBox"></pre>
          <button class="btn btn-outline" onclick="loadNewKeyIntoTester()">Use Issued Key in Traffic Tester</button>
        </div>
      </div>
      <div class="card">
        <h3 style="margin:0 0 12px 0;">Registered API Keys (SHA-256 Hashed)</h3>
        <table>
          <thead><tr><th>Client</th><th>Prefix</th><th>Policy</th><th>Status</th><th>Action</th></tr></thead>
          <tbody id="keysBody"></tbody>
        </table>
      </div>
    </section>

    <section id="tab-ip" class="hidden">
      <div class="card">
        <h3 style="margin:0 0 12px 0;">Add IP / CIDR Rule</h3>
        <div class="row">
          <input id="ipPattern" placeholder="IP or CIDR (e.g. 203.0.113.0/24)" />
          <select id="ipType"><option value="BLOCK">BLOCK</option><option value="ALLOW">ALLOW</option></select>
          <input id="ipReason" placeholder="Reason" style="min-width:220px;" />
          <button class="btn btn-primary" onclick="addIpRule()">Add Rule</button>
        </div>
        <div id="ipFeedback" class="hidden"></div>
      </div>
      <div class="card">
        <h3 style="margin:0 0 12px 0;">Active IP Rules</h3>
        <table>
          <thead><tr><th>IP / CIDR</th><th>Type</th><th>Reason</th><th>Action</th></tr></thead>
          <tbody id="ipBody"></tbody>
        </table>
      </div>
    </section>

    <section id="tab-logs" class="hidden">
      <div class="card">
        <h3 style="margin:0 0 12px 0;">Full Request &amp; Security Audit Log</h3>
        <table>
          <thead><tr><th>Time</th><th>Client IP</th><th>Request</th><th>Decision</th><th>Latency (ms)</th><th>Status</th></tr></thead>
          <tbody id="logsBody"></tbody>
        </table>
      </div>
    </section>
  </main>

<script>
const DEMO_KEY = "__DEMO_KEY_JS__";
let lastIssuedKey = '';
document.getElementById('testerKey').value = DEMO_KEY;

function escHtml(v) {
  return String(v ?? '').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');
}
function showMsg(id, ok, text) {
  const el = document.getElementById(id);
  el.className = ok ? 'msg-ok' : 'msg-err';
  el.textContent = text;
}
function showTab(name, btn) {
  ['overview','policies','keys','ip','logs'].forEach(t => document.getElementById('tab-'+t).classList.add('hidden'));
  document.getElementById('tab-'+name).classList.remove('hidden');
  document.querySelectorAll('.nav-btn').forEach(b => b.classList.remove('active'));
  btn.classList.add('active');
}
function useDemoKey() {
  document.getElementById('testerKey').value = DEMO_KEY;
  showSim('Traffic Tester key reset to startup demo key (masked).');
}
function loadNewKeyIntoTester() {
  if (!lastIssuedKey) return;
  document.getElementById('testerKey').value = lastIssuedKey;
  showSim('Loaded newly issued API key into Traffic Tester. Switch to Traffic Overview or click Send Request.');
}
async function parseError(res) {
  try {
    const j = await res.json();
    return j.error || ('Request failed with HTTP ' + res.status);
  } catch (_) {
    return 'Request failed with HTTP ' + res.status;
  }
}
async function refreshAll() {
  const [ov, pols, keys, ips] = await Promise.all([
    fetch('/api/v1/admin/overview').then(r=>r.json()),
    fetch('/api/v1/admin/policies').then(r=>r.json()),
    fetch('/api/v1/admin/keys').then(r=>r.json()),
    fetch('/api/v1/admin/ip-rules').then(r=>r.json())
  ]);
  document.getElementById('kpiTotal').textContent = ov.totalRequests;
  document.getElementById('kpiAllowed').textContent = ov.allowedRequests;
  document.getElementById('kpiBlocked').textContent = ov.blockedRequests;
  document.getElementById('kpiKeys').textContent = ov.activeApiKeys;

  document.getElementById('overviewEvents').innerHTML = ov.recentEvents.slice(0,12).map(e =>
    `<tr><td class="mono">${escHtml(e.detectedAt)}</td><td class="mono">${escHtml(e.clientIp)}</td><td class="mono">${escHtml(e.httpMethod)} ${escHtml(e.requestPath)}</td><td class="badge-bad">${escHtml(e.eventType)}</td><td>${escHtml(e.ruleTriggered)}</td><td><b>${e.statusCode}</b></td></tr>`
  ).join('') || '<tr><td colspan="6">No blocked events yet.</td></tr>';

  document.getElementById('policiesBody').innerHTML = pols.map(p =>
    `<tr><td><b>${escHtml(p.policyName)}</b></td><td>${escHtml(p.algorithm)}</td><td>${p.maxRequests} / ${p.windowSeconds}s</td><td>${p.burstCapacity} / ${p.refillRate}/s</td><td class="badge-ok">ACTIVE</td></tr>`
  ).join('');

  const prevPolicy = document.getElementById('kPolicy').value;
  document.getElementById('kPolicy').innerHTML = pols.map(p => `<option value="${escHtml(p.policyId)}">${escHtml(p.policyName)} (${escHtml(p.algorithm)})</option>`).join('');
  if (prevPolicy) document.getElementById('kPolicy').value = prevPolicy;

  document.getElementById('keysBody').innerHTML = keys.map(k =>
    `<tr><td><b>${escHtml(k.clientName)}</b></td><td class="mono">${escHtml(k.keyPrefix)}...</td><td>${escHtml(k.policyName)}</td><td class="${k.status==='ACTIVE'?'badge-ok':'badge-bad'}">${escHtml(k.status)}</td><td>${k.status==='ACTIVE'?`<button class="btn btn-outline" onclick="revokeKey('${escHtml(k.keyId)}')">Revoke</button>`:'-'}</td></tr>`
  ).join('');

  document.getElementById('ipBody').innerHTML = ips.map(r =>
    `<tr><td class="mono">${escHtml(r.cidrOrIp)}</td><td class="${r.ruleType==='BLOCK'?'badge-bad':'badge-ok'}">${escHtml(r.ruleType)}</td><td>${escHtml(r.reason||'')}</td><td><button class="btn btn-outline" onclick="delIp('${escHtml(r.ruleId)}')">Delete</button></td></tr>`
  ).join('') || '<tr><td colspan="4">No static IP rules configured.</td></tr>';

  document.getElementById('logsBody').innerHTML = ov.recentLogs.slice(0,25).map(l =>
    `<tr><td class="mono">${escHtml(l.loggedAt)}</td><td class="mono">${escHtml(l.clientIp)}</td><td class="mono">${escHtml(l.httpMethod)} ${escHtml(l.requestPath)}</td><td class="${l.rateDecision==='ALLOW'?'badge-ok':'badge-bad'}">${escHtml(l.rateDecision)}</td><td>${l.latencyMs}</td><td><b>${l.statusCode}</b></td></tr>`
  ).join('') || '<tr><td colspan="6">No requests logged yet.</td></tr>';
}
async function createPolicy() {
  const policyName = document.getElementById('pName').value.trim();
  const maxRequests = Number(document.getElementById('pMax').value);
  const windowSeconds = Number(document.getElementById('pWin').value);
  const burstCapacity = Number(document.getElementById('pBurst').value);
  const refillRate = Number(document.getElementById('pRefill').value);
  if (!policyName) { showMsg('policyFeedback', false, 'Policy name is required.'); return; }
  if (!(maxRequests > 0 && windowSeconds > 0 && burstCapacity > 0 && refillRate > 0)) {
    showMsg('policyFeedback', false, 'All numeric thresholds must be positive.'); return;
  }
  const r = await fetch('/api/v1/admin/policies', {
    method:'POST', headers:{'Content-Type':'application/json'},
    body: JSON.stringify({
      policyName,
      algorithm: document.getElementById('pAlgo').value,
      maxRequests, windowSeconds, burstCapacity, refillRate
    })
  });
  if (!r.ok) { showMsg('policyFeedback', false, await parseError(r)); return; }
  document.getElementById('pName').value='';
  showMsg('policyFeedback', true, `Policy "${policyName}" created.`);
  await refreshAll();
}
async function issueKey() {
  const clientName = document.getElementById('kClient').value.trim();
  const policyId = document.getElementById('kPolicy').value;
  if (!clientName) { showMsg('keyFeedback', false, 'Client application name is required.'); return; }
  const r = await fetch('/api/v1/admin/keys', {
    method:'POST', headers:{'Content-Type':'application/json'},
    body: JSON.stringify({ clientName, policyId })
  });
  if (!r.ok) { showMsg('keyFeedback', false, await parseError(r)); return; }
  const res = await r.json();
  lastIssuedKey = res.rawApiKey;
  document.getElementById('kClient').value = '';
  document.getElementById('newKeyBox').textContent = 'New API Key (save once): ' + res.rawApiKey;
  document.getElementById('newKeyWrap').classList.remove('hidden');
  showMsg('keyFeedback', true, `Issued active API key for "${clientName}".`);
  await refreshAll();
}
async function revokeKey(id) {
  const r = await fetch('/api/v1/admin/keys/'+id, {method:'DELETE'});
  if (!r.ok) { showMsg('keyFeedback', false, await parseError(r)); return; }
  showMsg('keyFeedback', true, 'API key revoked.');
  await refreshAll();
}
async function addIpRule() {
  const cidrOrIp = document.getElementById('ipPattern').value.trim();
  if (!cidrOrIp) { showMsg('ipFeedback', false, 'IP address or CIDR range is required.'); return; }
  const r = await fetch('/api/v1/admin/ip-rules', {
    method:'POST', headers:{'Content-Type':'application/json'},
    body: JSON.stringify({ cidrOrIp, ruleType: document.getElementById('ipType').value, reason: document.getElementById('ipReason').value.trim() })
  });
  if (!r.ok) { showMsg('ipFeedback', false, await parseError(r)); return; }
  document.getElementById('ipPattern').value='';
  document.getElementById('ipReason').value='';
  showMsg('ipFeedback', true, `Added IP rule for ${cidrOrIp}.`);
  await refreshAll();
}
async function delIp(id) {
  const r = await fetch('/api/v1/admin/ip-rules/'+id, {method:'DELETE'});
  if (!r.ok) { showMsg('ipFeedback', false, await parseError(r)); return; }
  showMsg('ipFeedback', true, 'IP rule removed.');
  await refreshAll();
}
function getTesterHeaders(keyOverride) {
  const h = {};
  const k = keyOverride !== undefined ? keyOverride : document.getElementById('testerKey').value.trim();
  const ip = document.getElementById('testerIp').value.trim();
  if (k) h['X-API-Key'] = k;
  if (ip) h['X-Forwarded-For'] = ip;
  return h;
}
async function sendNormal() {
  const path = document.getElementById('simPath').value;
  showSim(`Sending GET ${path}...`);
  try {
    const r = await fetch(path, { headers: getTesterHeaders() });
    const txt = await r.text();
    showSim(`GET ${path} -> HTTP ${r.status} | X-RateLimit-Remaining: ${r.headers.get('X-RateLimit-Remaining') ?? '-'}\\n${txt}`);
    await refreshAll();
  } catch (e) { showSim('Error: ' + e.message); }
}
async function sendInvalidKey() {
  const path = document.getElementById('simPath').value;
  showSim(`Sending GET ${path} with invalid key...`);
  try {
    const r = await fetch(path, { headers: getTesterHeaders('invalid_probe_key') });
    const txt = await r.text();
    showSim(`GET ${path} (invalid key) -> HTTP ${r.status}\\n${txt}`);
    await refreshAll();
  } catch (e) { showSim('Error: ' + e.message); }
}
async function sendBurst() {
  const path = document.getElementById('simPath').value;
  showSim(`Sending 15 rapid requests to GET ${path}...`);
  try {
    const lines = [];
    for (let i=1; i<=15; i++) {
      const r = await fetch(path, { headers: getTesterHeaders() });
      lines.push(`Req #${i}: HTTP ${r.status} | Remaining=${r.headers.get('X-RateLimit-Remaining') ?? '-'} | Retry-After=${r.headers.get('Retry-After') || '-'}`);
    }
    showSim(lines.join('\\n'));
    await refreshAll();
  } catch (e) { showSim('Error: ' + e.message); }
}
async function sendBruteForce() {
  showSim('Sending 11 invalid API keys from 203.0.113.88...');
  try {
    const lines = [];
    for (let i=1; i<=11; i++) {
      const r = await fetch('/api/payments', { headers: { 'X-API-Key': 'bad_key_'+i, 'X-Forwarded-For': '203.0.113.88' } });
      lines.push(`Attempt #${i} (IP 203.0.113.88): HTTP ${r.status}`);
    }
    showSim(lines.join('\\n'));
    await refreshAll();
  } catch (e) { showSim('Error: ' + e.message); }
}
async function resetDemo() {
  try {
    await fetch('/api/v1/admin/reset-demo', { method: 'POST' });
    showSim('Demo bans, auth strikes, and rate-limit buckets reset.');
    await refreshAll();
  } catch (e) { showSim('Error: ' + e.message); }
}
function showSim(text) {
  const el = document.getElementById('simOut');
  el.textContent = text;
  el.classList.remove('hidden');
}
refreshAll();
setInterval(refreshAll, 5000);
</script>
</body>
</html>
"""
            .replace("__DEMO_PREFIX__", JsonMini.esc(demoKeyPrefix))
            .replace("__DEMO_KEY_JS__", JsonMini.esc(demoApiKey));
    }
}
