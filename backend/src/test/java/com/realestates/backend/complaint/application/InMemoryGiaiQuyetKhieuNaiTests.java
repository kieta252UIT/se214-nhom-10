package com.realestates.backend.complaint.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.realestates.backend.admin.infrastructure.InMemoryQuanTriTaiKhoanRepository;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.infrastructure.DefaultAuthBrowserSessionLifecycleAdapter;
import com.realestates.backend.auth.infrastructure.InMemoryPhienXacThucRepository;
import com.realestates.backend.auth.infrastructure.InMemoryTaiKhoanRepository;
import com.realestates.backend.complaint.domain.KhieuNaiRepository.Phieu;
import com.realestates.backend.complaint.infrastructure.InMemoryKhieuNaiRepository;
import com.realestates.backend.wallet.domain.GiaoDichVi;
import com.realestates.backend.wallet.infrastructure.InMemoryDieuChinhViRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryGiaoDichViRepository;
import com.realestates.backend.wallet.infrastructure.InMemoryViDienTuRepository;
import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class InMemoryGiaiQuyetKhieuNaiTests {
    private final InMemoryTaiKhoanRepository taiKhoan = new InMemoryTaiKhoanRepository();
    private final InMemoryPhienXacThucRepository phien = new InMemoryPhienXacThucRepository();
    private final DefaultAuthBrowserSessionLifecycleAdapter session =
            new DefaultAuthBrowserSessionLifecycleAdapter(UUID.randomUUID().toString(), phien);

    @ParameterizedTest(name = "Đọc nhất quán khi duyệt xen giữa, chiTiet={0}")
    @ValueSource(booleans = {false, true})
    void docPhieuVaTongBuNhatQuanKhiAdminKhacDuyetXenGiua(boolean chiTiet) throws Exception {
        var vi = new InMemoryViDienTuRepository();
        var so = new InMemoryGiaoDichViRepository();
        var bu = new InMemoryDieuChinhViRepository(so);
        var repo = new InMemoryKhieuNaiRepository(vi, so, taiKhoan) {
            Runnable sauKhiDoc;

            @Override
            public TrangQuanTri trangQuanTri(String trangThai, String tuKhoa, long boQua, int gioiHan) {
                var trang = super.trangQuanTri(trangThai, tuKhoa, boQua, gioiHan);
                sauKhiDoc.run();
                return trang;
            }

            @Override
            public Optional<Phieu> timPhieu(UUID chu, UUID id) {
                var phieu = super.timPhieu(chu, id);
                sauKhiDoc.run();
                return phieu;
            }
        };
        var quyen = new CurrentPermissionAndCsrfService(taiKhoan, phien, session, List.of());
        var admin = new GiaiQuyetKhieuNaiService(quyen, repo, new KhieuNaiService(quyen, repo, bu),
                taiKhoan, vi, so, bu, new InMemoryQuanTriTaiKhoanRepository(taiKhoan), new ObjectMapper());
        String doc = session.generateRawSessionCookie();
        String duyet = session.generateRawSessionCookie();
        taoPhien(doc, VaiTroTaiKhoan.QUAN_TRI_VIEN);
        taoPhien(duyet, VaiTroTaiKhoan.QUAN_TRI_VIEN);
        UUID chu = taoPhien(session.generateRawSessionCookie(), VaiTroTaiKhoan.NGUOI_DUNG);
        var goc = so.save(GiaoDichVi.taoButToanTruTien(vi.createIfAbsent(chu).id(), "mua_goi",
                BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ZERO, "mua-goi", "Mua gói", Instant.now()));
        UUID id = UUID.randomUUID();
        repo.taoVaGanAnh(new Phieu(id, chu, repo.giaoDichCua(chu, goc.id()).orElseThrow(), null, "Thiếu ngày",
                null, "gui-phieu", "bam", Instant.now(), "cho_giai_quyet", null, null, null, 0, 0),
                List.of(), Clock.systemUTC());

        var ketQua = new FutureTask<>(() -> admin.quyetDinh(duyet, id, "duyet-phieu",
                () -> Map.of("quyetDinh", "da_chap_thuan", "soTienBuVnd", 7, "lyDo", "Đã xác minh")));
        Thread ghi = Thread.ofPlatform().daemon().unstarted(ketQua);
        Thread docPhieu = Thread.currentThread();
        repo.sauKhiDoc = () -> {
            if (Thread.currentThread() != docPhieu || ghi.getState() != Thread.State.NEW) {
                return;
            }
            // Đã nhả khóa riêng của repository. Chỉ đọc tổng khi lệnh duyệt đã xong hoặc đang chờ chính GET.
            ghi.start();
            await().atMost(10, TimeUnit.SECONDS).until(() -> {
                var info = ManagementFactory.getThreadMXBean().getThreadInfo(ghi.threadId());
                return ketQua.isDone() || (info != null && info.getLockOwnerId() == docPhieu.threadId());
            });
        };
        Supplier<Object> layPhieu = () -> chiTiet ? admin.chiTiet(doc, id)
                : admin.danhSach(doc, 0, 10, null, id.toString()).noiDung().getFirst();
        var truoc = layPhieu.get();
        ketQua.get(10, TimeUnit.SECONDS);
        assertThat(truoc).extracting("trangThai", "soTienDaBuPhieuNayVnd", "tongDaBuGiaoDichGocVnd")
                .containsExactly("cho_giai_quyet", 0L, 0L);
        assertThat(layPhieu.get()).extracting("trangThai", "soTienDaBuPhieuNayVnd", "tongDaBuGiaoDichGocVnd")
                .containsExactly("da_chap_thuan", 7L, 7L);
    }

    private UUID taoPhien(String cookie, VaiTroTaiKhoan vaiTro) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        taiKhoan.save(TaiKhoan.khoiPhucTuLuuTru(id, UUID.randomUUID(), id + "@example.test", "Người thử",
                "0901234567", vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, now, now, now));
        phien.save(new PhienXacThuc(UUID.randomUUID(), id, session.hashSessionCookie(cookie), 0L, now, null, null,
                UUID.randomUUID(), new byte[]{1}, new byte[]{2}, now.plusSeconds(3600), "v1", 0L, null, null, false));
        return id;
    }
}
