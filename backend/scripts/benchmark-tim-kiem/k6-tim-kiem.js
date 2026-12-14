// NFR-01 (TS1-067): 200 người dùng đồng thời, làm nóng 2 phút, đo 10 phút, P95 <= 400 ms.
// Chạy trên database đo đã nạp bằng seed-tim-kiem.sql:
//   k6 run -e BASE_URL=https://localhost:8443 --insecure-skip-tls-verify k6-tim-kiem.js
// Không nghỉ giữa các lượt, giống kịch bản NFR của Sprint 3.
import http from 'k6/http';
import { check } from 'k6';
import crypto from 'k6/crypto';
import exec from 'k6/execution';
import { soThuTu, tinDuocCongKhai } from './kiem-tra-tin.mjs';

const baseUrl = (__ENV.BASE_URL || '').replace(/\/$/, '');
if (!baseUrl) {
  throw new Error('Thiếu BASE_URL.');
}
const warmup = __ENV.WARMUP || '2m';
const measure = __ENV.MEASURE || '10m';

const cases = [
  {},
  { trang: 1 },
  { trang: 20 },
  { sapXep: 'moi_nhat' },
  { loaiGiaoDich: 'ban' },
  { loaiGiaoDich: 'cho_thue', loaiBds: 'phong_tro' },
  { loaiGiaoDich: 'ban', giaMin: '1000000000', giaMax: '5000000000' },
  { loaiGiaoDich: 'ban', cheDoGia: 'm2', giaMin: '10000000', giaMax: '80000000' },
  { loaiGiaoDich: 'cho_thue', giaMax: '20000000' },
  { dienTichMin: '50', dienTichMax: '120' },
  { tuKhoa: 'căn hộ view sông' },
  { tuKhoa: 'sổ hồng', loaiGiaoDich: 'ban' },
  { khuVuc: 'Đà Nẵng' },
  { khuVuc: 'Phường 7', loaiBds: 'nha_rieng' },
  { tuKhoa: 'nội thất', khuVuc: 'Hà Nội', dienTichMin: '60' },
  { nam: '10.70', bac: '10.75', tay: '106.60', dong: '106.68' },
];

export const options = {
  scenarios: {
    warmup: { executor: 'constant-vus', vus: 200, duration: warmup, gracefulStop: '0s' },
    measure: { executor: 'constant-vus', vus: 200, startTime: warmup, duration: measure, gracefulStop: '30s' },
  },
  thresholds: {
    'http_req_duration{scenario:measure}': ['p(95)<=400'],
    'http_req_failed{scenario:measure}': ['rate<0.01'],
    'checks{scenario:measure}': ['rate==1'],
  },
  summaryTrendStats: ['count', 'avg', 'med', 'p(95)', 'p(99)', 'max'],
};

const md5 = (s) => crypto.md5(s, 'hex');

// Kiểm đúng bộ dữ liệu trước khi đo, để nhầm seed không bị báo thành vi phạm BR-01.
export function setup() {
  const response = http.get(baseUrl + '/api/listings', { tags: { name: 'kiem-du-lieu' } });
  const tin = response.status === 200 ? response.json().tuNhien.noiDung : [];
  if (!tin.length || tin.some((t) => soThuTu(t, md5) === null)) {
    exec.test.abort('Database không chứa bộ seed-tim-kiem.sql (HTTP ' + response.status + '). Bộ nghiệm thu nằm ở scripts/nfr/.');
  }
}

export default function () {
  const params = cases[exec.scenario.iterationInTest % cases.length];
  const query = Object.entries(params)
    .map(([k, v]) => encodeURIComponent(k) + '=' + encodeURIComponent(v))
    .join('&');
  const response = http.get(baseUrl + '/api/listings' + (query ? '?' + query : ''), { tags: { name: 'search' } });
  let body = null;
  try {
    body = response.json();
  } catch (_) {
    body = null;
  }
  const ok = response.status === 200 && body && body.tuNhien && Array.isArray(body.taiTro);
  check(response, {
    'status 200 đủ hai khu': () => ok,
    'BR-01: chỉ tin đã duyệt của chủ hoạt động': () =>
      ok && body.tuNhien.noiDung.concat(body.taiTro).every((t) => tinDuocCongKhai(t, md5)),
    'BR-06: tài trợ tối đa 5, không lẫn khu tự nhiên': () =>
      ok && body.taiTro.length <= 5
        && !body.taiTro.some((t) => body.tuNhien.noiDung.some((n) => n.id === t.id)),
  });
}
