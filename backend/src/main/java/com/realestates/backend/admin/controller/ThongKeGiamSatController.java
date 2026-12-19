package com.realestates.backend.admin.controller;

import com.realestates.backend.admin.application.GiamSatService;
import com.realestates.backend.admin.application.ThongKeService;
import com.realestates.backend.admin.dto.GiamSatHeThongResponse;
import com.realestates.backend.admin.dto.ThongKeDoanhThuResponse;
import com.realestates.backend.admin.dto.ThongKeTinVaViPhamResponse;
import com.realestates.backend.auth.controller.AuthCsrfAndMeController;
import com.realestates.backend.config.AuthSessionCookieConfig;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC-19..21 (S3-11) — Admin xem thống kê doanh thu, tin/vi phạm và giám sát vận hành (chỉ quan_tri_vien, chỉ đọc). */
@RestController
@RequestMapping("/api/admin")
public class ThongKeGiamSatController {

    private final ThongKeService thongKeService;
    private final GiamSatService giamSatService;
    private final AuthSessionCookieConfig cookieConfig;

    public ThongKeGiamSatController(ThongKeService thongKeService, GiamSatService giamSatService,
                                    AuthSessionCookieConfig cookieConfig) {
        this.thongKeService = Objects.requireNonNull(thongKeService);
        this.giamSatService = Objects.requireNonNull(giamSatService);
        this.cookieConfig = Objects.requireNonNull(cookieConfig);
    }

    @GetMapping(value = "/statistics/revenue", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ThongKeDoanhThuResponse> doanhThu(
            HttpServletRequest request,
            @RequestParam(value = "tuNgay", required = false) String tuNgay,
            @RequestParam(value = "denNgay", required = false) String denNgay,
            @RequestParam(value = "nhomTheo", required = false) String nhomTheo
    ) {
        return QuanTriTaiKhoanController.ok(thongKeService.layDoanhThu(cookie(request), tuNgay, denNgay, nhomTheo));
    }

    @GetMapping(value = "/statistics/listings", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ThongKeTinVaViPhamResponse> tinVaViPham(
            HttpServletRequest request,
            @RequestParam(value = "tuNgay", required = false) String tuNgay,
            @RequestParam(value = "denNgay", required = false) String denNgay
    ) {
        return QuanTriTaiKhoanController.ok(thongKeService.layTinVaViPham(cookie(request), tuNgay, denNgay));
    }

    @GetMapping(value = "/monitoring/overview", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<GiamSatHeThongResponse> giamSat(HttpServletRequest request) {
        return QuanTriTaiKhoanController.ok(giamSatService.layTongQuan(cookie(request)));
    }

    private String cookie(HttpServletRequest request) {
        return AuthCsrfAndMeController.docGiaTriCookie(request, cookieConfig.getSessionCookieName());
    }
}
