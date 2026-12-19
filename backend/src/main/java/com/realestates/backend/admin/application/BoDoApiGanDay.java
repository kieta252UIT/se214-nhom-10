package com.realestates.backend.admin.application;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Bộ đo yêu cầu API của chính instance này trong {@link #CUA_SO} gần nhất (UC-21), dùng cho giám sát vận hành.
 * <ul>
 *   <li>Tỷ lệ lỗi = số phản hồi 5xx (hoặc ngoại lệ chưa xử lý) / tổng yêu cầu {@code /api/**}; 4xx là lỗi phía gọi,
 *   không tính.</li>
 *   <li>P95 = phân vị 95 theo hạng gần nhất của thời gian xử lý các yêu cầu 2xx tìm kiếm ({@code GET /api/listings}) và
 *   gợi ý ({@code GET /api/recommendations}).</li>
 * </ul>
 * Lưu theo từng phút trong bộ nhớ, mất khi khởi động lại; mỗi phút giữ tối đa {@link #MAU_TOI_DA_MOI_PHUT} mẫu thời gian
 * mỗi nhóm (lấy mẫu ngẫu nhiên đều khi vượt), còn số đếm luôn đủ. Khi gộp các phút, mỗi mẫu được tính trọng số
 * (số yêu cầu của phút / số mẫu giữ lại), nên P95 là chính xác khi phút chưa phải lấy mẫu và là ước lượng khi đã lấy mẫu.
 */
@Component
public class BoDoApiGanDay {

    public static final Duration CUA_SO = Duration.ofMinutes(60);
    static final int MAU_TOI_DA_MOI_PHUT = 2000;
    private static final int SO_PHUT = (int) CUA_SO.toMinutes();

    public enum NhomApi { TIM_KIEM, GOI_Y, KHAC }

    /** {@code p95...Ms} null khi trong cửa sổ không có yêu cầu thành công của nhóm đó. */
    public record SoLieu(long tongYeuCau, long soLoi, Double p95TimKiemMs, Double p95GoiYMs) {
    }

    private static final class Phut {
        long phut = Long.MIN_VALUE;
        long tong;
        long loi;
        final MauThoiGian timKiem = new MauThoiGian();
        final MauThoiGian goiY = new MauThoiGian();

        void datLai(long phutMoi) {
            phut = phutMoi;
            tong = 0;
            loi = 0;
            timKiem.datLai();
            goiY.datLai();
        }
    }

    private static final class MauThoiGian {
        long[] nanos = new long[16];
        int soMau;
        long daThay;

        void datLai() {
            soMau = 0;
            daThay = 0;
        }

        void them(long giaTri) {
            daThay++;
            if (soMau < MAU_TOI_DA_MOI_PHUT) {
                if (soMau == nanos.length) {
                    nanos = Arrays.copyOf(nanos, Math.min(nanos.length * 2, MAU_TOI_DA_MOI_PHUT));
                }
                nanos[soMau++] = giaTri;
                return;
            }
            long viTri = ThreadLocalRandom.current().nextLong(daThay);
            if (viTri < MAU_TOI_DA_MOI_PHUT) {
                nanos[(int) viTri] = giaTri;
            }
        }
    }

    private final Clock clock;
    private final Phut[] vong = new Phut[SO_PHUT];

    @Autowired
    public BoDoApiGanDay() {
        this(Clock.systemUTC());
    }

    public BoDoApiGanDay(Clock clock) {
        this.clock = Objects.requireNonNull(clock);
        for (int i = 0; i < vong.length; i++) {
            vong[i] = new Phut();
        }
    }

    public synchronized void ghiNhan(NhomApi nhom, int status, long thoiGianNanos) {
        long phut = phutHienTai();
        Phut p = vong[(int) Math.floorMod(phut, (long) SO_PHUT)];
        if (p.phut != phut) {
            p.datLai(phut);
        }
        p.tong++;
        if (status >= 500) {
            p.loi++;
        }
        if (status >= 200 && status < 300) {
            if (nhom == NhomApi.TIM_KIEM) {
                p.timKiem.them(thoiGianNanos);
            } else if (nhom == NhomApi.GOI_Y) {
                p.goiY.them(thoiGianNanos);
            }
        }
    }

    public synchronized SoLieu docSoLieu() {
        long hienTai = phutHienTai();
        long tong = 0, loi = 0;
        List<MauPhut> timKiem = new ArrayList<>(), goiY = new ArrayList<>();
        for (Phut p : vong) {
            // Phút hiện tại đang chạy dở được tính, nên cửa sổ là SO_PHUT - 1 phút trọn cộng phút hiện tại.
            if (p.phut > hienTai - SO_PHUT && p.phut <= hienTai) {
                tong += p.tong;
                loi += p.loi;
                timKiem.add(MauPhut.cua(p.timKiem));
                goiY.add(MauPhut.cua(p.goiY));
            }
        }
        return new SoLieu(tong, loi, p95Ms(timKiem), p95Ms(goiY));
    }

    /** Mẫu giữ lại của một phút và số yêu cầu thật mà chúng đại diện. */
    record MauPhut(long[] nanos, long soYeuCau) {
        static MauPhut cua(MauThoiGian m) {
            return new MauPhut(Arrays.copyOf(m.nanos, m.soMau), m.daThay);
        }
    }

    /**
     * Phân vị 95 theo hạng gần nhất (nearest-rank) trên tổng số yêu cầu thật: mỗi mẫu của một phút mang trọng số
     * {@code soYeuCau / số mẫu}. Đổi sang ms, làm tròn 1 chữ số thập phân; không có mẫu thì null.
     */
    static Double p95Ms(List<MauPhut> cacPhut) {
        long tongYeuCau = 0;
        List<double[]> mau = new ArrayList<>(); // {nanos, trọng số}
        for (MauPhut p : cacPhut) {
            if (p.nanos().length == 0 || p.soYeuCau() == 0) {
                continue;
            }
            double trongSo = (double) p.soYeuCau() / p.nanos().length;
            for (long n : p.nanos()) {
                mau.add(new double[]{n, trongSo});
            }
            tongYeuCau += p.soYeuCau();
        }
        if (mau.isEmpty()) {
            return null;
        }
        mau.sort((a, b) -> Double.compare(a[0], b[0]));
        long hang = (95 * tongYeuCau + 99) / 100; // ceil(0.95 × tổng) bằng số nguyên
        double congDon = 0;
        double ketQua = mau.get(mau.size() - 1)[0];
        for (double[] m : mau) {
            congDon += m[1];
            if (congDon >= hang - 1e-9) {
                ketQua = m[0];
                break;
            }
        }
        return Math.round(ketQua / 100_000.0) / 10.0;
    }

    private long phutHienTai() {
        return Math.floorDiv(clock.millis(), 60_000L);
    }
}
