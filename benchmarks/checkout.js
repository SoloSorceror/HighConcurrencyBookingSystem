import http from 'k6/http';
import { check } from 'k6';
import { Counter, Trend } from 'k6/metrics';
import exec from 'k6/execution';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

const holdDuration = new Trend('hold_duration_ms', true);
const payDuration = new Trend('pay_duration_ms', true);
const checkoutsConfirmed = new Counter('checkouts_confirmed');
const checkoutErrors = new Counter('checkout_errors');

export const options = {
  setupTimeout: '120s',
  scenarios: {
    distinct_checkout: {
      executor: 'shared-iterations',
      vus: 20,
      iterations: 200,
      maxDuration: '120s',
    },
  },
  thresholds: {
    http_req_failed: ['rate==0'],
  },
};

export function setup() {
  const runTag = Date.now();

  const loginRes = http.post(
    `${BASE_URL}/api/v1/auth/login`,
    JSON.stringify({
      email: 'admin@ticketbooking.com',
      password: 'Admin@123',
    }),
    { headers: { 'Content-Type': 'application/json' } }
  );
  if (loginRes.status !== 200) {
    throw new Error(`Admin login failed: ${loginRes.status} ${loginRes.body}`);
  }
  const adminToken = loginRes.json('accessToken');
  const adminHeaders = {
    'Content-Type': 'application/json',
    Authorization: `Bearer ${adminToken}`,
  };

  const rows = [
    { rowLabel: 'A', seatCount: 20, seatType: 'REGULAR' },
    { rowLabel: 'B', seatCount: 20, seatType: 'REGULAR' },
    { rowLabel: 'C', seatCount: 20, seatType: 'REGULAR' },
    { rowLabel: 'D', seatCount: 20, seatType: 'REGULAR' },
    { rowLabel: 'E', seatCount: 20, seatType: 'REGULAR' },
    { rowLabel: 'F', seatCount: 20, seatType: 'PREMIUM' },
    { rowLabel: 'G', seatCount: 20, seatType: 'PREMIUM' },
    { rowLabel: 'H', seatCount: 20, seatType: 'PREMIUM' },
    { rowLabel: 'I', seatCount: 20, seatType: 'RECLINER' },
    { rowLabel: 'J', seatCount: 20, seatType: 'RECLINER' },
  ];

  const screenRes = http.post(
    `${BASE_URL}/api/v1/admin/screens`,
    JSON.stringify({
      theatreId: 1,
      name: `Bench Screen ${runTag}`,
      rows,
    }),
    { headers: adminHeaders }
  );
  if (screenRes.status !== 201) {
    throw new Error(`Create screen failed: ${screenRes.status} ${screenRes.body}`);
  }
  const screenId = screenRes.json('id');

  const startIso = new Date(Date.now() + 3 * 86400 * 1000).toISOString();
  const showRes = http.post(
    `${BASE_URL}/api/v1/admin/shows`,
    JSON.stringify({
      movieId: 1,
      screenId,
      startTime: startIso,
      regularPrice: 250.0,
      premiumPrice: 400.0,
      reclinerPrice: 650.0,
    }),
    { headers: adminHeaders }
  );
  if (showRes.status !== 201) {
    throw new Error(`Create show failed: ${showRes.status} ${showRes.body}`);
  }
  const showId = showRes.json('id');

  const mapRes = http.get(`${BASE_URL}/api/v1/shows/${showId}/seats`);
  if (mapRes.status !== 200) {
    throw new Error(`Fetch show seats failed: ${mapRes.status}`);
  }
  const seatIds = mapRes.json('seats').map((s) => s.showSeatId);
  if (seatIds.length < 200) {
    throw new Error(`Expected 200 seats, got ${seatIds.length}`);
  }

  const tokens = [];
  for (let i = 0; i < 200; i++) {
    const signupRes = http.post(
      `${BASE_URL}/api/v1/auth/signup`,
      JSON.stringify({
        name: `Checkout User ${i}`,
        email: `checkout-${runTag}-${i}@bench.local`,
        password: 'BenchPass@123',
      }),
      { headers: { 'Content-Type': 'application/json' } }
    );
    if (signupRes.status !== 201) {
      throw new Error(`Signup failed at i=${i}: ${signupRes.status}`);
    }
    tokens.push(signupRes.json('accessToken'));
  }

  return { runTag, showId, seatIds, tokens };
}

export default function (data) {
  const idx = exec.scenario.iterationInTest;
  const token = data.tokens[idx];
  const seatId = data.seatIds[idx];

  const holdRes = http.post(
    `${BASE_URL}/api/v1/bookings/hold`,
    JSON.stringify({
      showId: data.showId,
      showSeatIds: [seatId],
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
        'Idempotency-Key': `bench-hold-${data.runTag}-${idx}`,
      },
    }
  );
  holdDuration.add(holdRes.timings.duration);

  const holdOk = check(holdRes, {
    'hold 201': (r) => r.status === 201,
  });
  if (!holdOk) {
    checkoutErrors.add(1);
    return;
  }

  const bookingId = holdRes.json('bookingId');

  const payRes = http.post(
    `${BASE_URL}/api/v1/bookings/${bookingId}/pay`,
    JSON.stringify({
      provider: 'MOCK_UPI',
      testScenario: 'SUCCESS',
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
        'Idempotency-Key': `bench-pay-${data.runTag}-${idx}`,
      },
    }
  );
  payDuration.add(payRes.timings.duration);

  const payOk = check(payRes, {
    'pay 200 CONFIRMED': (r) => r.status === 200 && r.json('status') === 'CONFIRMED',
  });
  if (payOk) {
    checkoutsConfirmed.add(1);
  } else {
    checkoutErrors.add(1);
  }
}
