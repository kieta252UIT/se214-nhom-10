"""TS3-017 / TS3-022. Chạy qua S309ComplaintE2E để cấp phiên thử riêng."""
import base64
import re
import sys
from pathlib import Path
from urllib.parse import urlsplit

from playwright.sync_api import expect, sync_playwright

ROOT = "http://127.0.0.1:48691"
DIST = Path(__file__).resolve().parents[4] / "frontend" / "dist"
REASON = "Chưa đủ bằng chứng đối chiếu"


def serve(route):
    url = urlsplit(route.request.url)
    if url.scheme + "://" + url.netloc != ROOT:
        return route.abort()
    if url.path.startswith("/api/"):
        return route.continue_()
    asset = (DIST / url.path.lstrip("/")).resolve()
    if not asset.is_relative_to(DIST):
        return route.abort()
    route.fulfill(path=asset if asset.is_file() else DIST / "index.html")


def open_page(browser, session, path, mobile=False):
    size = {"width": 390, "height": 844} if mobile else {"width": 1366, "height": 900}
    context = browser.new_context(viewport=size, is_mobile=mobile, has_touch=mobile,
                                  service_workers="block")
    context.route("**/*", serve)
    context.add_cookies([{"name": "s309_session", "value": session, "url": ROOT}])
    page = context.new_page()
    page.set_default_timeout(12000)
    page.goto(ROOT + path)
    assert page.evaluate("window.innerWidth") == size["width"]
    return page


def check_image(page):
    image = page.locator('img[src*="complaint-images"]').first
    expect(image).to_be_visible()
    image.scroll_into_view_if_needed()
    expect(image).to_be_in_viewport()
    assert image.evaluate("async img => {await img.decode(); return img.naturalWidth}") > 0


def run(browser, mobile):
    user = open_page(browser, input(), "/vi-tien", mobile)
    admin_session = input()
    user.get_by_role("button", name="Khiếu nại", exact=True).click()
    user.get_by_placeholder(re.compile("Trình bày rõ")).fill(
        "Đề nghị kiểm tra giao dịch trừ tiền mua gói trên ví của tôi.")
    png = user.evaluate("""() => {
        const c = document.createElement('canvas');
        c.width = c.height = 128;
        c.getContext('2d').fillText('S3-09', 12, 64);
        return c.toDataURL().split(',')[1];
    }""")
    user.locator('input[type=file]').set_input_files(
        {"name": "s309.png", "mimeType": "image/png", "buffer": base64.b64decode(png)})
    check_image(user)
    with user.expect_response(lambda r: r.request.method == "POST"
                              and r.url.endswith("/api/me/complaints")) as created:
        user.get_by_role("button", name="Gửi khiếu nại", exact=True).click()
    assert created.value.status == 201
    ticket = created.value.json()["id"]
    admin = open_page(browser, admin_session, "/admin/khieu-nai")
    admin.locator("tbody tr").filter(has_text=ticket[:8]).click()
    check_image(admin)
    admin.get_by_text("Từ chối khiếu nại", exact=True).first.click()
    button = admin.get_by_role("button", name=re.compile("Xác nhận Từ chối"))
    decisions = []
    endpoint = f"/api/admin/complaints/{ticket}/decision"
    admin.on("request", lambda req: decisions.append(req.url)
             if req.method == "POST" and req.url.endswith("/decision") else None)
    button.click()
    expect(admin.get_by_text("Lý do quyết định bắt buộc từ 5 đến 2.000 ký tự.",
                             exact=True).first).to_be_visible()
    assert not decisions
    admin.get_by_placeholder(re.compile("Nhập kết quả xác minh")).fill(REASON)
    with admin.expect_response(lambda r: r.request.method == "POST"
                               and r.url.endswith(endpoint)) as decision:
        button.click()
    assert decision.value.status == 200 and decision.value.json()["trangThai"] == "da_tu_choi"
    assert len(decisions) == 1
    user.reload()
    user.get_by_role("tab", name="Khiếu nại của tôi", exact=True).click()
    user.get_by_role("button", name="Xem chi tiết", exact=True).click()
    expect(user.get_by_text(REASON, exact=True).first).to_be_visible()
    check_image(user)
    print(sys.argv[1], "TS3-017/022 OK", browser.version)


if __name__ == "__main__":
    with sync_playwright() as playwright:
        chromium = playwright.chromium.launch()
        try:
            run(chromium, sys.argv[1] == "mobile")
        finally:
            chromium.close()
