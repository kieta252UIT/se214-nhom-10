import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { JSDOM } from "jsdom";
import { act, createElement as h } from "react";
import { createServer } from "vite";

// Mỗi tệp node:test chạy trong tiến trình riêng. Kết xuất các trang React trong jsdom.
const dom = new JSDOM("<div id='root'></div>", { url: "https://web.example.test" });
const { window } = dom;
const { document } = window;
const container = document.getElementById("root");
Object.assign(globalThis, { window, document, IS_REACT_ACT_ENVIRONMENT: true });
const { createRoot } = await import("react-dom/client");
const { MemoryRouter, Route, Routes } = await import("react-router");

async function app(apiUrl) {
  const server = await createServer({
    server: { middlewareMode: true, hmr: false, ws: false, watch: null },
    optimizeDeps: { noDiscovery: true, include: [] },
    appType: "custom",
    envFile: false,
    define: {
      "import.meta.env.VITE_API_URL": JSON.stringify(apiUrl),
      "import.meta.env.VITE_API_BASE_URL": '""',
    },
  });
  const load = path => server.ssrLoadModule("/src/" + path);
  const { default: api, setCsrfToken } = await load("services/api.ts");
  setCsrfToken("test");
  const { useAuthStore } = await load("stores/useAuthStore.ts");
  useAuthStore.setState({ role: "nguoi_dung", isAuthenticated: true, isLoading: false, user: { id: "user" } });
  const { useToastStore } = await load("stores/useToastStore.ts");
  const messages = [];
  useToastStore.setState({ showToast: toast => messages.push(toast.message) });

  async function mount(t, path, entry, respond, props = {}) {
    messages.length = 0;
    const Component = (await load(path + ".tsx"))[path.split("/").at(-1)];
    const root = createRoot(container);
    t.after(() => act(async () => root.unmount()));
    api.defaults.adapter = async config => {
      const data = await respond(config.url, config.params);
      return { status: 200, headers: {}, config, data };
    };
    await act(async () => {
      root.render(h(MemoryRouter, { initialEntries: [entry] },
        h(Routes, null, h(Route, { path: path.endsWith("PropertyDetailPage") ? "/tin-dang/:id" : "*",
          element: h(Component, props) }))));
    });
  }
  return { mount, messages, close: () => server.close() };
}

let local;
before(async () => { local = await app(""); });
after(async () => {
  await local.close();
  window.close();
});
const find = selector => container.querySelector(selector);
const click = element => act(async () => element.click());
const finish = (request, value) => act(async () => request.resolve(value));
const fail = request => act(async () => request.reject(new Error("Lỗi yêu cầu cũ")));

function quote(id) {
  return {
    tinId: id, duDieuKienMua: true, soDuHienTaiVnd: id === "B" ? 125000 : 0,
    cacGoiHoTro: [{ maGoi: "GOI_7_NGAY", tenGoi: "Gói " + id, thoiLuongNgay: 7, giaVnd: 73000 }],
  };
}

for (const order of ["B trước A", "B trước A lỗi", "A khi B còn chờ", "A lỗi khi B còn chờ"]) {
  test("Báo giá giữ đúng tin sau khi đóng rồi mở hộp thoại · " + order, async t => {
    const a = Promise.withResolvers();
    const b = Promise.withResolvers();
    const seen = new Set();
    await local.mount(t, "pages/user/MyPropertiesPage", "/quan-ly-tin", url => {
      if (url === "/me/listings") return ["A", "B"].map(id => ({
        id, trangThai: "da_duyet", tieuDe: "Tin " + id, anhIds: [], giaGoc: 100000,
      }));
      const id = url.split("/")[2];
      // Lượt đầu tải trạng thái gói cho các thẻ trong danh sách.
      if (seen.has(id)) return (id === "A" ? a : b).promise;
      seen.add(id);
      return quote(id);
    });
    const buttons = container.querySelectorAll(".boost-btn");
    await click(buttons[0]);
    await click(find(".mp-boost-close"));
    await click(buttons[1]);
    if (order === "A khi B còn chờ") {
      await finish(a, quote("A"));
      assert.match(find(".mp-boost-modal").textContent, /Đang lấy báo giá/);
    }
    if (order === "A lỗi khi B còn chờ") {
      await fail(a);
      assert.match(find(".mp-boost-modal").textContent, /Đang lấy báo giá/);
    }
    await finish(b, quote("B"));
    if (order === "B trước A") await finish(a, quote("A"));
    if (order === "B trước A lỗi") await fail(a);
    const modal = find(".mp-boost-modal").textContent;
    assert.match(modal, /Tin B/);
    assert.match(modal, /Gói B/);
    assert.match(modal, /73\.000/);
    assert.match(modal, /125\.000/);
    assert.doesNotMatch(modal, /Lỗi yêu cầu cũ|Không thể tải|không có gói/i);
  });
}

const queues = [
  { name: "Báo cáo", path: "pages/kdv/ReportHandlingPage", api: "/moderation/reports",
    entry: "/kdv/bao-cao?openId=R2", pending: "cho_xu_ly", done: "da_bac_bo" },
  { name: "Khiếu nại", path: "pages/admin/ComplaintResolutionPage", api: "/admin/complaints",
    entry: "/admin/khieu-nai?tab=cho_giai_quyet&openId=R2", pending: "cho_giai_quyet", done: "da_tu_choi" },
];
const ticket = (id, trangThai) => ({
  id, trangThai, tinId: "Tin-" + id, nguoiGuiId: "User-" + id, lyDo: "Yêu cầu " + id,
  anhBangChung: [], lichSuPhieuLienQuan: [], phienBanDaDuyetId: "version",
});

for (const queue of queues) {
  const { name, path, api, entry, pending, done } = queue;
  test(name + " · không có liên kết vẫn tự chọn dòng đầu", async t => {
    await local.mount(t, path, entry.split("?")[0], url => url === api
      ? { noiDung: [ticket("R1", pending)], tongSo: 1 }
      : ticket("R1", pending));
    assert.match(find(".selected-row").textContent, /R1/);
    assert.ok(find("textarea"));
  });

  test(name + " · phân trang và đổi bộ lọc giải phóng lựa chọn từ liên kết", async t => {
    await local.mount(t, path, entry, (url, params) => {
      if (url !== api) return ticket(url.split("/").at(-1), pending);
      return { noiDung: [ticket(params.trang ? "R3" : "R1", pending)], tongSo: 60 };
    });
    assert.ok(!find(".selected-row"));
    await click([...container.querySelectorAll("button")].find(el => el.textContent.includes("Trang sau")));
    assert.match(find(".selected-row").textContent, /R3/);
    await click(find(".staff-subtab-btn:not(.active)"));
    assert.match(find(".selected-row").textContent, /R1/);
  });

  for (const listFirst of [true, false]) {
    for (const scenario of ["khác trang", "đã xử lý", "không đọc được", "cùng trang"]) {
      test(name + " · R2 " + scenario + (listFirst ? " · danh sách trước" : " · chi tiết trước"), async t => {
        const list = Promise.withResolvers();
        const detail = Promise.withResolvers();
        const requests = [];
        await local.mount(t, path, entry, url => {
          if (url === api) return list.promise;
          const id = url.split("/").at(-1);
          requests.push(id);
          return id === "R2" ? detail.promise : ticket(id, pending);
        });
        const ids = scenario === "cùng trang" ? ["R1", "R2"] : ["R1", "R3"];
        const sendList = () => finish(list, { noiDung: ids.map(id => ticket(id, pending)), tongSo: 2 });
        if (listFirst) await sendList();
        if (scenario === "không đọc được") await fail(detail);
        else await finish(detail, ticket("R2", scenario === "đã xử lý" ? done : pending));

        if (scenario === "khác trang") {
          const field = find("textarea");
          const setter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, "value").set;
          await act(async () => {
            setter.call(field, "Chỉ dùng cho phiếu R2");
            field.dispatchEvent(new window.Event("input", { bubbles: true }));
          });
        }
        if (!listFirst) await sendList();
        assert.deepEqual(requests, ["R2"]);
        const selected = find(".selected-row");
        if (scenario === "cùng trang") assert.match(selected.textContent, /R2/);
        else assert.ok(!selected);
        if (scenario === "không đọc được") {
          assert.ok(!find("textarea"));
          assert.ok(local.messages.length || find('[role="alert"]'));
        } else {
          assert.match(find(".staff-split-grid > :last-child").textContent, /R2/);
          if (scenario === "đã xử lý") {
            assert.ok(!find("textarea"));
            assert.ok(local.messages.some(message => message.includes("rời hàng chờ")));
          }
        }
        if (scenario === "khác trang") {
          assert.equal(find("textarea").value, "Chỉ dùng cho phiếu R2");
          await click(find("tbody tr"));
          assert.deepEqual(requests, ["R2", "R1"]);
          assert.equal(find("textarea").value, "");
        }
      });
    }
  }
}

test("Khiếu nại · nút thử lại sau lỗi mở đúng phiếu từ liên kết", async t => {
  const { path, api, entry, pending } = queues[1];
  const calls = [];
  await local.mount(t, path, entry, url => {
    if (url === api) return { noiDung: [ticket("R1", pending)], tongSo: 1 };
    calls.push(url);
    if (calls.length === 1) throw new Error("Chưa đọc được phiếu");
    return ticket("R2", pending);
  });
  await click([...container.querySelectorAll("button")].find(el => el.textContent.includes("Thử tải lại chi tiết")));
  assert.deepEqual(calls, [api + "/R2", api + "/R2"]);
  assert.ok(find("textarea"));
  assert.ok(!find(".selected-row"));
});

const listing = {
  id: "tin", tieuDe: "Tin xem trước", anhIds: ["anh-1"], giaGoc: 1000000, dienTichM2: 50,
  loaiGiaoDich: "ban", loaiBds: "can_ho", donViGia: "vnd_tong", trangThai: "cho_kiem_duyet",
  diaChi: "Phường Bến Thành", khuVuc: "TP. Hồ Chí Minh", viDo: "", kinhDo: "",
};
for (const remote of [false, true]) {
  const base = remote ? "https://api.example.test/api" : "/api";
  test("Ảnh tin dùng đúng API " + base, async t => {
    const server = remote ? await app(base + "/") : local;
    if (remote) t.after(server.close);
    const expected = base + "/images/anh-1/content";
    await t.test("Xem trước tin của tôi", async child => {
      await server.mount(child, "pages/public/PropertyDetailPage",
        { pathname: "/tin-dang/tin", state: { previewMyListingId: "tin" } }, () => listing);
      assert.equal(find(".pdp-main-image").getAttribute("src"), expected);
    });
    await t.test("Xem trước tin không có ảnh vẫn giữ ảnh thay thế nội bộ", async child => {
      await server.mount(child, "pages/public/PropertyDetailPage",
        { pathname: "/tin-dang/tin", state: { previewMyListingId: "tin" } }, () => ({ ...listing, anhIds: [] }));
      assert.equal(find(".pdp-main-image").getAttribute("src"), "/no-photo.svg");
    });
    await t.test("Sửa tin và giữ ảnh xem trước cục bộ", async child => {
      const upload = Promise.withResolvers();
      await server.mount(child, "components/user/UploadPropertyForm", "/dang-tin", () => upload.promise,
        { initialData: { id: "tin", rawPayload: listing } });
      assert.equal(find(".upload-thumb img").getAttribute("src"), expected);
      const input = find('input[type="file"]');
      const image = new File(["image"], "tin.jpg", { type: "image/jpeg" });
      Object.defineProperty(input, "files", { value: [image] });
      await act(async () => input.dispatchEvent(new window.Event("change", { bubbles: true })));
      const preview = find(".upload-thumb:last-child img").getAttribute("src");
      assert.match(preview, /^blob:/);
      await finish(upload, { id: "anh-2", duongDanDoc: "/api/images/anh-2/content" });
      assert.equal(find(".upload-thumb:last-child img").getAttribute("src"), base + "/images/anh-2/content");
      URL.revokeObjectURL(preview);
    });
  });
}
