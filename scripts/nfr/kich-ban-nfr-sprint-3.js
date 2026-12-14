/**
 * SE214 Sprint 3 (S3-13 / S3-14) - Kich ban k6 do NFR-01 (Tim kiem) va NFR-03 (Goi y)
 *
 * Tham so moi truong bat buoc:
 *   S3_NFR      : '01' (GET /api/listings, 200 VUs, P95 <= 400ms)
 *              hoac '03' (GET /api/recommendations, 100 req/s, P95 <= 600ms, dropped_iterations == 0)
 *   S3_BASE_URL : URL goc cua moi truong tai (vd: https://localhost)
 *   S3_INPUTS   : Duong dan tep JSON dau vao (sao tu inputs-nfr-sprint-3.example.json)
 *
 * Tham so tuy chon:
 *   S3_INSECURE_TLS     : 'true' de bo qua verify TLS cho chung chi noi bo Caddy https://localhost
 *   S3_SESSION_COOKIE   : Ten cookie phien (mac dinh '__Host-se214_session')
 *   S3_WARMUP_DURATION  : Mac dinh '2m' (CHI doi khi dry-run; do chinh thuc bat buoc '2m')
 *   S3_MEASURE_DURATION : Mac dinh '10m' (CHI doi khi dry-run; do chinh thuc bat buoc '10m')
 *   S3_VUS              : Mac dinh 200 cho NFR-01
 *   S3_RATE             : Mac dinh 100 req/s cho NFR-03
 */

import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';

const caseNumber = __ENV.S3_NFR;
const baseUrl = (__ENV.S3_BASE_URL || '').replace(/\/$/, '');
const inputsPath = __ENV.S3_INPUTS || '';
const sessionCookieName = __ENV.S3_SESSION_COOKIE || '__Host-se214_session';
const insecureTls = String(__ENV.S3_INSECURE_TLS || '').toLowerCase() === 'true';

if (!['01', '03'].includes(caseNumber) || !baseUrl || !inputsPath) {
  throw new Error('Can thiet lap S3_NFR (01 hoac 03), S3_BASE_URL va S3_INPUTS.');
}

const inputs = JSON.parse(open(inputsPath));
const isSearch = caseNumber === '01';
const cases = isSearch ? inputs.search : inputs.recommendations;

if (!Array.isArray(cases) || cases.length === 0) {
  throw new Error('Danh sach ca thu tuong ung trong S3_INPUTS dang rong hoac bi thieu.');
}

for (const input of cases) {
  if (!input.params || typeof input.params !== 'object') {
    throw new Error('Moi ca dau vao phai co doi tuong params.');
  }
}

if (!isSearch) {
  const contexts = new Set();
  for (const input of cases) {
    if (!['khach', 'nguoi_moi', 'co_lich_su'].includes(input.context)) {
      throw new Error(`Ngu canh goi y khong hop le: ${input.context}`);
    }
    const hasLat = input.params.viDo !== undefined;
    const hasLon = input.params.kinhDo !== undefined;
    if (hasLat !== hasLon) {
      throw new Error('Phai truyen ca viDo va kinhDo hoac bo trong ca hai.');
    }
    contexts.add(`${input.context}:${hasLat}`);
    const sessionEnvs = input.sessionCookieEnvs || [];
    for (const envKey of sessionEnvs) {
      if (!__ENV[envKey]) {
        throw new Error(`Thieu bien moi truong cookie phien thu: ${envKey}`);
      }
    }
    if (input.context !== 'khach' && sessionEnvs.length === 0) {
      throw new Error(`Ngu canh ${input.context} bat buoc co sessionCookieEnvs.`);
    }
    if (input.context === 'khach' && sessionEnvs.length > 0) {
      throw new Error('Ngu canh khach khong duoc khai bao sessionCookieEnvs.');
    }
  }
  if (contexts.size !== 6) {
    throw new Error('NFR-03 phai bao phu du 6 to hop: (khach, nguoi_moi, co_lich_su) x (co/khong GPS).');
  }
}

const warmupDuration = __ENV.S3_WARMUP_DURATION || '2m';
const measureDuration = __ENV.S3_MEASURE_DURATION || '10m';
const vus = Number(__ENV.S3_VUS || '200');
const rate = Number(__ENV.S3_RATE || '100');
const preAllocatedVUs = Number(__ENV.S3_PREALLOCATED_VUS || String(Math.max(100, rate)));
const maxVUs = Number(__ENV.S3_MAX_VUS || String(Math.max(300, rate * 3)));

const executor = isSearch
  ? { executor: 'constant-vus', vus }
  : {
      executor: 'constant-arrival-rate',
      rate,
      timeUnit: '1s',
      preAllocatedVUs,
      maxVUs,
    };

const p95Limit = isSearch ? 400 : 600;

export const options = {
  insecureSkipTLSVerify: insecureTls,
  scenarios: {
    warmup: {
      ...executor,
      duration: warmupDuration,
      gracefulStop: '0s',
      tags: { phase: 'warmup' },
    },
    measure: {
      ...executor,
      startTime: warmupDuration,
      duration: measureDuration,
      gracefulStop: '30s',
      tags: { phase: 'measure' },
    },
  },
  thresholds: {
    'http_req_duration{scenario:measure}': [`p(95)<=${p95Limit}`],
    'checks{scenario:measure}': ['rate==1'],
    ...(isSearch ? {} : { 'dropped_iterations{scenario:measure}': ['count==0'] }),
  },
  summaryTrendStats: ['count', 'avg', 'min', 'p(50)', 'p(95)', 'p(99)', 'max'],
};

function queryString(params) {
  return Object.entries(params)
    .filter(([, value]) => value !== undefined && value !== null && value !== '')
    .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(value)}`)
    .join('&');
}

function expectedNguCanh(input) {
  const hasGps = input.params.viDo !== undefined && input.params.kinhDo !== undefined;
  if (input.context === 'khach') {
    return hasGps ? 'C2_KHACH_CO_GPS' : 'C1_KHACH_KHONG_GPS';
  }
  return hasGps ? 'C4_NGUOI_DUNG_CO_GPS' : 'C3_NGUOI_DUNG_KHONG_GPS';
}

function hasNoOverlap(listA, listB, idField) {
  if (!Array.isArray(listA) || !Array.isArray(listB)) {
    return false;
  }
  const idsA = new Set();
  for (const item of listA) {
    if (item && item[idField] !== undefined && item[idField] !== null) {
      idsA.add(String(item[idField]));
    }
  }
  for (const item of listB) {
    if (item && item[idField] !== undefined && item[idField] !== null && idsA.has(String(item[idField]))) {
      return false;
    }
  }
  return true;
}

export default function () {
  const iteration = exec.scenario.iterationInTest;
  const input = cases[iteration % cases.length];
  const sessions = input.sessionCookieEnvs || [];
  const session = sessions.length
    ? __ENV[sessions[Math.floor(iteration / cases.length) % sessions.length]]
    : null;

  const qs = queryString(input.params);
  const endpoint = isSearch ? '/api/listings' : '/api/recommendations';
  const url = `${baseUrl}${endpoint}${qs ? '?' + qs : ''}`;
  const headers = session ? { Cookie: `${sessionCookieName}=${session}` } : {};

  const response = http.get(url, {
    headers,
    tags: {
      name: isSearch ? 'search' : 'recommendations',
      ...(isSearch ? {} : { context: input.context }),
    },
  });

  let body = null;
  try {
    body = response.json();
  } catch (_) {
    body = null;
  }

  if (isSearch) {
    // Khop DTO KetQuaTimKiem.java: { tuNhien: { noiDung, trang, kichThuoc, tongSo }, taiTro: [...], thoiDiemTruyVan }
    check(response, {
      'status 200': (r) => r.status === 200,
      'co du khu tuNhien va taiTro (KetQuaTimKiem)': () =>
        body !== null &&
        body.tuNhien !== null &&
        typeof body.tuNhien === 'object' &&
        Array.isArray(body.tuNhien.noiDung) &&
        typeof body.tuNhien.tongSo === 'number' &&
        Array.isArray(body.taiTro) &&
        body.taiTro.length <= 5,
      'BR-06 khong trung tin giua tuNhien va taiTro': () =>
        body !== null &&
        body.tuNhien !== null &&
        hasNoOverlap(body.tuNhien.noiDung, body.taiTro, 'id'),
    });
  } else {
    // Khop DTO GoiYResponse.java: { goiYTuNhien: [...], duocTaiTro: [...], nguCanh, dungViTriMacDinh, tongSoTuNhien, tongSoTaiTro }
    const expectedCtx = expectedNguCanh(input);
    check(response, {
      'status 200': (r) => r.status === 200,
      'co du khu goiYTuNhien va duocTaiTro (GoiYResponse)': () =>
        body !== null &&
        Array.isArray(body.goiYTuNhien) &&
        Array.isArray(body.duocTaiTro) &&
        body.duocTaiTro.length <= 5 &&
        typeof body.tongSoTuNhien === 'number' &&
        typeof body.tongSoTaiTro === 'number',
      'BR-06 khong trung tin giua goiYTuNhien va duocTaiTro': () =>
        body !== null && hasNoOverlap(body.goiYTuNhien, body.duocTaiTro, 'tinId'),
      'nguCanh dung voi nguoi dung va GPS': () =>
        body !== null && body.nguCanh === expectedCtx,
    });
  }
}
