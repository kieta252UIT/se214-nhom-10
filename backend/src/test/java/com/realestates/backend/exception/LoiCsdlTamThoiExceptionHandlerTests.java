package com.realestates.backend.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.realestates.backend.admin.exception.AdminExceptionHandler;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.complaint.application.AnhKhieuNaiService;
import com.realestates.backend.complaint.application.KhieuNaiService;
import com.realestates.backend.complaint.controller.KhieuNaiController;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.listing.exception.ListingExceptionHandler;
import com.realestates.backend.report.exception.ReportExceptionHandler;
import com.realestates.backend.wallet.application.QuanLyGoiDayTinApplicationService;
import com.realestates.backend.wallet.controller.QuanLyGoiDayTinController;
import com.realestates.backend.wallet.exception.WalletPackageExceptionHandler;
import java.sql.SQLException;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.support.SQLStateSQLExceptionTranslator;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.UnexpectedRollbackException;

/**
 * NFR-04: khi PostgreSQL gián đoạn giữa giao dịch, mua gói và gửi khiếu nại trả 503 TAM_GIAN_DOAN như webhook nạp ví
 * và đăng tin; vi phạm ràng buộc hay lỗi lập trình vẫn là 500. Advice được nạp xáo trộn (Global trước) để kiểm thứ
 * tự ưu tiên theo {@code @Order}, không theo thứ tự đăng ký.
 */
class LoiCsdlTamThoiExceptionHandlerTests {
    private static final SQLStateSQLExceptionTranslator DICH_SQLSTATE = new SQLStateSQLExceptionTranslator();

    private final QuanLyGoiDayTinApplicationService muaGoi = mock(QuanLyGoiDayTinApplicationService.class);
    private final KhieuNaiService khieuNai = mock(KhieuNaiService.class);
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        AuthSessionCookieConfig cookies = new AuthSessionCookieConfig();
        ReflectionTestUtils.setField(cookies, "sessionCookieName", AuthSessionCookieConfig.SESSION_COOKIE_NAME);
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new QuanLyGoiDayTinController(muaGoi, cookies),
                        new KhieuNaiController(khieuNai, mock(AnhKhieuNaiService.class), cookies))
                .setControllerAdvice(new GlobalApiExceptionHandler(), new LoiCsdlTamThoiExceptionHandler(),
                        new AdminExceptionHandler(), new ReportExceptionHandler(), new WalletPackageExceptionHandler(),
                        new ListingExceptionHandler(), new AuthExceptionHandler())
                .build();
    }

    /** PgJDBC ném PSQLException (SQLException thường) nên JdbcTemplate dịch theo SQLState. */
    private static RuntimeException tuSqlState(String sqlState, String thongDiep) {
        return DICH_SQLSTATE.translate("nfr04", "INSERT ...", new SQLException(thongDiep, sqlState));
    }

    static Stream<Arguments> loiTamThoi() {
        return Stream.of(
                Arguments.of("57P01 PostgreSQL dừng (docker stop)",
                        (Supplier<RuntimeException>) () -> tuSqlState("57P01",
                                "FATAL: terminating connection due to administrator command")),
                Arguments.of("08006 kết nối đứt giữa giao dịch",
                        (Supplier<RuntimeException>) () -> tuSqlState("08006",
                                "An I/O error occurred while sending to the backend.")),
                Arguments.of("Không lấy được kết nối từ pool",
                        (Supplier<RuntimeException>) () -> new CannotGetJdbcConnectionException("pool hết hạn chờ")),
                Arguments.of("Không mở được transaction",
                        (Supplier<RuntimeException>) () -> new CannotCreateTransactionException("Could not open JDBC Connection")),
                Arguments.of("Commit/rollback JDBC hỏng do mất kết nối",
                        (Supplier<RuntimeException>) () -> new TransactionSystemException("Could not roll back JDBC transaction")),
                Arguments.of("Quá thời gian truy vấn",
                        (Supplier<RuntimeException>) () -> new QueryTimeoutException("canceling statement due to statement timeout")),
                Arguments.of("Không lấy được khóa",
                        (Supplier<RuntimeException>) () -> new CannotAcquireLockException("lock timeout")),
                Arguments.of("Lỗi tạm thời bị bọc trong cause",
                        (Supplier<RuntimeException>) () -> new IllegalStateException("bọc",
                                new DataAccessResourceFailureException("mất kết nối")))
        );
    }

    static Stream<Arguments> loiKhongTamThoi() {
        return Stream.of(
                Arguments.of("Trùng khóa ý định không phát lại được",
                        (Supplier<RuntimeException>) () -> new DuplicateKeyException("uq_giao_dich_vi_y_dinh")),
                Arguments.of("Vi phạm ràng buộc",
                        (Supplier<RuntimeException>) () -> new DataIntegrityViolationException("ck_so_du_khong_am")),
                Arguments.of("23505 dịch theo SQLState",
                        (Supplier<RuntimeException>) () -> tuSqlState("23505", "duplicate key value")),
                Arguments.of("Sai cú pháp SQL",
                        (Supplier<RuntimeException>) () -> new BadSqlGrammarException("nfr04", "SELEC", new SQLException("x", "42601"))),
                Arguments.of("Rollback ngoài ý muốn do lỗi lập trình",
                        (Supplier<RuntimeException>) () -> new UnexpectedRollbackException("rollback-only"))
        );
    }

    private MockHttpServletRequestBuilder yeuCauMuaGoi() {
        return post("/api/listings/{id}/boost-purchases", UUID.randomUUID())
                .header("Idempotency-Key", "nfr04-mua")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"maGoi\":\"GOI_7_NGAY\",\"dongYCongDon\":false}");
    }

    private MockHttpServletRequestBuilder yeuCauKhieuNai() {
        return post("/api/me/complaints")
                .header("Idempotency-Key", "nfr04-khieu-nai")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"giaoDichGocId\":\"" + UUID.randomUUID() + "\",\"lyDo\":\"x\"}");
    }

    @ParameterizedTest(name = "mua gói: {0} -> 503")
    @MethodSource("loiTamThoi")
    void muaGoiTra503KhiCsdlGianDoan(String ten, Supplier<RuntimeException> loi) throws Exception {
        when(muaGoi.muaGoi(any(), any(), any(), any())).thenThrow(loi.get());
        mockMvc.perform(yeuCauMuaGoi())
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.maLoi").value("TAM_GIAN_DOAN"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @ParameterizedTest(name = "khiếu nại: {0} -> 503")
    @MethodSource("loiTamThoi")
    void khieuNaiTra503KhiCsdlGianDoan(String ten, Supplier<RuntimeException> loi) throws Exception {
        when(khieuNai.gui(any(), any(), any())).thenThrow(loi.get());
        mockMvc.perform(yeuCauKhieuNai())
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.maLoi").value("TAM_GIAN_DOAN"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @ParameterizedTest(name = "mua gói: {0} -> vẫn 500")
    @MethodSource("loiKhongTamThoi")
    void muaGoiGiu500ChoLoiKhongTamThoi(String ten, Supplier<RuntimeException> loi) throws Exception {
        when(muaGoi.muaGoi(any(), any(), any(), any())).thenThrow(loi.get());
        mockMvc.perform(yeuCauMuaGoi())
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.maLoi").value("LOI_HE_THONG"));
    }

    @ParameterizedTest(name = "khiếu nại: {0} -> vẫn 500")
    @MethodSource("loiKhongTamThoi")
    void khieuNaiGiu500ChoLoiKhongTamThoi(String ten, Supplier<RuntimeException> loi) throws Exception {
        when(khieuNai.gui(any(), any(), any())).thenThrow(loi.get());
        mockMvc.perform(yeuCauKhieuNai())
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.maLoi").value("LOI_HE_THONG"));
    }

    @Test
    @DisplayName("Advice nghiệp vụ đứng trước vẫn giữ mã riêng; 57P01/08006 được dịch thành DataAccessResourceFailure")
    void thuTuUuTienVaDichSqlState() throws Exception {
        when(muaGoi.muaGoi(any(), any(), any(), any()))
                .thenThrow(new InsufficientPermissionException("Chỉ vai trò Người dùng mới được phép mua gói đẩy tin."));
        mockMvc.perform(yeuCauMuaGoi()).andExpect(status().isForbidden());

        assertThat(tuSqlState("57P01", "admin shutdown")).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(tuSqlState("08006", "io")).isInstanceOf(DataAccessResourceFailureException.class);
    }
}
