package com.realestates.backend.report.domain;

import com.realestates.backend.auth.dto.FieldErrorItem;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class KiemTraQuyetDinhBaoCao {

    public static final String MA_LOI_DU_LIEU_KHONG_HOP_LE = "DU_LIEU_KHONG_HOP_LE";
    public static final String TRUONG_PHIEN_BAN_DA_DUYET_DA_XEM = "phienBanDaDuyetDaXemId";
    public static final String TRUONG_KET_LUAN = "ketLuan";
    public static final String TRUONG_LY_DO = "lyDo";
    public static final String KET_LUAN_XAC_NHAN = "xac_nhan_vi_pham";
    public static final String KET_LUAN_BAC_BO = "bac_bo";
    public static final int DO_DAI_LY_DO_TOI_DA = 1000;

    private static final Set<String> CAC_TRUONG_CHO_PHEP = Set.of(
            TRUONG_PHIEN_BAN_DA_DUYET_DA_XEM,
            TRUONG_KET_LUAN,
            TRUONG_LY_DO
    );

    private static final Pattern ETAG_MANH = Pattern.compile("^\"(0|[1-9][0-9]*)\"$");
    private static final Pattern UUID_CHUAN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    );

    public record DauVaoHopLe(UUID phienBanDaDuyetDaXemId, String ketLuan, String lyDo) {
    }

    public record KetQua(boolean hopLe, DauVaoHopLe dauVao, List<FieldErrorItem> loi) {
        public KetQua {
            loi = loi == null ? List.of() : List.copyOf(loi);
        }
    }

    private KiemTraQuyetDinhBaoCao() {
    }

    public static Long phanTichIfMatch(String rawIfMatch) {
        if (rawIfMatch == null || rawIfMatch.isBlank()) {
            return null;
        }
        Matcher matcher = ETAG_MANH.matcher(rawIfMatch.trim());
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Header If-Match không đúng định dạng ETag mạnh.");
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Header If-Match vượt quá phạm vi số nguyên.");
        }
    }

    public static KetQua kiemTra(Map<String, Object> rawPayload) {
        List<FieldErrorItem> loi = new ArrayList<>();
        if (rawPayload == null) {
            loi.add(new FieldErrorItem("body", MA_LOI_DU_LIEU_KHONG_HOP_LE, "Thiếu nội dung JSON."));
            return new KetQua(false, null, loi);
        }

        for (String key : rawPayload.keySet()) {
            if (key == null || !CAC_TRUONG_CHO_PHEP.contains(key)) {
                loi.add(new FieldErrorItem(
                        String.valueOf(key),
                        MA_LOI_DU_LIEU_KHONG_HOP_LE,
                        "Trường không được phép trong yêu cầu kết luận báo cáo."
                ));
            }
        }

        UUID phienBanDaDuyetDaXemId = null;
        Object phienBanTho = rawPayload.get(TRUONG_PHIEN_BAN_DA_DUYET_DA_XEM);
        if (phienBanTho instanceof String chuoi && UUID_CHUAN.matcher(chuoi.trim()).matches()) {
            phienBanDaDuyetDaXemId = UUID.fromString(chuoi.trim());
        } else {
            loi.add(new FieldErrorItem(
                    TRUONG_PHIEN_BAN_DA_DUYET_DA_XEM,
                    MA_LOI_DU_LIEU_KHONG_HOP_LE,
                    "Trường bắt buộc, phải là mã phiên bản dạng UUID."
            ));
        }

        String ketLuan = null;
        Object ketLuanTho = rawPayload.get(TRUONG_KET_LUAN);
        if (ketLuanTho instanceof String chuoi) {
            String trimmed = chuoi.trim();
            if (KET_LUAN_XAC_NHAN.equals(trimmed) || KET_LUAN_BAC_BO.equals(trimmed)) {
                ketLuan = trimmed;
            }
        }
        if (ketLuan == null) {
            loi.add(new FieldErrorItem(
                    TRUONG_KET_LUAN,
                    MA_LOI_DU_LIEU_KHONG_HOP_LE,
                    "Trường bắt buộc, chỉ nhận: xac_nhan_vi_pham, bac_bo."
            ));
        }

        String lyDo = null;
        Object lyDoTho = rawPayload.get(TRUONG_LY_DO);
        if (!(lyDoTho instanceof String chuoi) || chuoi.isBlank()) {
            loi.add(new FieldErrorItem(
                    TRUONG_LY_DO,
                    MA_LOI_DU_LIEU_KHONG_HOP_LE,
                    "Lý do kết luận là bắt buộc và không được để trống."
            ));
        } else if (chuoi.trim().length() > DO_DAI_LY_DO_TOI_DA) {
            loi.add(new FieldErrorItem(
                    TRUONG_LY_DO,
                    MA_LOI_DU_LIEU_KHONG_HOP_LE,
                    "Lý do tối đa " + DO_DAI_LY_DO_TOI_DA + " ký tự."
            ));
        } else {
            lyDo = chuoi.trim();
        }

        if (!loi.isEmpty()) {
            return new KetQua(false, null, loi);
        }
        return new KetQua(true, new DauVaoHopLe(phienBanDaDuyetDaXemId, ketLuan, lyDo), List.of());
    }
}

