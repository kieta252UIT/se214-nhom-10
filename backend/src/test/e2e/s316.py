"""S3-16: Kiểm thử E2E Playwright cho bảo mật (URL ảnh/bằng chứng, RBAC 403/401, thu hồi phiên,
Cookie/CSRF) và giao diện Desktop (1366x900) / Mobile (390x844) kèm ảnh chụp.

Chạy qua S316SecurityDesktopMobileE2E (hoặc scripts/e2e/run-s3-16-e2e.ps1) để cấp DB & phiên thử riêng.
Đọc 1 dòng JSON fixture từ stdin.
"""
import json
import os
import sys
import uuid
from pathlib import Path
from urllib.parse import urlsplit

from playwright.sync_api import sync_playwright

ROOT = os.environ.get("S316_BASE_URL", "http://127.0.0.1:48692").rstrip("/")
DIST = Path(__file__).resolve().parents[4] / "frontend" / "dist"


def resolve_evidence_dir(viewport: str) -> Path:
    base = os.environ.get("S316_EVIDENCE_DIR")
    target = Path(base) / viewport if base else Path("target") / "s316-evidence" / viewport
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
    context = browser.new_context(
        viewport=size,
        is_mobile=mobile,
        has_touch=mobile,
        service_workers="block",
    )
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
    mobile = viewport == "mobile"
    cookie_name = fixture.get("sessionCookieName", "s316_session")
    sessions = fixture["sessions"]
    tin_id = fixture["tinId"]
    listing_title = fixture["listingTitle"]
    report_img_id = fixture["reportImageId"]
    complaint_img_id = fixture["complaintImageId"]

    evidence_dir = resolve_evidence_dir(viewport)
    page_errors: list[str] = []
    pages_summary: list[dict] = []

    summary = {
        "viewport": viewport,
        "baseUrl": ROOT,
        "browserVersion": browser.version,
        "evidenceDir": str(evidence_dir),
        "imageSecurity": {},
        "rbac": {},
        "revocation": {},
        "csrf": {},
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
        assert "/admin/thong-ke" not in urlsplit(p.url).path or "403" in p.inner_text("body") or "không có quyền" in p.inner_text("body").lower(), (
            f"user1 vẫn thấy trang /admin/thong-ke: {p.url}"
        )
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
        assert "/admin/thong-ke" not in urlsplit(p.url).path or "403" in p.inner_text("body") or "không có quyền" in p.inner_text("body").lower(), (
            f"kdv vẫn thấy trang /admin/thong-ke: {p.url}"
        )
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
    finally:
        for c in (user1_ctx, user2_ctx, kdv_ctx, admin_ctx):
            c.close()

    (evidence_dir / f"summary-{viewport}.json").write_text(
        json.dumps(summary, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    overflows = [item["route"] for item in pages_summary if item["overflowX"]]
    assert not page_errors, f"Có pageerror trên {viewport}: {page_errors}"
    print(f"S3-16 {viewport} OK | pages={len(pages_summary)} | overflowX={overflows} | chromium={browser.version}")


if __name__ == "__main__":
    viewport_arg = sys.argv[1]
    fixture_data = json.loads(sys.stdin.read())
    with sync_playwright() as playwright:
        chromium = playwright.chromium.launch()
        try:
            run(chromium, fixture_data, viewport_arg)
        finally:
            chromium.close()
