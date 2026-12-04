package com.realestates.backend.recommendation.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter;
import com.realestates.backend.auth.infrastructure.InMemoryPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.InMemoryTaiKhoanRepository;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.listing.domain.DinhDangAnh;
import com.realestates.backend.listing.domain.DonViGiaTin;
import com.realestates.backend.listing.domain.LoaiBds;
import com.realestates.backend.listing.domain.LoaiGiaoDich;
import com.realestates.backend.listing.domain.NoiDungTinDauVao;
import com.realestates.backend.listing.domain.TinDangRepository;
import com.realestates.backend.listing.dto.TinGhiKetQua;
import com.realestates.backend.listing.exception.ListingExceptionHandler;
import com.realestates.backend.listing.infrastructure.InMemoryAnhTinRepository;
import com.realestates.backend.listing.infrastructure.InMemoryTinDangRepository;
import com.realestates.backend.recommendation.application.TuongTacApplicationService;
import com.realestates.backend.recommendation.infrastructure.InMemoryKiemTraTinChoGoiYAdapter;
import com.realestates.backend.recommendation.infrastructure.InMemoryLichSuXemRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryGoiDayTinRepository;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InMemoryBr01ViewApiTest {

    @Test
    @DisplayName("Review Điểm 2: Duyệt tin thật qua InMemoryTinDangRepository ghi lượt xem 200, khóa chủ tin trả 404 KHONG_TIM_THAY")
    void approveRealInMemoryListingThenRecordViewAndLockOwner() throws Exception {
        Instant now = Instant.parse("2026-11-24T10:00:00Z");
        Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        InMemoryTaiKhoanRepository taiKhoanRepo = new InMemoryTaiKhoanRepository();
        InMemoryPhienXacThucRepository phienRepo = new InMemoryPhienXacThucRepository();
        DefaultAuthBrowserSessionLifecycleAdapter sessionLifecycle = new DefaultAuthBrowserSessionLifecycleAdapter(
                "TEST_CSRF_HMAC_SECRET_KEY_32_BYTES_MINIMUM",
                phienRepo
        );
        CurrentPermissionAndCsrfService permissionService = new CurrentPermissionAndCsrfService(
                taiKhoanRepo,
                phienRepo,
                sessionLifecycle,
                List.of("https://localhost")
        );
        AuthSessionCookieConfig cookieConfig = new AuthSessionCookieConfig();
        ReflectionTestUtils.setField(cookieConfig, "sessionCookieName", "__Host-se214_session");

        InMemoryAnhTinRepository anhRepo = new InMemoryAnhTinRepository();
        InMemoryTinDangRepository tinDangRepo = new InMemoryTinDangRepository(anhRepo);
        InMemoryGoiDayTinRepository goiDayTinRepo = new InMemoryGoiDayTinRepository();
        InMemoryKiemTraTinChoGoiYAdapter adapter = new InMemoryKiemTraTinChoGoiYAdapter(
                tinDangRepo, taiKhoanRepo, goiDayTinRepo
        );
        InMemoryLichSuXemRepository lichSuXemRepo = new InMemoryLichSuXemRepository(adapter);
        TuongTacApplicationService tuongTacService = new TuongTacApplicationService(
                permissionService, lichSuXemRepo, adapter, fixedClock
        );
        LuotXemTinController controller = new LuotXemTinController(tuongTacService, cookieConfig);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AuthExceptionHandler(), new ListingExceptionHandler())
                .build();

        UUID ownerId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        taiKhoanRepo.save(TaiKhoan.taoNguoiDungDaXacMinh(
                ownerId, UUID.randomUUID(), "owner@example.test", "Chủ tin", "0901234567", now));
        taiKhoanRepo.save(TaiKhoan.taoNguoiDungDaXacMinh(
                viewerId, UUID.randomUUID(), "viewer@example.test", "Người xem", "0901234568", now));

        String viewerCookie = sessionLifecycle.generateRawSessionCookie();
        phienRepo.save(PhienXacThuc.taoPhienMoi(
                UUID.randomUUID(), viewerId, sessionLifecycle.hashSessionCookie(viewerCookie),
                0L, now, UUID.randomUUID(),
                "acc".getBytes(StandardCharsets.UTF_8), "ref".getBytes(StandardCharsets.UTF_8),
                now.plusSeconds(3600), "v1"));

        NoiDungTinDauVao noiDung = new NoiDungTinDauVao(
                "Căn hộ trung tâm", "Mô tả chi tiết căn hộ", LoaiGiaoDich.BAN, LoaiBds.CAN_HO,
                new BigDecimal("2500000000"), DonViGiaTin.VND_TONG, new BigDecimal("60"),
                "123 Lê Lợi", "quan_1", "10.77", "106.70"
        );
        UUID anhId = UUID.randomUUID();
        anhRepo.luuAnhTam(anhId, ownerId, "tmp/img.jpg", "pub/img.jpg", DinhDangAnh.JPEG, 1024L);
        TinGhiKetQua taoTin = tinDangRepo.taoTinMoiTrongTransaction(new TinDangRepository.DuLieuTaoTin(
                ownerId, noiDung, List.of(anhId), "dat", LocalDate.of(2026, 11, 24), now, "INTENT_CREATE", "hash", "{}"
        ));
        tinDangRepo.datTrangThaiTinChoTest(taoTin.tinId(), "da_duyet", taoTin.phienBanHienTaiId());

        mockMvc.perform(post("/api/listings/{listingId}/views", taoTin.tinId())
                        .cookie(new Cookie("__Host-se214_session", viewerCookie)))
                .andExpect(status().isOk());
        assertThat(lichSuXemRepo.findByTaiKhoanId(viewerId)).hasSize(1);

        permissionService.khoaTaiKhoanNguyenTu(ownerId, now.plusSeconds(10));

        mockMvc.perform(post("/api/listings/{listingId}/views", taoTin.tinId())
                        .cookie(new Cookie("__Host-se214_session", viewerCookie)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.maLoi").value("KHONG_TIM_THAY"));
        assertThat(lichSuXemRepo.findByTaiKhoanId(viewerId)).hasSize(1);
    }
}
