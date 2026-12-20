import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, it } from "node:test";

import { layTieuDeTrang } from "../src/utils/tieuDeTrang.ts";

describe("Tên trang trên tab trình duyệt", () => {
  it("mọi route trong routes/index.tsx đều có tên riêng", () => {
    const nguon = readFileSync(new URL("../src/routes/index.tsx", import.meta.url), "utf8");
    const duongDan = [...nguon.matchAll(/path: "([^"]+)"/g)].map((m) => m[1]).filter((p) => p !== "/" && p !== "*");
    assert.ok(duongDan.length > 20);
    for (const p of duongDan) {
      const tieuDe = layTieuDeTrang(`/${p.replace(/:\w+/g, "abc")}`);
      assert.doesNotMatch(tieuDe, /Không tìm thấy/, p);
    }
  });

  it("trang chủ, dấu / cuối và đường dẫn lạ", () => {
    assert.match(layTieuDeTrang("/"), /^HomeFinder - /);
    assert.equal(layTieuDeTrang("/staff/login/"), "Đăng nhập nội bộ | HomeFinder");
    assert.equal(layTieuDeTrang("/khong-co"), "Không tìm thấy trang | HomeFinder");
  });
});
