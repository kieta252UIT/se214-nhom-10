package com.realestates.backend.exception;

import com.realestates.backend.auth.dto.LoiApiResponse;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Ánh xạ lỗi hạ tầng CSDL tạm thời sang {@code 503 TAM_GIAN_DOAN} cho mọi API (NFR-04): mất kết nối hoặc
 * PostgreSQL dừng giữa giao dịch, không mở được transaction, commit/rollback hỏng vì kết nối đứt, quá thời gian,
 * khóa/serialization tạm thời. Client được phép thử lại cùng Idempotency-Key; giao dịch dở đã rollback.
 *
 * <p>Thứ tự ưu tiên (Spring duyệt advice theo {@link Order}, mỗi advice khớp cả ngoại lệ lẫn chuỗi cause):
 * <ol>
 *   <li>{@code @ExceptionHandler} cục bộ trong controller luôn thắng, ví dụ {@code NapViController} vẫn trả 503
 *       cho mọi {@code DataAccessException} của webhook và nạp ví.</li>
 *   <li>Các advice nghiệp vụ ({@code AuthExceptionHandler} HIGHEST, Listing +5, Report/Wallet +6, Admin +7) xử lý
 *       trước, nên ngoại lệ nghiệp vụ có cause là lỗi CSDL (như {@code AuthProviderUnavailableException}) giữ mã riêng.</li>
 *   <li>Advice này (+100) chỉ bắt các lớp lỗi tạm thời bên dưới, kể cả khi bị bọc trong cause.</li>
 *   <li>{@link GlobalApiExceptionHandler} (thấp nhất) bắt phần còn lại thành 500.</li>
 * </ol>
 *
 * <p>Cố ý không bắt {@code DataIntegrityViolationException}/{@code DuplicateKeyException} (vi phạm ràng buộc, dùng cho
 * replay/idempotency), {@code BadSqlGrammarException}, {@code UncategorizedSQLException},
 * {@code UnexpectedRollbackException} hay {@code IllegalTransactionStateException}: đó là lỗi dữ liệu hoặc lỗi lập
 * trình, thử lại không giúp gì nên vẫn là 500.
 */
@Order(Ordered.HIGHEST_PRECEDENCE + 100)
@RestControllerAdvice
public class LoiCsdlTamThoiExceptionHandler {
    public static final String MA_LOI = "TAM_GIAN_DOAN";
    static final String THONG_DIEP = "Hệ thống lưu trữ đang tạm gián đoạn. Vui lòng thử lại sau.";
    private static final Logger LOGGER = LoggerFactory.getLogger(LoiCsdlTamThoiExceptionHandler.class);

    @ExceptionHandler({
            // SQLState 08 (mất kết nối), 57 (PostgreSQL dừng: 57P01/57P02/57P03), 53; gồm cả CannotGetJdbcConnectionException
            DataAccessResourceFailureException.class,
            // Quá thời gian truy vấn, deadlock, không lấy được khóa, lỗi serialization, kết nối tạm thời
            TransientDataAccessException.class,
            RecoverableDataAccessException.class,
            // Không lấy được kết nối khi mở transaction
            CannotCreateTransactionException.class,
            // Commit/rollback JDBC hỏng vì kết nối đứt giữa giao dịch
            TransactionSystemException.class,
            TransactionTimedOutException.class
    })
    public ResponseEntity<LoiApiResponse> loiCsdlTamThoi(Exception ex, HttpServletRequest request) {
        LOGGER.error("CSDL tạm gián đoạn khi xử lý {} {}", request.getMethod(), request.getRequestURI(), ex);
        return AuthExceptionHandler.buildErrorResponse(HttpStatus.SERVICE_UNAVAILABLE, MA_LOI, THONG_DIEP,
                List.of(), request);
    }
}
