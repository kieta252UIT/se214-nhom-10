package com.realestates.backend.report.exception;

import com.realestates.backend.auth.dto.LoiApiResponse;
import com.realestates.backend.auth.exception.AuthExceptionHandler;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE + 6)
@RestControllerAdvice
public class ReportExceptionHandler {

    @ExceptionHandler(ReportConflictException.class)
    public ResponseEntity<LoiApiResponse> handleReportConflict(
            ReportConflictException ex,
            HttpServletRequest request
    ) {
        return AuthExceptionHandler.buildErrorResponse(
                HttpStatus.CONFLICT,
                ex.getMaLoi(),
                ex.getMessage(),
                List.of(),
                request
        );
    }

    @ExceptionHandler(ReportRateLimitExceededException.class)
    public ResponseEntity<LoiApiResponse> handleReportRateLimit(
            ReportRateLimitExceededException ex,
            HttpServletRequest request
    ) {
        return AuthExceptionHandler.buildErrorResponse(
                HttpStatus.TOO_MANY_REQUESTS,
                ex.getMaLoi(),
                ex.getMessage(),
                List.of(),
                request
        );
    }

    @ExceptionHandler(ReportNotFoundException.class)
    public ResponseEntity<LoiApiResponse> handleReportNotFound(
            ReportNotFoundException ex,
            HttpServletRequest request
    ) {
        return AuthExceptionHandler.buildErrorResponse(
                HttpStatus.NOT_FOUND,
                ex.getMaLoi(),
                ex.getMessage(),
                List.of(),
                request
        );
    }
}
