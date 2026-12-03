import http from "k6/http";
import { check, sleep } from "k6";

export const options = {
  vus: 100,
  duration: "60s",
  thresholds: {
    http_req_duration: ["p(95)<2000"],
    http_req_failed: ["rate<0.05"],
  },
};

export default function () {
  const r = http.get(`${__ENV.BASE}/api/catalog/books?page=0&size=12`);
  check(r, { "статус 200": (x) => x.status === 200 });
  sleep(1);
}
