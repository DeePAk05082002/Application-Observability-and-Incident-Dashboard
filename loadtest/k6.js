import http from 'k6/http';
import { check, sleep } from 'k6';

// Usage: k6 run loadtest/k6.js
// Override target: k6 run -e GATEWAY_URL=http://localhost:8080 loadtest/k6.js
const BASE_URL = __ENV.GATEWAY_URL || 'http://localhost:8080';

export const options = {
  scenarios: {
    default: {
      executor: 'ramping-vus',
      startVUs: 1,
      stages: [
        { duration: '15s', target: 10 },
        { duration: '45s', target: 10 },
        { duration: '10s', target: 0 },
      ],
      gracefulRampDown: '5s',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500'],
    checks: ['rate>0.99'],
  },
};

export default function () {
  const orders = http.get(`${BASE_URL}/api/orders`);
  check(orders, {
    'orders status is 200': (r) => r.status === 200,
    'orders body is an array': (r) => Array.isArray(r.json()),
  });

  const order = http.get(`${BASE_URL}/api/orders/ord-1001`);
  check(order, {
    'order status is 200 or 404': (r) => r.status === 200 || r.status === 404,
  });

  const quantity = (__ITER % 3) + 1;
  const checkout = http.post(
    `${BASE_URL}/api/checkout`,
    JSON.stringify({ sku: 'sku-001', quantity }),
    { headers: { 'Content-Type': 'application/json' } },
  );
  check(checkout, {
    'checkout status is 200': (r) => r.status === 200,
    'checkout returned an order id': (r) => {
      const body = r.json();
      return body && typeof body.orderId === 'string' && body.orderId.startsWith('ord-');
    },
  });

  if (__ITER % 10 === 0) {
    const invalid = http.get(`${BASE_URL}/api/orders/does-not-exist`);
    check(invalid, {
      'unknown order status is 404': (r) => r.status === 404,
    });
  }

  sleep(0.3);
}
