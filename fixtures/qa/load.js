import http from 'k6/http';
import { check } from 'k6';

// Fixed owned-fixture contract. No caller-supplied URLs, scripts, cloud outputs or redirects.
export const options = {
  scenarios: { owned: { executor:'constant-arrival-rate', rate:10, timeUnit:'1s', duration:'5s', preAllocatedVUs:2, maxVUs:2, gracefulStop:'2s' } },
  thresholds: { http_req_duration:['p(95)<1000'], http_req_failed:['rate==0'], checks:['rate==1'], dropped_iterations:['count==0'] },
  maxRedirects:0, discardResponseBodies:true,
};
export default function () {
  const response=http.get('http://fixture:8080/state',{timeout:'2s'});
  check(response,{'owned state HTTP 200':r=>r.status===200});
}
export function handleSummary(data) { return { '/tmp/k6-summary.json':JSON.stringify(data) }; }
