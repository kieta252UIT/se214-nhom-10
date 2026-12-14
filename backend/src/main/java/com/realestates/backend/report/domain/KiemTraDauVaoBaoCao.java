package com.realestates.backend.report.domain;

import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Kiểm tra đầu vào tĩnh của POST /api/listings/{listingId}/reports (UC-09, AC-06.2, KV-BC-04, KV-BC-05).
 * Domain thuần Java: không phụ thuộc Spring/HTTP/JPA.
 */
public final class KiemTraDauVaoBaoCao {

    public static final String TRUONG_LY_DO = "lyDo";
    public static final String TRUONG_MO_TA = "moTa";
    public static final String TRUONG_ANH_IDS = "anhIds";

    public static final int DO_DAI_LY_DO_TOI_DA = 200;
    public static final int DO_DAI_MO_TA_TOI_DA = 1000;
    public static final int SO_ANH_BANG_CHUNG_TOI_DA = 5;
    /** Ảnh bằng chứng chưa gắn hết hạn đúng mốc này (TS2-03). */
    public static final Duration TTL_ANH_TAM = Duration.ofHours(1);

    public static boolean anhTamDaHetHan(Instant taoLuc, Instant moc) {
        return !taoLuc.plus(TTL_ANH_TAM).isAfter(moc);
    }

    public static final Set<String> CAC_TRUONG_CHO_PHEP = Set.of(
            TRUONG_LY_DO,
            TRUONG_MO_TA,
            TRUONG_ANH_IDS
    );

    public record LoiTruong(String truong, String thongDiep) {
    }

    public record DauVaoHopLe(String lyDo, String moTa, List<UUID> anhIds) {
        public DauVaoHopLe {
            anhIds = anhIds == null ? List.of() : List.copyOf(anhIds);
        }
    }

    public record KetQua(DauVaoHopLe dauVao, List<LoiTruong> loi) {
        public boolean hopLe() {
            return loi.isEmpty() && dauVao != null;
        }
    }

    private KiemTraDauVaoBaoCao() {
    }

    public static KetQua kiemTra(Map<String, Object> rawPayload) {
        if (rawPayload == null) {
            return new KetQua(null, List.of(new LoiTruong(TRUONG_LY_DO, "Lý do báo cáo là bắt buộc.")));
        }

        List<LoiTruong> loi = new ArrayList<>();

        // So khớp nguyên tên trường JSON (không trim) với allowlist của yêu cầu báo cáo
        for (String key : rawPayload.keySet()) {
            if (key == null || !CAC_TRUONG_CHO_PHEP.contains(key)) {
                loi.add(new LoiTruong(
                        key == null ? "" : key,
                        "Trường không được phép trong yêu cầu gửi báo cáo vi phạm."
                ));
            }
        }

        String lyDo = null;
        Object lyDoRaw = rawPayload.get(TRUONG_LY_DO);
        if (!(lyDoRaw instanceof String s) || s.isBlank()) {
            loi.add(new LoiTruong(TRUONG_LY_DO, "Lý do báo cáo là bắt buộc và không được để trống."));
        } else {
            String trimmed = s.trim();
            if (trimmed.length() > DO_DAI_LY_DO_TOI_DA) {
                loi.add(new LoiTruong(TRUONG_LY_DO, "Lý do báo cáo tối đa " + DO_DAI_LY_DO_TOI_DA + " ký tự."));
            } else {
                lyDo = trimmed;
            }
        }

        String moTa = null;
        if (rawPayload.containsKey(TRUONG_MO_TA) && rawPayload.get(TRUONG_MO_TA) != null) {
            Object moTaRaw = rawPayload.get(TRUONG_MO_TA);
            if (!(moTaRaw instanceof String s)) {
                loi.add(new LoiTruong(TRUONG_MO_TA, "Mô tả báo cáo phải là chuỗi ký tự."));
            } else {
                String trimmed = s.trim();
                if (trimmed.length() > DO_DAI_MO_TA_TOI_DA) {
                    loi.add(new LoiTruong(TRUONG_MO_TA, "Mô tả báo cáo tối đa " + DO_DAI_MO_TA_TOI_DA + " ký tự."));
                } else if (!trimmed.isEmpty()) {
                    moTa = trimmed;
                }
            }
        }

        List<UUID> anhIds = List.of();
        if (rawPayload.containsKey(TRUONG_ANH_IDS) && rawPayload.get(TRUONG_ANH_IDS) != null) {
            Object anhIdsRaw = rawPayload.get(TRUONG_ANH_IDS);
            if (!(anhIdsRaw instanceof List<?> rawList)) {
                loi.add(new LoiTruong(TRUONG_ANH_IDS, "Danh sách ảnh bằng chứng phải là một mảng mã UUID."));
            } else if (rawList.size() > SO_ANH_BANG_CHUNG_TOI_DA) {
                loi.add(new LoiTruong(
                        TRUONG_ANH_IDS,
                        "Mỗi báo cáo chỉ được đính kèm tối đa " + SO_ANH_BANG_CHUNG_TOI_DA + " ảnh bằng chứng."
                ));
            } else {
                LinkedHashSet<UUID> parsed = new LinkedHashSet<>();
                boolean coLoiAnh = false;
                for (Object item : rawList) {
                    if (!(item instanceof String str) || str.isBlank()) {
                        coLoiAnh = true;
                        break;
                    }
                    try {
                        UUID id = UUID.fromString(str.trim());
                        if (!parsed.add(id)) {
                            loi.add(new LoiTruong(TRUONG_ANH_IDS, "Danh sách ảnh bằng chứng không được chứa mã ảnh trùng lặp."));
                            coLoiAnh = true;
                            break;
                        }
                    } catch (IllegalArgumentException ex) {
                        coLoiAnh = true;
                        break;
                    }
                }
                if (coLoiAnh) {
                    if (loi.stream().noneMatch(e -> TRUONG_ANH_IDS.equals(e.truong()))) {
                        loi.add(new LoiTruong(TRUONG_ANH_IDS, "Mỗi phần tử trong anhIds phải là UUID hợp lệ."));
                    }
                } else {
                    anhIds = List.copyOf(parsed);
                }
            }
        }

        if (!loi.isEmpty()) {
            return new KetQua(null, List.copyOf(loi));
        }
        return new KetQua(new DauVaoHopLe(lyDo, moTa, anhIds), List.of());
    }

    /**
     * Trích xuất các UUID hợp lệ (không trùng) từ trường anhIds của payload thô để phục vụ dọn ảnh tạm
     * khi yêu cầu báo cáo mới bị từ chối ở bước kiểm tra đầu vào (KV-BC-04, KV-BC-05d).
     */
    public static List<UUID> trichXuatAnhIdsHopLe(Map<String, Object> rawPayload) {
        if (rawPayload == null) {
            return List.of();
        }
        Object raw = rawPayload.get(TRUONG_ANH_IDS);
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<UUID> ids = new LinkedHashSet<>();
        for (Object item : list) {
            if (item instanceof String str && !str.isBlank()) {
                try {
                    ids.add(UUID.fromString(str.trim()));
                } catch (IllegalArgumentException ignored) {
                    // Bỏ qua phần tử không phải UUID
                }
            }
        }
        return List.copyOf(ids);
    }
}
