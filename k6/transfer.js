import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
  vus: 10,
  duration: '20s',
};

const BASE = __ENV.BASE_URL || 'http://host.docker.internal:8080';
const TOKEN = __ENV.TOKEN;
const FROM = __ENV.FROM_ACCOUNT;
const TO_VPA = __ENV.TO_VPA;

export default function () {
  const payload = JSON.stringify({ fromAccountId: FROM, toVpa: TO_VPA, amountPaise: 1 });
  const params = { headers: { 'Content-Type': 'application/json', 'Authorization': `Bearer ${TOKEN}`, 'Idempotency-Key': `${__VU}-${__ITER}-${Date.now()}` } };
  const res = http.post(`${BASE}/api/v1/payments/transfer`, payload, params);
  check(res, { 'status 201': (r) => r.status === 201 });
  sleep(0.1);
}
