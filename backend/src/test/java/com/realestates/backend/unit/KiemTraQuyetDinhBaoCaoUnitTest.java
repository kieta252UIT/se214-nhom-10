package com.realestates.backend.unit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.realestates.backend.report.domain.KiemTraQuyetDinhBaoCao;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class KiemTraQuyetDinhBaoCaoUnitTest {

    @Test
    void phanTichIfMatchHopLeVaKhongHopLe() {
        assertEquals(3L, KiemTraQuyetDinhBaoCao.phanTichIfMatch("\"3\""));
        assertThrows(IllegalArgumentException.class, () -> KiemTraQuyetDinhBaoCao.phanTichIfMatch("3"));
        assertThrows(IllegalArgumentException.class, () -> KiemTraQuyetDinhBaoCao.phanTichIfMatch("W/\"3\""));
    }

    @Test
    void kiemTraDauVaoHopLeVaTuChoiTruongLa() {
        UUID pbId = UUID.randomUUID();
        KiemTraQuyetDinhBaoCao.KetQua hopLe = KiemTraQuyetDinhBaoCao.kiemTra(Map.of(
                "phienBanDaDuyetDaXemId", pbId.toString(),
                "ketLuan", "xac_nhan_vi_pham",
                "lyDo", "  Tin sai sự thật  "
        ));
        assertTrue(hopLe.hopLe());
        assertEquals("Tin sai sự thật", hopLe.dauVao().lyDo());

        KiemTraQuyetDinhBaoCao.KetQua truongLa = KiemTraQuyetDinhBaoCao.kiemTra(Map.of(
                "phienBanDaDuyetDaXemId", pbId.toString(),
                "ketLuan", "bac_bo",
                "lyDo", "Hợp lệ",
                "trangThai", "da_xac_nhan"
        ));
        assertFalse(truongLa.hopLe());
    }
}

