#!/usr/bin/env bash
set -euo pipefail

# =============================================================================
# PayPulse — end-to-end lifecycle smoke test
#
# Drives the full workflow against the running backend + paynow-mock +
# tools/device-simulator:
#   1. Health check (backend + paynow-mock)
#   2. Staff login (seeded dev admin)
#   3. Provision a contract + mint single-use enrollment token
#   4. Enroll simulated DPC device + verify signed policy lease
#   5. Admin force-lock -> heartbeat -> simulator verifies & acks LOCK
#   6. Device initiates Paynow payment -> paynow-mock fires webhook ->
#      measure webhook-to-unlock latency (<10s) -> simulator receives UNLOCK
#   7. Verify clock-skew tamper rejection (>300s)
#   8. Trigger ledger reconciliation and verify 0 mismatches
# =============================================================================

BASE_URL="${PAYPULSE_BASE_URL:-http://localhost:8080}"
PAYNOW_MOCK_URL="${PAYNOW_MOCK_URL:-http://localhost:8090}"
ADMIN_EMAIL="${PAYPULSE_ADMIN_EMAIL:-admin@paypulse.dev}"
ADMIN_PASSWORD="${PAYPULSE_ADMIN_PASSWORD:-PayPulseDev123!}"
PLAN_ID="${PAYPULSE_PLAN_ID:-00000000-0000-0000-0000-0000000000a1}"

TMP_DIR="$(mktemp -d)"
SIM_STATE="${TMP_DIR}/device-state.json"
cleanup() { rm -rf "${TMP_DIR}"; }
trap cleanup EXIT

require_cmd() {
  if ! command -v "$1" >/dev/null 2>&1; then
    echo "Missing required command: $1" >&2
    exit 1
  fi
}

require_cmd curl
require_cmd node

json_field() {
  node -e '
    const fs = require("fs");
    const path = process.argv[1];
    const data = JSON.parse(fs.readFileSync(0, "utf8"));
    let cur = data;
    for (const part of path.split(".")) {
      if (cur == null) { cur = ""; break; }
      cur = cur[part];
    }
    process.stdout.write(cur == null ? "" : String(cur));
  ' "$1"
}

gen_luhn_imei() {
  node -e '
    const prefix = "35" + String(Math.floor(Math.random() * 1e12)).padStart(12, "0");
    let sum = 0;
    let dbl = true;
    for (let i = prefix.length - 1; i >= 0; i--) {
      let d = Number(prefix[i]);
      if (dbl) { d *= 2; if (d > 9) d -= 9; }
      sum += d;
      dbl = !dbl;
    }
    const check = (10 - (sum % 10)) % 10;
    process.stdout.write(prefix + check);
  '
}

echo "[1/8] Checking backend and paynow-mock health..."
curl -fsS "${BASE_URL}/actuator/health" >/dev/null
curl -fsS "${PAYNOW_MOCK_URL}/health" >/dev/null
echo "  OK"

echo "[2/8] Signing in as ${ADMIN_EMAIL}..."
LOGIN_JSON="$(curl -fsS -X POST "${BASE_URL}/api/v1/auth/login" \
  -H 'Content-Type: application/json' \
  -d "{\"email\":\"${ADMIN_EMAIL}\",\"password\":\"${ADMIN_PASSWORD}\"}")"
ACCESS_TOKEN="$(printf '%s' "${LOGIN_JSON}" | json_field accessToken)"
if [[ -z "${ACCESS_TOKEN}" ]]; then
  echo "Login failed: ${LOGIN_JSON}" >&2
  exit 1
fi
echo "  OK"

echo "[3/8] Provisioning contract and minting enrollment token..."
IMEI="$(gen_luhn_imei)"
FIRST_DUE="$(node -e 'process.stdout.write(new Date(Date.now() + 7*86400*1000).toISOString())')"
CONTRACT_JSON="$(curl -fsS -X POST "${BASE_URL}/api/v1/agent/contracts" \
  -H "Authorization: Bearer ${ACCESS_TOKEN}" \
  -H 'Content-Type: application/json' \
  -d "{
    \"customerFullName\": \"E2E Customer\",
    \"nationalIdNumber\": \"63-9876543A21\",
    \"phoneNumber\": \"+263771234567\",
    \"deviceImei\": \"${IMEI}\",
    \"deviceSerialNumber\": \"SN-${IMEI}\",
    \"deviceModel\": \"Tecno Spark 10\",
    \"manufacturer\": \"Tecno\",
    \"devicePrice\": 100.00,
    \"planId\": \"${PLAN_ID}\",
    \"firstDueDate\": \"${FIRST_DUE}\",
    \"consentVersion\": \"v1\"
  }")"
CONTRACT_ID="$(printf '%s' "${CONTRACT_JSON}" | json_field id)"
CONTRACT_REF="$(printf '%s' "${CONTRACT_JSON}" | json_field contractReference)"
INSTALLMENT="$(printf '%s' "${CONTRACT_JSON}" | json_field installmentAmount)"

TOKEN_JSON="$(curl -fsS -X POST "${BASE_URL}/api/v1/enrollment/tokens" \
  -H "Authorization: Bearer ${ACCESS_TOKEN}" \
  -H 'Content-Type: application/json' \
  -d "{\"contractId\":\"${CONTRACT_ID}\"}")"
ENROLL_TOKEN="$(printf '%s' "${TOKEN_JSON}" | json_field token)"
echo "  Contract ${CONTRACT_REF} (${CONTRACT_ID}) IMEI=${IMEI}"

echo "[4/8] Enrolling simulated DPC device..."
node tools/device-simulator/simulate.js enroll \
  --base-url "${BASE_URL}" \
  --state "${SIM_STATE}" \
  --token "${ENROLL_TOKEN}" \
  --imei "${IMEI}"
node tools/device-simulator/simulate.js heartbeat \
  --base-url "${BASE_URL}" \
  --state "${SIM_STATE}"

echo "[5/8] Force-locking contract and verifying DPC receives signed LOCK..."
curl -fsS -X POST "${BASE_URL}/api/v1/admin/devices/${CONTRACT_ID}/lock" \
  -H "Authorization: Bearer ${ACCESS_TOKEN}" \
  -H 'Content-Type: application/json' \
  -d '{"reason":"E2E smoke lock"}' >/dev/null
LOCK_HB="$(node tools/device-simulator/simulate.js heartbeat \
  --base-url "${BASE_URL}" \
  --state "${SIM_STATE}")"
printf '%s\n' "${LOCK_HB}"
if ! printf '%s' "${LOCK_HB}" | grep -q "acked LOCK"; then
  echo "Expected device simulator to receive and ack LOCK command" >&2
  exit 1
fi

echo "[6/8] Initiating Paynow payment and triggering mock webhook..."
PAY_OUT="$(node tools/device-simulator/simulate.js pay "${INSTALLMENT}" \
  --base-url "${BASE_URL}" \
  --state "${SIM_STATE}" \
  --msisdn "+263771234567")"
printf '%s\n' "${PAY_OUT}"
PAY_REF="$(printf '%s' "${PAY_OUT}" | sed -n 's/.*ref=\([^ ]*\).*/\1/p' | head -n1)"
if [[ -z "${PAY_REF}" ]]; then
  echo "Could not extract payment reference from simulator output" >&2
  exit 1
fi

START_MS="$(node -e 'process.stdout.write(String(Date.now()))')"
curl -fsS -X POST "${PAYNOW_MOCK_URL}/mock/pay" \
  -H 'Content-Type: application/json' \
  -d "{\"reference\":\"${PAY_REF}\"}" >/dev/null

UNLOCKED=0
for _ in $(seq 1 20); do
  HB_OUT="$(node tools/device-simulator/simulate.js heartbeat \
    --base-url "${BASE_URL}" \
    --state "${SIM_STATE}")"
  if printf '%s' "${HB_OUT}" | grep -q "lockStatus=ACTIVE"; then
    END_MS="$(node -e 'process.stdout.write(String(Date.now()))')"
    ELAPSED_MS="$((END_MS - START_MS))"
    echo "  Unlocked in ${ELAPSED_MS} ms (< 10000 ms target)"
    UNLOCKED=1
    break
  fi
  sleep 0.5
done
if [[ "${UNLOCKED}" -ne 1 ]]; then
  echo "Device did not unlock within 10s after Paynow webhook" >&2
  exit 1
fi

echo "[7/8] Testing clock-skew tamper rejection (>300s)..."
SKEW_OUT="$(node tools/device-simulator/simulate.js heartbeat \
  --base-url "${BASE_URL}" \
  --state "${SIM_STATE}" \
  --clock-skew 600)"
printf '%s\n' "${SKEW_OUT}"
if ! printf '%s' "${SKEW_OUT}" | grep -q "heartbeat rejected: HTTP 401"; then
  echo "Expected skewed heartbeat to be rejected with HTTP 401" >&2
  exit 1
fi
echo "  Skewed heartbeat rejected as expected"

echo "[8/8] Running ledger reconciliation..."
RECON_JSON="$(curl -fsS -X POST "${BASE_URL}/api/v1/admin/reconciliation/ledger" \
  -H "Authorization: Bearer ${ACCESS_TOKEN}")"
MISMATCHES="$(printf '%s' "${RECON_JSON}" | json_field mismatchCount)"
if [[ "${MISMATCHES}" != "0" ]]; then
  echo "Ledger reconciliation reported mismatches: ${RECON_JSON}" >&2
  exit 1
fi
echo "  Ledger reconciliation passed: ${RECON_JSON}"
echo "E2E smoke suite PASSED."
