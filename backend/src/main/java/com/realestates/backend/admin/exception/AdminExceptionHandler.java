package com.realestates.backend.admin.exception;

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

@Order(Ordered.HIGHEST_PRECEDENCE + 7)
@RestControllerAdvice
public class AdminExceptionHandler {

    @ExceptionHandler(AdminNotFoundException.class)
    public ResponseEntity<LoiApiResponse> handleNotFound(AdminNotFoundException ex, HttpServletRequest request) {
        return AuthExceptionHandler.buildErrorResponse(
                HttpStatus.NOT_FOUND,
                ex.getMaLoi(),
                ex.getMessage(),
                List.of(),
                request
        );
    }

    @ExceptionHandler(AdminConflictException.class)
    public ResponseEntity<LoiApiResponse> handleConflict(AdminConflictException ex, HttpServletRequest request) {
        return AuthExceptionHandler.buildErrorResponse(
                HttpStatus.CONFLICT,
                ex.getMaLoi(),
                ex.getMessage(),
                List.of(),
                request
        );
    }
}
