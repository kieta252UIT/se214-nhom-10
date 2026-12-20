-- Sổ link thanh toán payOS do adapter cổng tự giữ: ánh xạ mã yêu cầu nạp <-> orderCode/paymentLinkId
-- và kết quả cuối payOS đã báo. Tách khỏi giao_dich_vi để làm nguồn đối soát.
CREATE TABLE se214.phien_payos (
    ma_yeu_cau_nap text PRIMARY KEY,
    order_code bigint NOT NULL UNIQUE CHECK (order_code > 0 AND order_code <= 9007199254740991),
    payment_link_id text UNIQUE,
    url_thanh_toan text,
    so_tien_vnd bigint NOT NULL CHECK (so_tien_vnd > 0),
    tao_luc timestamptz NOT NULL,
    han_thanh_toan timestamptz NOT NULL,
    trang_thai text NOT NULL DEFAULT 'cho_thanh_toan'
        CHECK (trang_thai IN ('cho_thanh_toan', 'thanh_cong', 'da_huy')),
    so_tien_da_thu_vnd bigint,
    thu_tien_luc timestamptz,
    da_nhan_webhook boolean NOT NULL DEFAULT false,
    cap_nhat_luc timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_phien_payos_thanh_cong CHECK (
        trang_thai <> 'thanh_cong' OR (so_tien_da_thu_vnd IS NOT NULL AND thu_tien_luc IS NOT NULL)
    )
);

CREATE INDEX ix_phien_payos_cho ON se214.phien_payos (tao_luc) WHERE trang_thai = 'cho_thanh_toan';
CREATE INDEX ix_phien_payos_thu ON se214.phien_payos (thu_tien_luc) WHERE trang_thai = 'thanh_cong';
