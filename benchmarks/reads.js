import http from 'k6/http';
import { check } from 'k6';
import { Trend } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

const seatmapLatency = new Trend('seatmap_duration_ms', true);
const citiesLatency = new Trend('cities_duration_ms', true);

export const options = {
  setupTimeout: '30s',
  scenarios: {
    cached_reads: {
      executor: 'constant-vus',
      vus: 50,
      duration: '20s',
    },
  },
  thresholds: {
    http_req_failed: ['rate==0'],
  },
};

export function setup() {
  http.get(`${BASE_URL}/api/v1/cities`);
  http.get(`${BASE_URL}/api/v1/shows/1/seats`);
}

export default function () {
  if (Math.random() < 0.7) {
    const res = http.get(`${BASE_URL}/api/v1/shows/1/seats`, {
      tags: { endpoint: 'seatmap' },
    });
    seatmapLatency.add(res.timings.duration);
    check(res, {
      'seatmap status 200': (r) => r.status === 200,
    });
  } else {
    const res = http.get(`${BASE_URL}/api/v1/cities`, {
      tags: { endpoint: 'cities' },
    });
    citiesLatency.add(res.timings.duration);
    check(res, {
      'cities status 200': (r) => r.status === 200,
    });
  }
}
