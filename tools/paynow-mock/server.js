'use strict';

/*
 * PayPulse — Paynow mock.
 *
 * A tiny, dependency-free Node.js service that speaks just enough of the Paynow
 * form-encoded protocol to exercise the PayPulse payment engine end to end
 * without a real Paynow merchant account:
 *
 *   POST /interface/initiatetransaction   Paynow "initiate transaction"
 *   GET  /poll/:token                     Paynow "poll URL" (server-side verify)
 *   GET  /browser/:token                  A human-friendly checkout page
 *   POST /mock/pay    { reference }       Simulate a successful payment + fire result callback
 *   POST /mock/fail   { reference }       Simulate a failed payment
 *   POST /mock/cancel { reference }       Simulate a cancelled payment
 *   GET  /mock/txns                       Dump all transactions (test assertions)
 *   GET  /mock/txn/:reference             Dump one transaction
 *   GET  /health                          Liveness probe
 *
 * The hash algorithm mirrors Paynow's real one and is identical to the backend
 * `PaynowHash`: the values of the ordered fields are concatenated, the
 * integration key is appended, and the whole string is SHA-512 hashed to
 * upper-case hex.
 */

const http = require('http');
const https = require('https');
const crypto = require('crypto');

const PORT = parseInt(process.env.PORT || '8090', 10);
const INTEGRATION_ID = process.env.PAYNOW_INTEGRATION_ID || 'mock-integration-id';
const INTEGRATION_KEY = process.env.PAYNOW_INTEGRATION_KEY || 'mock-integration-key';
// Base URL the backend should use to reach poll URLs (must be reachable from the backend).
const PUBLIC_URL = (process.env.PUBLIC_URL || `http://localhost:${PORT}`).replace(/\/+$/, '');
// Public browser URL sent to customer devices (falls back to PUBLIC_URL).
const BROWSER_PUBLIC_URL = (process.env.BROWSER_PUBLIC_URL || PUBLIC_URL).replace(/\/+$/, '');

// Field order for an outbound initiation request (excluding `hash`).
const INITIATE_ORDER = ['id', 'reference', 'amount', 'additionalinfo', 'authemail', 'status', 'returnurl', 'resulturl'];
// Field order for an inbound webhook / poll response (excluding `hash`).
const WEBHOOK_ORDER = ['reference', 'paynowreference', 'amount', 'status', 'pollurl'];

/** @type {Map<string, Txn>} */
const txns = new Map();

/** SHA-512 hash over the ordered field values + integration key, upper-case hex. */
function paynowHash(fields, order, key) {
  let sb = '';
  for (const k of order) {
    const v = fields[k];
    if (v !== undefined && v !== null) {
      sb += String(v);
    }
  }
  sb += key || '';
  return crypto.createHash('sha512').update(sb, 'utf8').digest('hex').toUpperCase();
}

/** Constant-time-ish comparison that never leaks length-independent timing. */
function hashEquals(expected, received) {
  if (expected == null || received == null) return false;
  const a = Buffer.from(String(expected), 'utf8');
  const b = Buffer.from(String(received).toUpperCase(), 'utf8');
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

function randomToken() {
  return crypto.randomBytes(9).toString('hex');
}

function paynowReference() {
  return 'PN' + crypto.randomBytes(4).readUInt32BE(0).toString().padStart(10, '0');
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on('data', (c) => {
      size += c.length;
      if (size > 1_000_000) {
        reject(new Error('payload too large'));
        req.destroy();
        return;
      }
      chunks.push(c);
    });
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    req.on('error', reject);
  });
}

function parseJsonOrForm(raw, contentType) {
  if (!raw) return {};
  if (contentType && contentType.includes('application/json')) {
    try {
      return JSON.parse(raw);
    } catch {
      return {};
    }
  }
  const out = {};
  for (const [k, v] of new URLSearchParams(raw)) {
    out[k] = v;
  }
  return out;
}

function sendForm(res, fields, statusCode = 200) {
  const body = new URLSearchParams(fields).toString();
  res.writeHead(statusCode, {
    'Content-Type': 'application/x-www-form-urlencoded',
    'Content-Length': Buffer.byteLength(body)
  });
  res.end(body);
}

function sendJson(res, obj, statusCode = 200) {
  const body = JSON.stringify(obj, null, 2);
  res.writeHead(statusCode, { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(body) });
  res.end(body);
}

function sendHtml(res, html, statusCode = 200) {
  res.writeHead(statusCode, { 'Content-Type': 'text/html; charset=utf-8' });
  res.end(html);
}

function log(...args) {
  console.log(new Date().toISOString(), ...args);
}

/** POST the Paynow result callback to the merchant's resulturl. */
function fireResultCallback(txn) {
  return new Promise((resolve) => {
    if (!txn.resulturl) {
      resolve({ delivered: false, reason: 'no resulturl' });
      return;
    }
    const fields = {
      reference: txn.reference,
      paynowreference: txn.paynowreference || '',
      amount: txn.amount,
      status: txn.status,
      pollurl: txn.pollurl
    };
    fields.hash = paynowHash(fields, WEBHOOK_ORDER, INTEGRATION_KEY);
    const body = new URLSearchParams(fields).toString();
    let url;
    try {
      url = new URL(txn.resulturl);
    } catch {
      resolve({ delivered: false, reason: 'bad resulturl' });
      return;
    }
    const lib = url.protocol === 'https:' ? https : http;
    const req = lib.request(
      {
        method: 'POST',
        hostname: url.hostname,
        port: url.port || (url.protocol === 'https:' ? 443 : 80),
        path: url.pathname + url.search,
        headers: {
          'Content-Type': 'application/x-www-form-urlencoded',
          'Content-Length': Buffer.byteLength(body)
        }
      },
      (resp) => {
        resp.resume();
        resp.on('end', () => resolve({ delivered: true, status: resp.statusCode }));
      }
    );
    req.on('error', (e) => resolve({ delivered: false, reason: e.message }));
    req.write(body);
    req.end();
  });
}

async function handleInitiate(req, res) {
  const raw = await readBody(req);
  const fields = parseJsonOrForm(raw, req.headers['content-type']);
  const received = fields.hash;
  const expected = paynowHash(fields, INITIATE_ORDER, INTEGRATION_KEY);
  if (!hashEquals(expected, received)) {
    log('initiate rejected: bad hash for reference', fields.reference);
    return sendForm(res, { status: 'Error', error: 'Invalid hash' }, 200);
  }

  const token = randomToken();
  const txn = {
    id: fields.id || INTEGRATION_ID,
    reference: fields.reference,
    amount: fields.amount,
    additionalinfo: fields.additionalinfo || '',
    authemail: fields.authemail || '',
    returnurl: fields.returnurl || '',
    resulturl: fields.resulturl || '',
    status: 'pending',
    pollToken: token,
    pollurl: `${PUBLIC_URL}/poll/${token}`,
    browserurl: `${BROWSER_PUBLIC_URL}/browser/${token}`,
    paynowreference: null,
    createdAt: new Date().toISOString()
  };
  txns.set(txn.reference, txn);
  log('initiate ok:', txn.reference, 'amount', txn.amount);

  const response = { status: 'ok', pollurl: txn.pollurl, browserurl: txn.browserurl };
  response.hash = paynowHash(response, ['status', 'pollurl', 'browserurl'], INTEGRATION_KEY);
  return sendForm(res, response);
}

function handlePoll(res, token) {
  const txn = [...txns.values()].find((t) => t.pollToken === token);
  if (!txn) {
    return sendForm(res, { status: 'Error', error: 'Unknown poll token' }, 404);
  }
  const fields = {
    reference: txn.reference,
    paynowreference: txn.paynowreference || '',
    amount: txn.amount,
    status: txn.status,
    pollurl: txn.pollurl
  };
  fields.hash = paynowHash(fields, WEBHOOK_ORDER, INTEGRATION_KEY);
  return sendForm(res, fields);
}

async function handleSimulate(req, res, status) {
  const raw = await readBody(req);
  const body = parseJsonOrForm(raw, req.headers['content-type']);
  const reference = body.reference || new URL(req.url, PUBLIC_URL).searchParams.get('reference');
  if (!reference) {
    return sendJson(res, { error: 'reference is required' }, 400);
  }
  const txn = txns.get(reference);
  if (!txn) {
    return sendJson(res, { error: 'unknown reference', reference }, 404);
  }
  txn.status = status;
  if (status === 'paid') {
    txn.paynowreference = txn.paynowreference || paynowReference();
  }
  const callback = await fireResultCallback(txn);
  log('simulated', status, 'for', reference, '— callback', JSON.stringify(callback));
  return sendJson(res, { reference, status, paynowreference: txn.paynowreference, callback });
}

function browserPage(token) {
  const txn = [...txns.values()].find((t) => t.pollToken === token);
  if (!txn) return '<h1>Unknown transaction</h1>';
  return `<!doctype html>
<html><head><meta charset="utf-8"><title>Paynow mock checkout</title>
<style>body{font-family:system-ui,sans-serif;max-width:520px;margin:60px auto;padding:0 20px}
button{padding:10px 16px;margin:4px;border:0;border-radius:6px;background:#0b6;color:#fff;font-size:15px;cursor:pointer}
code{background:#f4f4f4;padding:2px 6px;border-radius:4px}</style></head>
<body>
<h2>Paynow (mock) checkout</h2>
<p>Reference <code>${txn.reference}</code></p>
<p>Amount <b>${txn.amount}</b> · status <b id="s">${txn.status}</b></p>
<p>
  <button onclick="act('pay')">Pay</button>
  <button onclick="act('fail')">Fail</button>
  <button onclick="act('cancel')">Cancel</button>
</p>
<p id="ret"></p>
<script>
async function act(kind){
  const r = await fetch('../mock/'+kind,{method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({reference:${JSON.stringify(txn.reference)}})});
  const j = await r.json();
  document.getElementById('s').textContent = j.status;
  const retUrl = ${JSON.stringify(txn.returnurl || '')};
  if (retUrl && j.status === 'paid') {
    document.getElementById('ret').innerHTML = '<a href="'+retUrl+'">Return to PayPulse</a>';
  }
}
</script>
</body></html>`;
}

const server = http.createServer(async (req, res) => {
  try {
    const url = new URL(req.url, PUBLIC_URL);
    const path = url.pathname;
    const method = req.method || 'GET';

    if (method === 'GET' && path === '/health') {
      return sendJson(res, { status: 'UP', service: 'paynow-mock', txns: txns.size });
    }
    if (method === 'POST' && path === '/interface/initiatetransaction') {
      return await handleInitiate(req, res);
    }
    if (method === 'GET' && path.startsWith('/poll/')) {
      return handlePoll(res, path.substring('/poll/'.length));
    }
    if (method === 'GET' && path.startsWith('/browser/')) {
      return sendHtml(res, browserPage(path.substring('/browser/'.length)));
    }
    if (method === 'POST' && path === '/mock/pay') {
      return await handleSimulate(req, res, 'paid');
    }
    if (method === 'POST' && path === '/mock/fail') {
      return await handleSimulate(req, res, 'failed');
    }
    if (method === 'POST' && path === '/mock/cancel') {
      return await handleSimulate(req, res, 'cancelled');
    }
    if (method === 'GET' && path === '/mock/txns') {
      return sendJson(res, [...txns.values()]);
    }
    if (method === 'GET' && path.startsWith('/mock/txn/')) {
      const ref = path.substring('/mock/txn/'.length);
      const txn = txns.get(ref);
      return txn ? sendJson(res, txn) : sendJson(res, { error: 'not found' }, 404);
    }
    return sendJson(res, { error: 'not found', path }, 404);
  } catch (e) {
    log('error handling', req.method, req.url, '-', e.message);
    return sendJson(res, { error: e.message }, 500);
  }
});

server.listen(PORT, () => {
  log(`paynow-mock listening on :${PORT} (public=${PUBLIC_URL}, integrationId=${INTEGRATION_ID})`);
});
