package com.realestates.backend.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.realestates.backend.admin.application.BoDoApiGanDay;
import com.realestates.backend.admin.application.BoDoApiGanDay.NhomApi;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** S3-11 (UC-21): tỷ lệ lỗi và P95 trong cửa sổ 60 phút, không có mẫu thì P95 null. */
class BoDoApiGanDayTests {

    private static final long MS = 1_000_000L;

    @Test
    @DisplayName("Chưa có yêu cầu: 0 yêu cầu, 0 lỗi, P95 null")
    void chuaCoYeuCau() {
        BoDoApiGanDay.SoLieu s = new BoDoApiGanDay(new DongHo(Instant.parse("2026-12-19T03:00:00Z"))).docSoLieu();
        assertThat(s.tongYeuCau()).isZero();
        assertThat(s.soLoi()).isZero();
        assertThat(s.p95TimKiemMs()).isNull();
        assertThat(s.p95GoiYMs()).isNull();
    }

    @Test
    @DisplayName("Chỉ 5xx là lỗi; P95 nearest-rank chỉ trên 2xx của đúng nhóm")
    void loiVaP95() {
        BoDoApiGanDay boDo = new BoDoApiGanDay(new DongHo(Instant.parse("2026-12-19T03:00:00Z")));
        for (int i = 1; i <= 100; i++) {
            boDo.ghiNhan(NhomApi.TIM_KIEM, 200, i * MS);
        }
        boDo.ghiNhan(NhomApi.TIM_KIEM, 400, 10_000 * MS); // 4xx: không phải lỗi, không vào P95
        boDo.ghiNhan(NhomApi.TIM_KIEM, 500, 9_000 * MS);
        boDo.ghiNhan(NhomApi.KHAC, 503, 1 * MS);
        boDo.ghiNhan(NhomApi.GOI_Y, 200, 1_234_567L);

        BoDoApiGanDay.SoLieu s = boDo.docSoLieu();
        assertThat(s.tongYeuCau()).isEqualTo(104);
        assertThat(s.soLoi()).isEqualTo(2);
        assertThat(s.p95TimKiemMs()).isEqualTo(95.0);
        assertThat(s.p95GoiYMs()).isEqualTo(1.2);
    }

    @Test
    @DisplayName("Mẫu cũ hơn 60 phút rơi khỏi cửa sổ, kể cả khi ô phút được dùng lại")
    void cuaSoTruot() {
        DongHo dongHo = new DongHo(Instant.parse("2026-12-19T03:00:30Z"));
        BoDoApiGanDay boDo = new BoDoApiGanDay(dongHo);
        boDo.ghiNhan(NhomApi.TIM_KIEM, 200, 500 * MS);
        boDo.ghiNhan(NhomApi.KHAC, 500, MS);

        dongHo.tien(Duration.ofMinutes(59));
        assertThat(boDo.docSoLieu().tongYeuCau()).isEqualTo(2);

        dongHo.tien(Duration.ofMinutes(1));
        BoDoApiGanDay.SoLieu het = boDo.docSoLieu();
        assertThat(het.tongYeuCau()).isZero();
        assertThat(het.p95TimKiemMs()).isNull();

        boDo.ghiNhan(NhomApi.TIM_KIEM, 200, 7 * MS); // cùng ô phút (60 phút sau) phải xóa số cũ
        BoDoApiGanDay.SoLieu moi = boDo.docSoLieu();
        assertThat(moi.tongYeuCau()).isEqualTo(1);
        assertThat(moi.soLoi()).isZero();
        assertThat(moi.p95TimKiemMs()).isEqualTo(7.0);
    }

    private static final class DongHo extends Clock {
        private Instant now;

        DongHo(Instant now) {
            this.now = now;
        }

        void tien(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
