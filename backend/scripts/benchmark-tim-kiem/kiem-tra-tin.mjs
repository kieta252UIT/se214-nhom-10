// Quy tắc của đúng bộ seed-tim-kiem.sql. md5(chuỗi) -> hex được truyền vào để chạy được cả trong k6 lẫn Node.

// Số thứ tự của tin trong bộ seed này, hoặc null nếu tin không thuộc bộ: mã và tiêu đề phải cùng một số.
export function soThuTu(tin, md5) {
  const khop = / số (\d+)$/.exec(tin.tieuDe || '');
  if (!khop) return null;
  const ma = md5('nfr-tin-' + khop[1]).replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, '$1-$2-$3-$4-$5');
  return tin.id === ma ? Number(khop[1]) : null;
}

// BR-01: tin đã duyệt của chủ đang hoạt động.
export function tinDuocCongKhai(tin, md5) {
  const i = soThuTu(tin, md5);
  if (i === null) return false;
  const chu = 6 + (i % 995);
  return i % 100 < 80 && chu % 50 !== 0;
}
