import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import exec from 'k6/execution';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

const holds201 = new Counter('holds_201');
const conflicts409 = new Counter('conflicts_409');
const errorsOther = new Counter('errors_other');

http.setResponseCallback(http.expectedStatuses(201, 409));

export const options = {
  setupTimeout: '120s',
  scenarios: {
    seat_stampede: {
      executor: 'per-vu-iterations',
      vus: 100,
      iterations: 1,
      maxDuration: '60s',
    },
  },
  thresholds: {
    http_req_failed: ['rate==0'],
  },
};

export function setup() {
  const runTag = Date.now();
  const tokens = [];
  for (let i = 0; i < 100; i++) {
    const signupRes = http.post(
      `${BASE_URL}/api/v1/auth/signup`,
      JSON.stringify({
        name: `Stampede User ${i}`,
        email: `stampede-${runTag}-${i}@bench.local`,
        password: 'BenchPass@123',
      }),
      {
        headers: { 'Content-Type': 'application/json' },
        responseCallback: http.expectedStatuses(201),
      }
    );
    if (signupRes.status !== 201) {
      throw new Error(`Signup failed at i=${i}: ${signupRes.status} ${signupRes.body}`);
    }
    tokens.push(signupRes.json('accessToken'));
  }

  const mapRes = http.get(`${BASE_URL}/api/v1/shows/1/seats`, {
    responseCallback: http.expectedStatuses(200),
  });
  if (mapRes.status !== 200) {
    throw new Error(`Seat map load failed: ${mapRes.status}`);
  }
  const availableSeat = mapRes.json('seats').find((s) => s.status === 'AVAILABLE');
  if (!availableSeat) {
    throw new Error('No AVAILABLE seat found on Show 1');
  }

  return {
    runTag,
    tokens,
    targetSeatId: availableSeat.showSeatId,
  };
}

export default function (data) {
  const idx = exec.vu.idInTest - 1;
  const token = data.tokens[idx];

  const res = http.post(
    `${BASE_URL}/api/v1/bookings/hold`,
    JSON.stringify({
      showId: 1,
      showSeatIds: [data.targetSeatId],
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
        'Idempotency-Key': `stampede-${data.runTag}-${idx}`,
      },
    }
  );

  if (res.status === 201) holds201.add(1);
  else if (res.status === 409) conflicts409.add(1);
  else errorsOther.add(1);

  check(res, {
    'status is 201 or 409': (r) => r.status === 201 || r.status === 409,
  });
}
