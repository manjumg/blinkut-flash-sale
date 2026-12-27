import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
export const options = { vus: 200, duration: '30s', thresholds: { http_req_failed: ['rate<0.05'], http_req_duration: ['p(95)<1000'] } };
const base = __ENV.BASE_URL || 'http://localhost:8080';
const oversell = new Counter('oversell_count');
export function setup() {
  const r = http.post(`${base}/api/eval/setup`, JSON.stringify({store_id:'s1',product_id:'p1',stock:50,users:200}), {headers:{'Content-Type':'application/json'}});
  check(r, {'seed ok': x => x.status === 200});
}
export default function () {
  const r = http.post(`${base}/api/cart/reserve`, JSON.stringify({store_id:'s1',product_id:'p1',qty:1}), {headers:{'Content-Type':'application/json'}});
  check(r, {'reserve accepted or sold out': x => x.status === 200 || x.status === 409});
  if (r.status !== 200 && r.status !== 409) oversell.add(1);
}
