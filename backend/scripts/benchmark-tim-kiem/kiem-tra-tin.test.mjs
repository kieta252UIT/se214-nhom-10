// Chạy: node --test kiem-tra-tin.test.mjs
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import test from 'node:test';
import { soThuTu, tinDuocCongKhai } from './kiem-tra-tin.mjs';

const md5 = (s) => createHash('md5').update(s).digest('hex');
const ma = (i) => md5('nfr-tin-' + i).replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, '$1-$2-$3-$4-$5');
const tin = (i) => ({ id: ma(i), tieuDe: `Căn hộ view sông số ${i}` });

test('tin đã duyệt của chủ hoạt động được chấp nhận', () => assert.equal(tinDuocCongKhai(tin(1), md5), true));

test('tin ẩn bị báo vi phạm', () => assert.equal(tinDuocCongKhai(tin(80), md5), false));

test('tin của chủ bị khóa bị báo vi phạm', () => assert.equal(tinDuocCongKhai(tin(44), md5), false));

test('tin của bộ seed khác được nhận ra, không coi là đúng bộ', () => {
  assert.equal(soThuTu({ id: ma(12), tieuDe: 'Căn hộ mã #12' }, md5), null);
  assert.equal(soThuTu({ id: ma(13), tieuDe: 'Căn hộ view sông số 12' }, md5), null);
});
