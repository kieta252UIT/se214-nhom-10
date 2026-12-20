"""S3-16: Kiểm thử E2E Playwright cho bảo mật (URL ảnh/bằng chứng, RBAC 403/401, thu hồi phiên,
Cookie/CSRF) và giao diện Desktop (1366x900) / Mobile (390x844) kèm ảnh chụp, trên Chromium và Firefox.

Ngoài mở trang và chụp ảnh, kịch bản còn thao tác trên giao diện: nạp ví và đếm ngược 5 phút, gửi và gửi lại
khiếu nại, Admin từ chối phiếu, chạy đối soát thủ công, khóa tài khoản thu hồi hai phiên (Z04), bỏ lưu tin ở
trang sau (F01), hộp Báo cáo bằng bàn phím và chuông thông báo (F02).

Cách gọi: python s316.py <desktop|mobile> [chromium|firefox]

Chạy qua S316SecurityDesktopMobileE2E (hoặc scripts/e2e/run-s3-16-e2e.ps1) để cấp DB & phiên thử riêng.
Đọc 1 dòng JSON fixture từ stdin.
"""
import base64
import json
import os
import re
import sys
import time
import uuid
from pathlib import Path
from urllib.parse import urlsplit

from playwright.sync_api import sync_playwright

ROOT = os.environ.get("S316_BASE_URL", "http://127.0.0.1:48692").rstrip("/")
DIST = Path(__file__).resolve().parents[4] / "frontend" / "dist"


PNG_1X1 = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
)


def resolve_evidence_dir(viewport: str, browser_name: str) -> Path:
    base = Path(os.environ.get("S316_EVIDENCE_DIR") or Path("target") / "s316-evidence")
    target = base / browser_name / viewport
    target.mkdir(parents=True, exist_ok=True)
    return target


def serve_spa(route):
    url = urlsplit(route.request.url)
    origin = f"{url.scheme}://{url.netloc}"
    if origin != ROOT:
        return route.abort()
    if url.path.startswith("/api/"):
        return route.continue_()
    asset = (DIST / url.path.lstrip("/")).resolve()
    if not asset.is_relative_to(DIST):
        return route.abort()
    route.fulfill(path=asset if asset.is_file() else DIST / "index.html")


def new_context(browser, session_cookie, mobile: bool, cookie_name: str):
    size = {"width": 390, "height": 844} if mobile else {"width": 1366, "height": 900}
    options = {"viewport": size, "has_touch": mobile, "service_workers": "block"}
    if browser.browser_type.name == "chromium":
        # Firefox không hỗ trợ is_mobile; ở Firefox chỉ đặt khung nhìn 390x844 và cảm ứng.
        options["is_mobile"] = mobile
    context = browser.new_context(**options)
    context.route("**/*", serve_spa)
    if session_cookie:
        context.add_cookies([{"name": cookie_name, "value": session_cookie, "url": ROOT}])
    return context, size


def open_page(context, path: str, page_errors: list[str], wait_ms: int = 900):
    page = context.new_page()
    page.set_default_timeout(12000)
    page.on("pageerror", lambda err: page_errors.append(f"{path}: {err}"))
    page.goto(ROOT + path, wait_until="domcontentloaded")
    page.wait_for_function("() => document.body && document.body.innerText.trim().length > 0")
    page.wait_for_timeout(wait_ms)
    return page


def snapshot_page(page, evidence_dir: Path, filename: str, route: str, expected_width: int, page_errors: list[str]):
    metrics = page.evaluate(
        "() => ({ innerWidth: window.innerWidth, scrollWidth: document.documentElement.scrollWidth })"
    )
    assert metrics["innerWidth"] == expected_width, (
        f"Viewport lệch ở {route}: {metrics['innerWidth']} != {expected_width}"
    )
    out = evidence_dir / filename
    page.screenshot(path=str(out), full_page=True)
    return {
        "route": route,
        "finalUrl": page.url,
        "innerWidth": metrics["innerWidth"],
        "scrollWidth": metrics["scrollWidth"],
        "overflowX": metrics["scrollWidth"] > metrics["innerWidth"] + 2,
        "screenshot": str(out),
        "errorCount": len(page_errors),
    }


def assert_blocked_from_admin(page, role: str):
    """Trang quản trị phải đưa người sai vai trò về đúng /403, không dựa vào chữ xuất hiện trong nội dung."""
    page.wait_for_url(re.compile(r"/403$"), timeout=8000)
    path = urlsplit(page.url).path
    assert path == "/403", f"{role} không bị đưa về /403 khi mở /admin/thong-ke: {page.url}"


def parse_countdown(text: str) -> int:
    match = re.search(r"\b(\d{2}):(\d{2})\s*$", text.strip())
    assert match, f"Không đọc được đồng hồ đếm ngược: {text!r}"
    return int(match.group(1)) * 60 + int(match.group(2))


def wallet_balance(context) -> int:
    resp = context.request.get(ROOT + "/api/me/wallet")
    assert resp.status == 200, f"GET /api/me/wallet: {resp.status}"
    return resp.json()["soDuVnd"]


def wait_for_complaint(context, reason: str, status: str, timeout_s: float = 12.0) -> dict:
    """Chờ máy chủ có đúng một phiếu của người dùng với lý do và trạng thái mong đợi."""
    deadline = time.monotonic() + timeout_s
    found: list = []
    while time.monotonic() < deadline:
        items = context.request.get(ROOT + "/api/me/complaints").json()["noiDung"]
        found = [c for c in items if c["lyDo"] == reason]
        if len(found) == 1 and found[0]["trangThai"] == status:
            return found[0]
        time.sleep(0.4)
    raise AssertionError(f"Không thấy phiếu '{reason}' ở trạng thái {status}: {found}")


def fill_complaint_and_submit(page, reason: str, new_evidence: str | None = None):
    dialog = page.get_by_role("dialog")
    dialog.wait_for()
    if new_evidence is not None:
        dialog.locator("#wp-complaint-new-evidence").fill(new_evidence)
    dialog.locator("#wp-complaint-reason").fill(reason)
    dialog.locator("#wp-complaint-files").set_input_files(
        {"name": "bang-chung-s316.png", "mimeType": "image/png", "buffer": PNG_1X1}
    )
    dialog.get_by_text("bang-chung-s316.png").wait_for()
    # Nút gửi là nút cuối của hộp thoại; click tự chờ đến khi nút bật.
    dialog.locator("button").last.click()


def interactive_flows(browser, fixture, mobile, cookie_name, user2_ctx, admin_ctx, evidence_dir, width, page_errors):
    """Các luồng có thao tác trên giao diện. Trả về (kết quả, danh sách trang đã chụp)."""
    sessions = fixture["sessions"]
    result: dict = {}
    shots: list[dict] = []

    def shot(page, filename, route):
        shots.append(snapshot_page(page, evidence_dir, filename, route, width, page_errors))

    # A. Nạp ví trên giao diện và đồng hồ đếm ngược 5 phút (WalletPage)
    p = open_page(user2_ctx, "/vi-tien", page_errors, wait_ms=1100)
    balance_before = wallet_balance(user2_ctx)
    p.get_by_role("button", name=re.compile("^Tạo yêu cầu nạp")).click()
    region = p.get_by_role("region", name="Trạng thái phiên nạp ví")
    region.wait_for()
    assert "Chờ thanh toán" in region.inner_text(), "Phiên nạp mới không ở trạng thái Chờ thanh toán"
    countdown = p.locator(".wp-countdown-box")
    first = parse_countdown(countdown.inner_text())
    # Đồng hồ làm tròn lên theo giờ máy chủ nên có thể hiện 05:01 trong giây đầu tiên.
    assert 290 <= first <= 302, f"Đồng hồ nạp ví phải bắt đầu quanh 05:00, nhận {first} giây"
    p.wait_for_timeout(2600)
    second = parse_countdown(countdown.inner_text())
    assert second < first, f"Đồng hồ nạp ví không giảm: {first} -> {second}"
    assert wallet_balance(user2_ctx) == balance_before, "Số dư đổi khi phiên nạp chưa thanh toán"
    result["deposit"] = {"countdownFirstSec": first, "countdownLaterSec": second, "balanceUnchanged": True}
    shot(p, "14-wallet-deposit-countdown.png", "/vi-tien (nạp ví, đếm ngược)")

    # A2. Thanh toán trên trang của cổng [MÔ PHỎNG]: hủy thì không cộng ví, thành công thì cộng đúng số tiền
    def choose_on_simulator(choice: str, done_text: str, filename: str):
        with user2_ctx.expect_page() as popup:
            p.get_by_role("link", name="Mở trang thanh toán").click()
        sim = popup.value
        sim.set_default_timeout(12000)
        sim.on("pageerror", lambda err: page_errors.append(f"trang mô phỏng: {err}"))
        sim.get_by_text("[MÔ PHỎNG] Cổng thanh toán giả lập").wait_for()
        assert urlsplit(sim.url).path.startswith("/mo-phong-cong-thanh-toan/pay/SIM_SES_"), (
            f"Liên kết thanh toán mô phỏng sai đường dẫn: {sim.url}"
        )
        sim.get_by_role("button", name=choice, exact=True).click()
        sim.get_by_role("status").filter(has_text=done_text).wait_for()
        assert sim.get_by_role("button", name=choice, exact=True).count() == 0, "Vẫn còn nút chọn sau khi đã chọn"
        shot(sim, filename, f"/mo-phong-cong-thanh-toan/pay (chọn: {choice})")
        sim.close()

    def wait_for_balance(expected: int, timeout_s: float = 12.0) -> int:
        deadline = time.monotonic() + timeout_s
        current = wallet_balance(user2_ctx)
        while current != expected and time.monotonic() < deadline:
            p.wait_for_timeout(500)
            current = wallet_balance(user2_ctx)
        return current

    choose_on_simulator("Hủy thanh toán", "hủy thanh toán", "14b-simulator-cancelled.png")
    region.filter(has_text="Đã hủy").wait_for()
    assert wallet_balance(user2_ctx) == balance_before, "Hủy thanh toán mô phỏng làm đổi số dư ví"

    p.get_by_role("button", name="Tạo yêu cầu nạp mới", exact=True).click()
    p.get_by_role("button", name=re.compile(r"^Tạo yêu cầu nạp \(")).click()
    region.filter(has_text="Chờ thanh toán").wait_for()
    choose_on_simulator("Thanh toán thành công", "thanh toán thành công", "14c-simulator-paid.png")
    balance_paid = wait_for_balance(balance_before + 100000)
    assert balance_paid == balance_before + 100000, (
        f"Nạp mô phỏng thành công phải cộng đúng 100.000 đ: {balance_before} -> {balance_paid}"
    )
    region.filter(has_text="Thành công").wait_for()
    result["depositSimulator"] = {
        "cancelKeepsBalance": True,
        "paidCreditVnd": balance_paid - balance_before,
        "sessionShowsSuccess": True,
    }
    shot(p, "14d-wallet-deposit-paid.png", "/vi-tien (nạp mô phỏng thành công)")
    balance_before = balance_paid

    # B. Gửi khiếu nại mới từ sổ giao dịch (WalletPage, TS3-017)
    p.get_by_role("tab", name=re.compile("^Sổ giao dịch ví")).click()
    p.get_by_role("button", name="Khiếu nại", exact=True).first.click()
    reason_new = f"Khiếu nại gửi từ giao diện S3-16 {uuid.uuid4().hex[:8]}"
    fill_complaint_and_submit(p, reason_new)
    created = wait_for_complaint(user2_ctx, reason_new, "cho_giai_quyet")
    p.locator("tbody tr").filter(has_text=reason_new).first.wait_for()
    result["complaintCreate"] = {"status": created["trangThai"]}
    close_detail = p.get_by_role("button", name="Đóng chi tiết khiếu nại")
    if close_detail.count():
        close_detail.click()
    shot(p, "15-wallet-complaint-submitted.png", "/vi-tien (đã gửi khiếu nại)")
    p.close()

    # C. Admin từ chối phiếu trên /admin/khieu-nai: thiếu lý do thì không gửi được, có lý do thì lưu (TS3-022)
    p = open_page(admin_ctx, "/admin/khieu-nai", page_errors, wait_ms=1100)
    p.locator("#admin-complaint-search").fill(fixture["complaint2Reason"])
    p.wait_for_timeout(900)
    row = p.locator("tbody tr").filter(has_text="user2-")
    row.first.click()
    p.get_by_text(fixture["complaint2Reason"]).first.wait_for()
    p.get_by_text("Từ chối khiếu nại", exact=True).click()
    confirm = p.get_by_role("button", name=re.compile("Xác nhận Từ chối khiếu nại"))
    note = p.locator("#complaint-resolution-note")
    note.fill("")
    empty_blocked = confirm.is_disabled()
    if not empty_blocked:
        confirm.click()
        p.wait_for_timeout(500)
        empty_blocked = p.get_by_role("alert").count() > 0
    assert empty_blocked, "Từ chối thiếu lý do vẫn gửi được"
    reject_reason = "Từ chối thử nghiệm S3-16: chứng cứ chưa đủ."
    note.fill(reject_reason)
    confirm.click()
    p.get_by_role("status").filter(has_text=re.compile("từ chối", re.I)).first.wait_for()
    rejected = wait_for_complaint(user2_ctx, fixture["complaint2Reason"], "da_tu_choi")
    assert wallet_balance(user2_ctx) == balance_before, "Từ chối phiếu làm đổi số dư ví"
    result["complaintReject"] = {"emptyReasonBlocked": True, "status": rejected["trangThai"], "balanceUnchanged": True}
    shot(p, "16-admin-complaint-rejected.png", "/admin/khieu-nai (đã từ chối)")
    p.close()

    # D. Người dùng gửi lại phiếu đã bị từ chối kèm căn cứ mới (WalletPage)
    p = open_page(user2_ctx, "/vi-tien", page_errors, wait_ms=1100)
    p.get_by_role("tab", name=re.compile("^Khiếu nại của tôi")).click()
    rejected_row = p.locator("tbody tr").filter(has_text=fixture["complaint2Reason"])
    rejected_row.first.wait_for()
    assert "Đã từ chối" in rejected_row.first.inner_text(), "Phiếu bị từ chối không hiện trạng thái trên WalletPage"
    rejected_row.first.get_by_role("button", name=re.compile("Gửi lại")).click()
    reason_again = f"Gửi lại khiếu nại S3-16 {uuid.uuid4().hex[:8]}"
    fill_complaint_and_submit(p, reason_again, new_evidence="Bổ sung sao kê ngân hàng làm căn cứ mới.")
    again = wait_for_complaint(user2_ctx, reason_again, "cho_giai_quyet")
    p.locator("tbody tr").filter(has_text=reason_again).first.wait_for()
    result["complaintResubmit"] = {"status": again["trangThai"]}
    close_detail = p.get_by_role("button", name="Đóng chi tiết khiếu nại")
    if close_detail.count():
        close_detail.click()
    shot(p, "17-wallet-complaint-resubmitted.png", "/vi-tien (đã gửi lại khiếu nại)")
    p.close()

    # E. Admin chạy đối soát thủ công trên /admin/doi-soat (TS3-028)
    p = open_page(admin_ctx, "/admin/doi-soat", page_errors, wait_ms=1100)
    p.get_by_role("button", name=re.compile("Chạy đối soát thủ công")).click()
    dialog = p.get_by_role("dialog")
    dialog.get_by_role("button", name="Chạy đối soát", exact=True).click()
    p.locator("tbody tr").filter(has_text=re.compile("Thủ công", re.I)).first.wait_for()
    runs = admin_ctx.request.get(ROOT + "/api/admin/reconciliations").json()
    result["reconciliation"] = {"sessions": runs.get("tongSo", len(runs.get("noiDung", [])))}
    assert result["reconciliation"]["sessions"] >= 1, f"Không thấy phiên đối soát sau khi chạy: {runs}"
    close = p.get_by_role("dialog").get_by_role("button", name="Đóng")
    if close.count():
        close.first.click()
    shot(p, "18-admin-reconciliation-run.png", "/admin/doi-soat (đã chạy thủ công)")
    p.close()

    # F. Z04: Admin chấp thuận khóa tài khoản trên giao diện, cả hai phiên của tài khoản bị thu hồi
    u3a, _ = new_context(browser, sessions["user3a"], mobile, cookie_name)
    u3b, _ = new_context(browser, sessions["user3b"], mobile, cookie_name)
    try:
        page_a = open_page(u3a, "/thong-tin-ca-nhan", page_errors, wait_ms=900)
        before = [c.request.get(ROOT + "/api/me").status for c in (u3a, u3b)]
        assert before == [200, 200], f"Hai phiên user3 phải hợp lệ trước khi khóa: {before}"
        p = open_page(admin_ctx, "/admin/tai-khoan", page_errors, wait_ms=1100)
        p.get_by_role("button", name="Phiếu đề xuất khóa").click()
        p.locator("tbody tr").filter(has_text="user3-").get_by_role("button", name="Chấp thuận khóa").click()
        p.locator("#decision-reason").fill("Khóa thử nghiệm S3-16 để kiểm thu hồi phiên.")
        p.get_by_role("button", name="Xác nhận Khóa tài khoản").click()
        p.get_by_role("dialog").wait_for(state="hidden")
        after_lock = [c.request.get(ROOT + "/api/me").status for c in (u3a, u3b)]
        assert all(st in (401, 403) for st in after_lock), f"Phiên user3 còn dùng được sau khi khóa: {after_lock}"
        p.get_by_role("button", name="Tài khoản đang bị khóa").click()
        p.locator("tbody tr").filter(has_text="user3-").first.wait_for()
        shot(p, "19-admin-account-locked.png", "/admin/tai-khoan (đã khóa user3)")
        p.close()
        page_a.reload(wait_until="domcontentloaded")
        page_a.wait_for_url(re.compile(r"/dang-nhap"), timeout=8000)
        result["lockRevokesSessions"] = {"before": before, "after": after_lock, "urlAfterReload": page_a.url}
        shot(page_a, "20-locked-user-session-revoked.png", "/thong-tin-ca-nhan (user3 sau khi bị khóa)")
        page_a.close()
    finally:
        u3a.close()
        u3b.close()

    # G. F01: bỏ lưu một tin ở trang 2 của /tin-da-luu
    u4, _ = new_context(browser, sessions["user4"], mobile, cookie_name)
    try:
        saved = fixture["savedCount"]
        p = open_page(u4, "/tin-da-luu", page_errors, wait_ms=1100)
        assert f"({saved})" in p.get_by_role("heading", level=1).inner_text(), "Sai tổng số tin đã lưu ban đầu"
        nav = p.get_by_role("navigation", name="Phân trang tin yêu thích")
        nav.get_by_role("button", name="2", exact=True).click()
        unsave = p.get_by_role("button", name="Bỏ yêu thích")
        p.wait_for_function(f"() => document.querySelectorAll('[aria-label=\"Bỏ yêu thích\"]').length === {saved - 12}")
        unsave.first.click()
        p.get_by_role("heading", level=1).filter(has_text=f"({saved - 1})").wait_for()
        # Giao diện cập nhật trước khi máy chủ trả lời nên chờ máy chủ ghi xong rồi mới đối chiếu.
        after_api = None
        for _ in range(20):
            after_api = u4.request.get(ROOT + "/api/me/favorites?trang=0&kichThuoc=12").json().get("tongSo")
            if after_api == saved - 1:
                break
            time.sleep(0.4)
        result["unsaveOnPage2"] = {"before": saved, "afterUi": saved - 1, "afterApi": after_api}
        assert after_api == saved - 1, f"Máy chủ chưa bỏ lưu: {after_api}"
        shot(p, "21-saved-page2-unsaved.png", "/tin-da-luu (bỏ lưu ở trang 2)")
        p.close()

        # H. F02: hộp Báo cáo mở bằng bàn phím, focus nằm trong hộp, Escape trả focus; chuông không tràn khung
        p = open_page(u4, f"/tin-dang/{fixture['tinId']}", page_errors, wait_ms=1100)
        p.get_by_role("button", name="Báo cáo vi phạm").focus()
        p.keyboard.press("Enter")
        p.wait_for_selector("dialog[open]")
        focus = p.evaluate(
            "() => { const d = document.querySelector('dialog[open]'); const r = d.getBoundingClientRect();"
            " return { inside: d.contains(document.activeElement), left: r.left, right: r.right, vw: window.innerWidth }; }"
        )
        assert focus["inside"], "Mở hộp Báo cáo bằng bàn phím nhưng focus không nằm trong hộp"
        assert focus["left"] >= 0 and focus["right"] <= focus["vw"] + 1, f"Hộp Báo cáo tràn khung nhìn: {focus}"
        shot(p, "22-report-dialog-keyboard.png", "/tin-dang (hộp Báo cáo mở bằng bàn phím)")
        p.keyboard.press("Escape")
        p.wait_for_selector("dialog[open]", state="detached")
        returned = p.evaluate("() => document.activeElement.innerText.trim()")
        assert returned == "Báo cáo vi phạm", f"Đóng hộp Báo cáo không trả focus về nút mở: {returned!r}"
        p.get_by_role("button", name="Thông báo").click()
        popover = p.locator(".hf-notif-popover")
        popover.wait_for()
        box = popover.bounding_box()
        assert box["x"] >= 0 and box["x"] + box["width"] <= width + 1, f"Bảng thông báo tràn khung nhìn: {box}"
        result["keyboardAndBell"] = {"dialogFocusInside": True, "focusReturned": True,
                                     "bellLeft": round(box["x"]), "bellRight": round(box["x"] + box["width"])}
        shot(p, "23-notification-popover.png", "/tin-dang (chuông thông báo)")
        p.close()
    finally:
        u4.close()

    return result, shots


def api_get_status_and_meta(context, path: str):
    resp = context.request.get(ROOT + path)
    headers = {k.lower(): v for k, v in resp.headers.items()}
    return {
        "status": resp.status,
        "cacheControl": headers.get("cache-control", ""),
        "bytes": len(resp.body()),
    }


def fetch_csrf_token(context) -> str:
    resp = context.request.get(ROOT + "/api/csrf")
    assert resp.status == 200, f"GET /api/csrf thất bại: {resp.status}"
    data = resp.json()
    token = data.get("csrfToken")
    assert token, "Thiếu csrfToken trong phản hồi GET /api/csrf"
    return token


def run(browser, fixture: dict, viewport: str):
    browser_name = browser.browser_type.name
    mobile = viewport == "mobile"
    cookie_name = fixture.get("sessionCookieName", "s316_session")
    sessions = fixture["sessions"]
    tin_id = fixture["tinId"]
    listing_title = fixture["listingTitle"]
    report_img_id = fixture["reportImageId"]
    complaint_img_id = fixture["complaintImageId"]

    evidence_dir = resolve_evidence_dir(viewport, browser_name)
    page_errors: list[str] = []
    pages_summary: list[dict] = []

    summary = {
        "viewport": viewport,
        "browser": browser_name,
        "baseUrl": ROOT,
        "browserVersion": browser.version,
        "evidenceDir": str(evidence_dir),
        "imageSecurity": {},
        "rbac": {},
        "revocation": {},
        "csrf": {},
        "interactive": {},
        "pages": pages_summary,
        "pageErrors": page_errors,
    }

    # 1. Giao diện công khai & tìm kiếm (Khách)
    guest_ctx, size = new_context(browser, None, mobile, cookie_name)
    try:
        p = open_page(guest_ctx, "/", page_errors)
        pages_summary.append(snapshot_page(p, evidence_dir, "01-home.png", "/", size["width"], page_errors))
        p.close()

        p = open_page(guest_ctx, "/tim-kiem", page_errors, wait_ms=1100)
        assert listing_title in p.inner_text("body"), f"Không thấy tin '{listing_title}' trên /tim-kiem"
        pages_summary.append(snapshot_page(p, evidence_dir, "02-search.png", "/tim-kiem", size["width"], page_errors))
        p.close()

        p = open_page(guest_ctx, f"/tin-dang/{tin_id}", page_errors, wait_ms=1100)
        assert listing_title in p.inner_text("body"), f"Không thấy tin '{listing_title}' trên /tin-dang/{tin_id}"
        pages_summary.append(
            snapshot_page(p, evidence_dir, "03-detail.png", f"/tin-dang/{tin_id}", size["width"], page_errors)
        )
        p.close()

        # Bảo mật ảnh bằng chứng - góc nhìn Khách
        summary["imageSecurity"]["guest_complaint"] = api_get_status_and_meta(
            guest_ctx, f"/api/complaint-images/{complaint_img_id}/content"
        )
        summary["imageSecurity"]["guest_report"] = api_get_status_and_meta(
            guest_ctx, f"/api/report-images/{report_img_id}/content"
        )
        assert summary["imageSecurity"]["guest_complaint"]["status"] == 404
        assert summary["imageSecurity"]["guest_report"]["status"] == 404
    finally:
        guest_ctx.close()

    # 2. Bảo mật URL ảnh bằng chứng & RBAC cho từng vai trò
    user1_ctx, _ = new_context(browser, sessions["user1"], mobile, cookie_name)
    user2_ctx, _ = new_context(browser, sessions["user2"], mobile, cookie_name)
    kdv_ctx, _ = new_context(browser, sessions["kdv"], mobile, cookie_name)
    admin_ctx, _ = new_context(browser, sessions["admin"], mobile, cookie_name)
    try:
        # 2a. Ảnh bằng chứng khiếu nại: chỉ user1 (chủ ảnh) và admin được 200 no-store; còn lại 404
        for role, ctx, expected in [
            ("user1", user1_ctx, 200),
            ("admin", admin_ctx, 200),
            ("user2", user2_ctx, 404),
            ("kdv", kdv_ctx, 404),
        ]:
            meta = api_get_status_and_meta(ctx, f"/api/complaint-images/{complaint_img_id}/content")
            summary["imageSecurity"][f"{role}_complaint"] = meta
            assert meta["status"] == expected, f"complaint-image {role}: {meta}"
            if expected == 200:
                assert "no-store" in meta["cacheControl"], f"Thiếu no-store ở complaint-image ({role})"
                assert meta["bytes"] > 0

        # 2b. Ảnh bằng chứng báo cáo: chỉ user1 (người tải) và kdv được 200 no-store; còn lại 404
        for role, ctx, expected in [
            ("user1", user1_ctx, 200),
            ("kdv", kdv_ctx, 200),
            ("user2", user2_ctx, 404),
            ("admin", admin_ctx, 404),
        ]:
            meta = api_get_status_and_meta(ctx, f"/api/report-images/{report_img_id}/content")
            summary["imageSecurity"][f"{role}_report"] = meta
            assert meta["status"] == expected, f"report-image {role}: {meta}"
            if expected == 200:
                assert "no-store" in meta["cacheControl"], f"Thiếu no-store ở report-image ({role})"
                assert meta["bytes"] > 0

        # 2c. RBAC server 403
        for key, ctx, path in [
            ("user1_statistics_revenue", user1_ctx, "/api/admin/statistics/revenue"),
            ("user1_monitoring_overview", user1_ctx, "/api/admin/monitoring/overview"),
            ("user1_reconciliations", user1_ctx, "/api/admin/reconciliations"),
            ("user1_moderation_listings", user1_ctx, "/api/moderation/listings"),
            ("kdv_statistics_revenue", kdv_ctx, "/api/admin/statistics/revenue"),
            ("admin_moderation_listings", admin_ctx, "/api/moderation/listings"),
        ]:
            st = ctx.request.get(ROOT + path).status
            summary["rbac"][key] = st
            assert st == 403, f"RBAC sai ở {key}: {st} (kỳ vọng 403)"

        # UI chặn user1 vào /admin/thong-ke
        p = open_page(user1_ctx, "/admin/thong-ke", page_errors, wait_ms=900)
        assert_blocked_from_admin(p, "user1")
        pages_summary.append(
            snapshot_page(p, evidence_dir, "04-user-403-admin.png", "/admin/thong-ke (user1)", size["width"], page_errors)
        )
        p.close()

        # KDV vào /kdv/bao-cao và bị chặn ở /admin/thong-ke
        p = open_page(kdv_ctx, "/kdv/bao-cao", page_errors, wait_ms=1100)
        pages_summary.append(
            snapshot_page(p, evidence_dir, "05-kdv-reports.png", "/kdv/bao-cao", size["width"], page_errors)
        )
        p.close()
        p = open_page(kdv_ctx, "/admin/thong-ke", page_errors, wait_ms=800)
        assert_blocked_from_admin(p, "kdv")
        p.close()

        # 3. Thu hồi phiên khi tab đang giữ dữ liệu ví đã tải trước (user1)
        wallet_page = open_page(user1_ctx, "/vi-tien", page_errors, wait_ms=1100)
        pages_summary.append(
            snapshot_page(wallet_page, evidence_dir, "06-user-wallet-before-revoke.png", "/vi-tien (user1 trước thu hồi)", size["width"], page_errors)
        )
        csrf_a = fetch_csrf_token(user1_ctx)

        # Context B cùng cookie phiên user1 thực hiện đăng xuất
        user1_ctx_b, _ = new_context(browser, sessions["user1"], mobile, cookie_name)
        try:
            csrf_b = fetch_csrf_token(user1_ctx_b)
            logout_resp = user1_ctx_b.request.post(
                ROOT + "/api/auth/logout",
                headers={"Origin": ROOT, "X-CSRF-Token": csrf_b},
            )
            summary["revocation"]["logoutStatus"] = logout_resp.status
            assert logout_resp.status in (200, 204), f"Logout thất bại: {logout_resp.status}"
        finally:
            user1_ctx_b.close()

        # Quay lại Context A (DOM ví cũ vẫn hiển thị): server phải từ chối mọi gọi đọc/ghi bằng cookie cũ
        read_after = user1_ctx.request.get(ROOT + "/api/me/wallet").status
        write_after = user1_ctx.request.post(
            ROOT + "/api/me/wallet/deposits",
            headers={
                "Origin": ROOT,
                "X-CSRF-Token": csrf_a,
                "Idempotency-Key": f"s316-revoked-{uuid.uuid4()}",
                "Content-Type": "application/json",
            },
            data=json.dumps({"soTienVnd": 50000}),
        ).status
        summary["revocation"]["walletReadAfterRevoke"] = read_after
        summary["revocation"]["depositWriteAfterRevoke"] = write_after
        assert read_after in (401, 403), f"Đọc ví sau thu hồi phiên phải bị chặn 401/403, nhận {read_after}"
        assert write_after in (401, 403), f"Tạo nạp sau thu hồi phiên phải bị chặn 401/403, nhận {write_after}"

        wallet_page.reload(wait_until="domcontentloaded")
        wallet_page.wait_for_timeout(1200)
        summary["revocation"]["urlAfterReload"] = wallet_page.url
        assert "/dang-nhap" in urlsplit(wallet_page.url).path or "đăng nhập" in wallet_page.inner_text("body").lower(), (
            f"Reload sau thu hồi phiên không chuyển về đăng nhập: {wallet_page.url}"
        )
        pages_summary.append(
            snapshot_page(wallet_page, evidence_dir, "07-user-after-revoke.png", "/vi-tien (sau thu hồi)", size["width"], page_errors)
        )
        wallet_page.close()

        # 4. Cookie & CSRF (dùng user2 đang hoạt động)
        csrf_u2 = fetch_csrf_token(user2_ctx)
        no_csrf_status = user2_ctx.request.post(
            ROOT + "/api/me/wallet/deposits",
            headers={
                "Origin": ROOT,
                "Idempotency-Key": f"s316-nocsrf-{uuid.uuid4()}",
                "Content-Type": "application/json",
            },
            data=json.dumps({"soTienVnd": 50000}),
        ).status
        bad_origin_status = user2_ctx.request.post(
            ROOT + "/api/me/wallet/deposits",
            headers={
                "Origin": "https://evil.example",
                "X-CSRF-Token": csrf_u2,
                "Idempotency-Key": f"s316-badorigin-{uuid.uuid4()}",
                "Content-Type": "application/json",
            },
            data=json.dumps({"soTienVnd": 50000}),
        ).status
        ok_status = user2_ctx.request.post(
            ROOT + "/api/me/wallet/deposits",
            headers={
                "Origin": ROOT,
                "X-CSRF-Token": csrf_u2,
                "Idempotency-Key": f"s316-ok-{uuid.uuid4()}",
                "Content-Type": "application/json",
            },
            data=json.dumps({"soTienVnd": 50000}),
        ).status
        summary["csrf"] = {
            "missingCsrfHeader": no_csrf_status,
            "badOrigin": bad_origin_status,
            "validRequest": ok_status,
        }
        assert no_csrf_status == 403, f"Thiếu X-CSRF-Token phải trả 403, nhận {no_csrf_status}"
        assert bad_origin_status == 403, f"Origin lạ phải trả 403, nhận {bad_origin_status}"
        assert ok_status == 201, f"Request hợp lệ đủ CSRF + Origin phải trả 201, nhận {ok_status}"

        # 5. E2E giao diện Sprint 3 User & Admin + chụp màn hình
        p = open_page(user2_ctx, "/vi-tien", page_errors, wait_ms=1100)
        pages_summary.append(
            snapshot_page(p, evidence_dir, "08-user-wallet.png", "/vi-tien", size["width"], page_errors)
        )
        p.close()

        for fname, route_path in [
            ("09-admin-complaints.png", "/admin/khieu-nai"),
            ("10-admin-reconciliations.png", "/admin/doi-soat"),
            ("11-admin-statistics.png", "/admin/thong-ke"),
            ("12-admin-monitoring.png", "/admin/giam-sat"),
            ("13-admin-accounts.png", "/admin/tai-khoan"),
        ]:
            p = open_page(admin_ctx, route_path, page_errors, wait_ms=1100)
            pages_summary.append(
                snapshot_page(p, evidence_dir, fname, route_path, size["width"], page_errors)
            )
            p.close()

        # 6. Các luồng có thao tác trên giao diện (ví, khiếu nại, đối soát, khóa tài khoản, tin đã lưu, bàn phím)
        summary["interactive"], interactive_shots = interactive_flows(
            browser, fixture, mobile, cookie_name, user2_ctx, admin_ctx, evidence_dir, size["width"], page_errors
        )
        pages_summary.extend(interactive_shots)
    finally:
        for c in (user1_ctx, user2_ctx, kdv_ctx, admin_ctx):
            c.close()

    (evidence_dir / f"summary-{viewport}.json").write_text(
        json.dumps(summary, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    overflows = [item["route"] for item in pages_summary if item["overflowX"]]
    assert not page_errors, f"Có pageerror trên {browser_name}/{viewport}: {page_errors}"
    assert not overflows, f"Trang bị tràn ngang trên {browser_name}/{viewport}: {overflows}"
    print(f"S3-16 {browser_name}/{viewport} OK | pages={len(pages_summary)} | {browser_name}={browser.version}")


if __name__ == "__main__":
    viewport_arg = sys.argv[1]
    browser_arg = sys.argv[2] if len(sys.argv) > 2 else "chromium"
    assert browser_arg in ("chromium", "firefox"), f"Trình duyệt không hỗ trợ: {browser_arg}"
    fixture_data = json.loads(sys.stdin.read())
    with sync_playwright() as playwright:
        launched = getattr(playwright, browser_arg).launch()
        try:
            run(launched, fixture_data, viewport_arg)
        finally:
            launched.close()
