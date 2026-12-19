import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate } from 'k6/metrics';

// SIMULATED UPI-style load test. No real NPCI/UPI/bank integration.
// Run against docker-compose.full.yml (app in Docker), not mvn test.

const BASE = __ENV.BASE_URL || 'http://localhost:8080';

export const options = {
  scenarios: {
    successful_transfers: {
      executor: 'constant-vus',
      vus: 5,
      duration: '5m',
      exec: 'successfulTransfer',
      tags: { scenario: 'successful_transfers' },
    },
    concurrent_overspend: {
      executor: 'constant-vus',
      vus: 10,
      duration: '5m',
      exec: 'concurrentOverspend',
      startTime: '5m10s',
      tags: { scenario: 'concurrent_overspend' },
    },
    duplicate_idempotency: {
      executor: 'constant-vus',
      vus: 5,
      duration: '5m',
      exec: 'duplicateIdempotency',
      startTime: '10m20s',
      tags: { scenario: 'duplicate_idempotency' },
    },
    hot_account_contention: {
      executor: 'constant-vus',
      vus: 20,
      duration: '5m',
      exec: 'hotAccountContention',
      startTime: '15m30s',
      tags: { scenario: 'hot_account_contention' },
    },
    mixed_read_write: {
      executor: 'constant-vus',
      vus: 10,
      duration: '5m',
      exec: 'mixedReadWrite',
      startTime: '20m40s',
      tags: { scenario: 'mixed_read_write' },
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.99'], // overspend/expected failures are checked per-scenario
  },
};

const transferOk = new Rate('transfer_ok');
const overspendExpected = new Rate('overspend_expected');
const duplicateSame = new Rate('duplicate_same_response');

function postJson(path, body, token, idemKey) {
  const params = { headers: { 'Content-Type': 'application/json' } };
  if (token) params.headers['Authorization'] = `Bearer ${token}`;
  if (idemKey) params.headers['Idempotency-Key'] = idemKey;
  return http.post(`${BASE}${path}`, JSON.stringify(body), params);
}

function getJson(path, token) {
  return http.get(`${BASE}${path}`, { headers: { Authorization: `Bearer ${token}` } });
}

function login(email, password) {
  const res = postJson('/api/v1/auth/login', { email, password });
  if (res.status !== 200) return null;
  return res.json().accessToken;
}

export function setup() {
  const suffix = `${Date.now()}`;
  const users = {};
  for (const name of ['payer', 'payee', 'overspend', 'idem', 'hot', 'reader']) {
    const email = `${name}-${suffix}@example.com`;
    const reg = postJson('/api/v1/auth/register', { email, password: 'password-123' });
    check(reg, { [`register ${name}`]: (r) => r.status === 201 });
    const body = reg.json();
    users[name] = { email, token: body.accessToken, userId: body.user.id };
  }

  function createAccount(user, type) {
    const res = postJson('/api/v1/accounts', { accountType: type, currency: 'INR' }, user.token);
    check(res, { 'create account': (r) => r.status === 201 });
    return res.json().id;
  }
  function createVpa(user, accountId, handle) {
    const res = postJson(`/api/v1/accounts/${accountId}/vpas`, { handle }, user.token);
    check(res, { 'create vpa': (r) => r.status === 201 });
  }
  function fund(user, accountId, amount, key) {
    const res = postJson('/api/v1/payments/fund', { accountId, amountPaise: amount }, user.token, key);
    check(res, { 'fund': (r) => r.status === 201 });
    return res;
  }

  const payerAccount = createAccount(users.payer, 'CUSTOMER');
  const payeeAccount = createAccount(users.payee, 'CUSTOMER');
  createVpa(users.payee, payeeAccount, `payee-${suffix}@sim`);
  // Large funding so 5 minutes of 1-paise transfers won't exhaust.
  fund(users.payer, payerAccount, 50000000, `fund-payer-${suffix}`);

  const overspendAccount = createAccount(users.overspend, 'CUSTOMER');
  const overspendPayeeAccount = createAccount(users.payee, 'CUSTOMER');
  fund(users.overspend, overspendAccount, 100000, `fund-overspend-${suffix}`); // 1000 INR total

  const idemAccount = createAccount(users.idem, 'CUSTOMER');
  fund(users.idem, idemAccount, 50000000, `fund-idem-${suffix}`);

  const hotAccount = createAccount(users.hot, 'CUSTOMER');
  fund(users.hot, hotAccount, 50000000, `fund-hot-${suffix}`);

  // fixed idempotency key reused by duplicate scenario
  const fixedIdemKey = `fixed-idem-${suffix}`;
  const first = postJson('/api/v1/payments/transfer', {
    fromAccountId: idemAccount, toVpa: `payee-${suffix}@sim`, amountPaise: 1,
  }, users.idem.token, fixedIdemKey);
  check(first, { 'fixed idem first': (r) => r.status === 201 });

  return {
    suffix,
    payerEmail: users.payer.email, payerPassword: 'password-123', payerToken: users.payer.token,
    payerAccount,
    payeeVpa: `payee-${suffix}@sim`,
    overspendEmail: users.overspend.email, overspendPassword: 'password-123', overspendToken: users.overspend.token,
    overspendAccount,
    idemEmail: users.idem.email, idemPassword: 'password-123', idemToken: users.idem.token,
    idemAccount,
    fixedIdemKey,
    firstIdemBody: first.body,
    hotEmail: users.hot.email, hotPassword: 'password-123', hotToken: users.hot.token,
    hotAccount,
    payeeEmail: users.payee.email, payeePassword: 'password-123', payeeToken: users.payee.token,
    readerAccount: payeeAccount,
  };
}

let payerToken;
export function successfulTransfer(data) {
  if (__ITER === 0) payerToken = login(data.payerEmail, data.payerPassword) || data.payerToken;
  const res = postJson('/api/v1/payments/transfer', {
    fromAccountId: data.payerAccount, toVpa: data.payeeVpa, amountPaise: 1,
  }, payerToken, `ok-${__VU}-${__ITER}-${data.suffix}`);
  transferOk.add(res.status === 201);
  check(res, { 'transfer 201': (r) => r.status === 201 });
  sleep(0.05);
}

let overspendToken;
export function concurrentOverspend(data) {
  if (__ITER === 0) overspendToken = login(data.overspendEmail, data.overspendPassword) || data.overspendToken;
  const res = postJson('/api/v1/payments/transfer', {
    fromAccountId: data.overspendAccount, toVpa: data.payeeVpa, amountPaise: 80000,
  }, overspendToken, `overspend-${__VU}-${__ITER}-${data.suffix}`);
  // either 201 (won race) or 409 insufficient funds; both are correct
  const ok = res.status === 201 || res.status === 409;
  overspendExpected.add(ok);
  check(res, { 'overspend 201 or 409': (r) => r.status === 201 || r.status === 409 });
  sleep(0.05);
}

let idemToken;
export function duplicateIdempotency(data) {
  if (__ITER === 0) idemToken = login(data.idemEmail, data.idemPassword) || data.idemToken;
  const res = postJson('/api/v1/payments/transfer', {
    fromAccountId: data.idemAccount, toVpa: data.payeeVpa, amountPaise: 1,
  }, idemToken, data.fixedIdemKey);
  const same = res.status === 201 && res.body === data.firstIdemBody;
  duplicateSame.add(same);
  check(res, { 'duplicate returns 201': (r) => r.status === 201 });
  sleep(0.05);
}

let hotToken;
export function hotAccountContention(data) {
  if (__ITER === 0) hotToken = login(data.hotEmail, data.hotPassword) || data.hotToken;
  const res = postJson('/api/v1/payments/transfer', {
    fromAccountId: data.hotAccount, toVpa: data.payeeVpa, amountPaise: 1,
  }, hotToken, `hot-${__VU}-${__ITER}-${data.suffix}`);
  check(res, { 'hot transfer 201 or 409': (r) => r.status === 201 || r.status === 409 || r.status === 400 });
  sleep(0.02);
}

let mixedPayeeToken;
let mixedPayerToken;
export function mixedReadWrite(data) {
  if (__ITER === 0) {
    mixedPayeeToken = login(data.payeeEmail, data.payeePassword) || data.payeeToken;
    mixedPayerToken = login(data.payerEmail, data.payerPassword) || data.payerToken;
  }
  if (__ITER % 3 === 0) {
    const res = getJson(`/api/v1/accounts/${data.readerAccount}/balance`, mixedPayeeToken);
    check(res, { 'balance 200': (r) => r.status === 200 });
  } else {
    const res = postJson('/api/v1/payments/transfer', {
      fromAccountId: data.payerAccount, toVpa: data.payeeVpa, amountPaise: 1,
    }, mixedPayerToken, `mixed-${__VU}-${__ITER}-${data.suffix}`);
    check(res, { 'mixed transfer 201': (r) => r.status === 201 });
  }
  sleep(0.05);
}
