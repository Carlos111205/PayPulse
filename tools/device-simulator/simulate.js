#!/usr/bin/env node
'use strict';

/*
 * PayPulse — device-simulator.
 *
 * A dependency-free CLI that impersonates an enrolled Android DPC so the whole
 * backend can be exercised without a physical phone. It mirrors the real
 * protocol exactly:
 *
 *   • generates a hardware-style ECDSA P-256 keypair (PEM SPKI public key);
 *   • enrolls by redeeming a single-use token (POST /api/v1/enrollment/redeem);
 *   • signs every /api/v1/device/** request with the canonical string
 *       METHOD "\n" requestURI "\n" queryString "\n" timestamp "\n" nonce "\n" base64(sha256(body))
 *     carried in the X-Device-Id / X-Device-Timestamp / X-Device-Nonce /
 *     X-Device-Signature headers;
 *   • verifies the server-signed policy lease and command envelopes against the
 *     pinned server public key (fetched from /api/v1/public/keys), then acks;
 *   • can simulate offline and clock-tamper to prove the defences work.
 *
 * Commands:
 *   enroll --token <t> [--imei <imei>]      redeem an enrollment token + save state
 *   keys                                    fetch + cache the server public keys
 *   heartbeat [--battery N] [--clock-skew S] [--offline]
 *   state                                   GET the current signed lease (read-only)
 *   ack <commandId> | fail <commandId>
 *   events <TYPE>
 *   pay <amount> [--msisdn <msisdn>]
 *   run [--interval S] [--count N] [--no-ack]   heartbeat loop, verify + auto-ack
 *   verify-lease                            re-check the stored lease signature
 *   show                                    print the stored state
 *
 * Common flags: --base-url <url> --state <file> --server-key <pem-file>
 */

const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

// ---------------------------------------------------------------------------
// CLI parsing
// ---------------------------------------------------------------------------
const argv = process.argv.slice(2);
const command = argv[0] && !argv[0].startsWith('--') ? argv[0] : 'help';
const flags = {};
const positionals = [];
for (let i = command === argv[0] ? 1 : 0; i < argv.length; i++) {
  const a = argv[i];
  if (a.startsWith('--')) {
    const key = a.slice(2);
    const next = argv[i + 1];
    if (next === undefined || next.startsWith('--')) {
      flags[key] = true;
    } else {
      flags[key] = next;
      i++;
    }
  } else {
    positionals.push(a);
  }
}

const DEFAULT_BASE_URL = process.env.PAYPULSE_BASE_URL || 'http://localhost:8080';
const STATE_FILE = flags.state || process.env.SIM_STATE || path.join(__dirname, '.device-state.json');
const PINNED_SERVER_KEY_FILE = flags['server-key'] || process.env.SIM_SERVER_KEY || null;

function log(...a) {
  console.log(...a);
}
function ok(msg) {
  log('  \u2713 ' + msg);
}
function fail(msg) {
  log('  \u2717 ' + msg);
}

// ---------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------
function loadState() {
  if (fs.existsSync(STATE_FILE)) {
    return JSON.parse(fs.readFileSync(STATE_FILE, 'utf8'));
  }
  return { baseUrl: DEFAULT_BASE_URL, serverKeys: {} };
}
function saveState(state) {
  fs.writeFileSync(STATE_FILE, JSON.stringify(state, null, 2));
}
function requireEnrolled(state) {
  if (!state.deviceId) {
    fail('This device is not enrolled yet. Run:  node simulate.js enroll --token <token>');
    process.exit(2);
  }
}

// ---------------------------------------------------------------------------
// Crypto
// ---------------------------------------------------------------------------
function generateKeyPair() {
  const { privateKey, publicKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  return {
    privateKeyPem: privateKey.export({ type: 'pkcs8', format: 'pem' }).toString(),
    publicKeyPem: publicKey.export({ type: 'spki', format: 'pem' }).toString()
  };
}

function signCanonical(privateKeyPem, canonical) {
  const signer = crypto.createSign('SHA256');
  signer.update(canonical, 'utf8');
  return signer.sign({ key: privateKeyPem, dsaEncoding: 'der' }).toString('base64');
}

function verifySignature(publicKeyPem, data, base64Signature) {
  try {
    const verifier = crypto.createVerify('SHA256');
    verifier.update(data, 'utf8');
    return verifier.verify({ key: publicKeyPem, dsaEncoding: 'der' }, Buffer.from(base64Signature, 'base64'));
  } catch {
    return false;
  }
}

function sha256Base64(input) {
  return crypto.createHash('sha256').update(input).digest('base64');
}

function nonce() {
  return crypto.randomBytes(16).toString('hex');
}

// ---------------------------------------------------------------------------
// HTTP with device signing
// ---------------------------------------------------------------------------
async function request({ method, path: urlPath, body, state, sign, clockSkew = 0 }) {
  const base = state.baseUrl || DEFAULT_BASE_URL;
  const url = new URL(urlPath, base);
  const rawBody = body === undefined || body === null ? '' : JSON.stringify(body);
  const headers = {};

  if (rawBody) {
    headers['Content-Type'] = 'application/json';
  }

  if (sign) {
    const ts = Math.floor(Date.now() / 1000) + clockSkew;
    const n = nonce();
    const canonical =
      method + '\n' +
      url.pathname + '\n' +
      (url.search ? url.search.slice(1) : '') + '\n' +
      ts + '\n' +
      n + '\n' +
      sha256Base64(rawBody);
    headers['X-Device-Id'] = state.deviceId;
    headers['X-Device-Timestamp'] = String(ts);
    headers['X-Device-Nonce'] = n;
    headers['X-Device-Signature'] = signCanonical(state.privateKeyPem, canonical);
  }

  const res = await fetch(url, { method, headers, body: rawBody || undefined });
  const text = await res.text();
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = text;
  }
  return { status: res.status, ok: res.ok, json, text };
}

// ---------------------------------------------------------------------------
// Server key trust store
// ---------------------------------------------------------------------------
async function refreshServerKeys(state) {
  if (PINNED_SERVER_KEY_FILE) {
    const pem = fs.readFileSync(PINNED_SERVER_KEY_FILE, 'utf8');
    state.serverKeys = { [state.serverKid || '*']: pem };
    ok(`pinned server key from ${PINNED_SERVER_KEY_FILE}`);
    return state.serverKeys;
  }
  const res = await request({ method: 'GET', path: '/api/v1/public/keys', state });
  if (!res.ok) {
    fail(`could not fetch server keys (HTTP ${res.status})`);
    return state.serverKeys || {};
  }
  state.serverKeys = res.json.keys || {};
  state.serverKid = res.json.kid;
  ok(`fetched server keys for kid=${res.json.kid} (${Object.keys(state.serverKeys).length} key(s))`);
  return state.serverKeys;
}

function serverKeyFor(state, kid) {
  const keys = state.serverKeys || {};
  return keys[kid] || keys[state.serverKid] || Object.values(keys)[0] || null;
}

// ---------------------------------------------------------------------------
// Artefact verification
// ---------------------------------------------------------------------------
function verifyLease(state, leaseJson, leaseKid, leaseSignature) {
  const pem = serverKeyFor(state, leaseKid);
  if (!pem) {
    fail(`no pinned server key for kid=${leaseKid}; cannot verify lease`);
    return false;
  }
  const okLease = verifySignature(pem, leaseJson, leaseSignature);
  okLease ? ok(`lease signature valid (kid=${leaseKid})`) : fail(`lease signature INVALID (kid=${leaseKid})`);
  return okLease;
}

function verifyCommand(state, cmd) {
  const pem = serverKeyFor(state, cmd.kid);
  if (!pem) {
    fail(`no pinned server key for command kid=${cmd.kid}`);
    return false;
  }
  const canonical = [
    cmd.commandId,
    cmd.type,
    cmd.issuedAt || '',
    cmd.expiresAt || '',
    cmd.payload || ''
  ].join('\n');
  const valid = verifySignature(pem, canonical, cmd.signature);
  valid
    ? ok(`command ${cmd.type} (${cmd.commandId}) signature valid`)
    : fail(`command ${cmd.type} (${cmd.commandId}) signature INVALID`);
  return valid;
}

// ---------------------------------------------------------------------------
// Commands
// ---------------------------------------------------------------------------
async function cmdEnroll(state) {
  const token = flags.token;
  if (!token) {
    fail('enroll requires --token <enrollment-token>');
    process.exit(2);
  }
  const keys = generateKeyPair();
  state.baseUrl = flags['base-url'] || state.baseUrl || DEFAULT_BASE_URL;
  state.privateKeyPem = keys.privateKeyPem;
  state.publicKeyPem = keys.publicKeyPem;
  state.imei = flags.imei || state.imei || '860000000000001';

  log(`Enrolling against ${state.baseUrl} ...`);
  const res = await request({
    method: 'POST',
    path: '/api/v1/enrollment/redeem',
    state,
    body: {
      token,
      devicePublicKey: state.publicKeyPem,
      attestationSummary: JSON.stringify({ simulated: true, curve: 'P-256', at: new Date().toISOString() }),
      fcmToken: 'sim-fcm-token',
      osVersion: '14',
      dpcVersion: '1.0.0-sim'
    }
  });
  if (!res.ok) {
    fail(`enrollment failed: HTTP ${res.status} ${res.text}`);
    process.exit(1);
  }
  const d = res.json;
  state.deviceId = d.deviceId;
  state.contractReference = d.contractReference;
  state.imei = d.imei || state.imei;
  state.lastLease = { json: d.lease, kid: d.leaseKid, signature: d.leaseSignature, expiresAt: d.leaseExpiresAt };
  ok(`enrolled deviceId=${d.deviceId} contract=${d.contractReference} imei=${d.imei}`);

  await refreshServerKeys(state);
  verifyLease(state, d.lease, d.leaseKid, d.leaseSignature);
  saveState(state);

  const lease = safeParse(d.lease);
  if (lease) {
    ok(`lease: lockStatus=${lease.lockStatus} amountDue=${lease.amountDue ? lease.amountDue.amount + ' ' + lease.amountDue.currency : 'n/a'} expiresAt=${lease.leaseExpiresAt}`);
  }
  log(`  state saved to ${STATE_FILE}`);
}

async function cmdKeys(state) {
  await refreshServerKeys(state);
  saveState(state);
  for (const [kid, pem] of Object.entries(state.serverKeys || {})) {
    log(`  ${kid}: ${pem.split('\n')[1].slice(0, 24)}...`);
  }
}

async function cmdHeartbeat(state) {
  requireEnrolled(state);
  if (flags.offline) {
    log('  device is OFFLINE — no heartbeat sent. The signed lease with its local lock_at deadline remains the source of enforcement.');
    return;
  }
  const skew = flags['clock-skew'] ? parseInt(flags['clock-skew'], 10) : 0;
  const body = {
    batteryLevel: flags.battery ? parseInt(flags.battery, 10) : 78,
    osVersion: '14',
    dpcVersion: '1.0.0-sim',
    fcmToken: 'sim-fcm-token',
    latitude: 17.8252,
    longitude: 31.0335,
    simIccidHash: sha256Base64('8926300000000000001').substring(0, 32),
    wallClockMillis: Date.now() + skew * 1000,
    elapsedRealtimeMillis: process.uptime() * 1000,
    bootCount: 1,
    simChanged: false,
    debugEnabled: false,
    adminRemovalAttempt: false
  };
  const res = await request({ method: 'POST', path: '/api/v1/device/heartbeat', state, sign: true, body, clockSkew: skew });
  if (!res.ok) {
    fail(`heartbeat rejected: HTTP ${res.status} ${res.text}`);
    if (skew !== 0) {
      log('  (expected: a clock skew beyond 300s is rejected by the server)');
    }
    return false;
  }
  const r = res.json;
  const lease = r.lease;
  log(`  heartbeat ok — lockStatus=${lease.lockStatus} amountDue=${lease.amountDue ? lease.amountDue.amount + ' ' + lease.amountDue.currency : 'n/a'}`);
  verifyLease(state, r.leaseJson, r.kid, r.leaseSignature);
  state.lastLease = { json: r.leaseJson, kid: r.kid, signature: r.leaseSignature, expiresAt: r.leaseExpiresAt };
  state.serverEpochMillis = lease.serverEpochMillis;

  const cmds = r.commands || [];
  if (cmds.length === 0) {
    log('  no pending commands');
  }
  for (const c of cmds) {
    const valid = verifyCommand(state, c);
    if (valid && !flags['no-ack']) {
      await request({ method: 'POST', path: `/api/v1/device/commands/${encodeURIComponent(c.commandId)}/ack`, state, sign: true });
      ok(`acked ${c.type} (${c.commandId})`);
    }
  }
  saveState(state);
  return true;
}

async function cmdState(state) {
  requireEnrolled(state);
  const res = await request({ method: 'GET', path: '/api/v1/device/state', state, sign: true });
  if (!res.ok) {
    fail(`state failed: HTTP ${res.status} ${res.text}`);
    return;
  }
  const r = res.json;
  log(`  lockStatus=${r.lease.lockStatus}`);
  verifyLease(state, r.leaseJson, r.kid, r.leaseSignature);
  state.lastLease = { json: r.leaseJson, kid: r.kid, signature: r.leaseSignature, expiresAt: r.leaseExpiresAt };
  saveState(state);
}

async function cmdAck(state, fail_) {
  requireEnrolled(state);
  const commandId = positionals[0];
  if (!commandId) {
    fail('ack|fail requires a <commandId>');
    process.exit(2);
  }
  const verb = fail_ ? 'fail' : 'ack';
  const res = await request({ method: 'POST', path: `/api/v1/device/commands/${encodeURIComponent(commandId)}/${verb}`, state, sign: true });
  res.ok ? ok(`${verb}ed ${commandId}`) : fail(`${verb} failed: HTTP ${res.status} ${res.text}`);
}

async function cmdEvents(state) {
  requireEnrolled(state);
  const type = positionals[0];
  if (!type) {
    fail('events requires a <TYPE> (e.g. CLOCK_TAMPER)');
    process.exit(2);
  }
  const res = await request({ method: 'POST', path: '/api/v1/device/events', state, sign: true, body: { type, payload: { simulated: true, at: new Date().toISOString() } } });
  res.ok ? ok(`event ${type} reported`) : fail(`event report failed: HTTP ${res.status} ${res.text}`);
}

async function cmdPay(state) {
  requireEnrolled(state);
  const amount = positionals[0];
  if (!amount) {
    fail('pay requires an <amount>');
    process.exit(2);
  }
  const res = await request({
    method: 'POST',
    path: '/api/v1/device/payments/initiate',
    state,
    sign: true,
    body: { amount, payerMsisdn: flags.msisdn || '+263771234567', payerEmail: flags.email || 'customer@example.com' }
  });
  if (!res.ok) {
    fail(`payment initiate failed: HTTP ${res.status} ${res.text}`);
    return;
  }
  const r = res.json;
  ok(`payment initiated ref=${r.reference} pollUrl=${r.pollUrl || 'n/a'}`);
  if (r.instructions) log(`  ${r.instructions}`);
}

async function cmdRun(state) {
  requireEnrolled(state);
  const interval = flags.interval ? parseInt(flags.interval, 10) : 15;
  const maxCount = flags.count ? parseInt(flags.count, 10) : Infinity;
  log(`Heartbeat loop every ${interval}s (Ctrl+C to stop)...`);
  let n = 0;
  // eslint-disable-next-line no-constant-condition
  while (true) {
    n++;
    log(`[${new Date().toISOString()}] heartbeat #${n}`);
    await cmdHeartbeat(state);
    if (n >= maxCount) break;
    await new Promise((r) => setTimeout(r, interval * 1000));
  }
}

async function cmdVerifyLease(state) {
  if (!state.lastLease) {
    fail('no stored lease to verify');
    return;
  }
  const lease = safeParse(state.lastLease.json);
  if (lease) {
    log(`  lease for device=${lease.deviceId} lockStatus=${lease.lockStatus}`);
  }
  verifyLease(state, state.lastLease.json, state.lastLease.kid, state.lastLease.signature);
}

function cmdShow(state) {
  const copy = { ...state, privateKeyPem: state.privateKeyPem ? '<redacted>' : undefined };
  log(JSON.stringify(copy, null, 2));
}

function safeParse(s) {
  try {
    return JSON.parse(s);
  } catch {
    return null;
  }
}

function usage() {
  log('PayPulse device-simulator');
  log('');
  log('Usage: node simulate.js <command> [options]');
  log('');
  log('Commands:');
  log('  enroll --token <t> [--imei <imei>]   redeem an enrollment token');
  log('  keys                                 fetch + cache server public keys');
  log('  heartbeat [--battery N] [--clock-skew S] [--offline]');
  log('  state                                GET the current signed lease');
  log('  ack <commandId> | fail <commandId>');
  log('  events <TYPE>');
  log('  pay <amount> [--msisdn <msisdn>]');
  log('  run [--interval S] [--count N] [--no-ack]');
  log('  verify-lease');
  log('  show');
  log('');
  log('Options: --base-url <url>  --state <file>  --server-key <pem-file>');
}

// ---------------------------------------------------------------------------
// Main
// ---------------------------------------------------------------------------
(async () => {
  const state = loadState();
  if (flags['base-url']) state.baseUrl = flags['base-url'];
  else if (!state.baseUrl) state.baseUrl = DEFAULT_BASE_URL;

  try {
    switch (command) {
      case 'enroll': await cmdEnroll(state); break;
      case 'keys': await cmdKeys(state); break;
      case 'heartbeat': await cmdHeartbeat(state); break;
      case 'state': await cmdState(state); break;
      case 'ack': await cmdAck(state, false); break;
      case 'fail': await cmdAck(state, true); break;
      case 'events': await cmdEvents(state); break;
      case 'pay': await cmdPay(state); break;
      case 'run': await cmdRun(state); break;
      case 'verify-lease': await cmdVerifyLease(state); break;
      case 'show': cmdShow(state); break;
      default: usage();
    }
  } catch (e) {
    fail(`error: ${e.message}`);
    process.exit(1);
  }
})();
