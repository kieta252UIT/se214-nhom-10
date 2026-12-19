package com.realestates.backend.admin.controller;

import com.realestates.backend.admin.application.BoDoApiGanDay;
import com.realestates.backend.admin.application.BoDoApiGanDay.NhomApi;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ghi nhận mọi yêu cầu {@code /api/**} (trừ chính API giám sát) vào {@link BoDoApiGanDay}. Đứng ngoài cùng để đếm cả
 * phản hồi 401/403/400 do filter bảo mật trả về; ngoại lệ lọt ra ngoài được tính là 500.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DoApiGanDayFilter extends OncePerRequestFilter {

    static final String API_GIAM_SAT = "/api/admin/monitoring/overview";

    private final BoDoApiGanDay boDo;

    public DoApiGanDayFilter(BoDoApiGanDay boDo) {
        this.boDo = Objects.requireNonNull(boDo);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String duongDan = duongDan(request);
        return !duongDan.startsWith("/api/") || duongDan.equals(API_GIAM_SAT);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long batDau = System.nanoTime();
        boolean loi = true;
        try {
            chain.doFilter(request, response);
            loi = false;
        } finally {
            boDo.ghiNhan(nhom(request), loi ? 500 : response.getStatus(), System.nanoTime() - batDau);
        }
    }

    static NhomApi nhom(HttpServletRequest request) {
        if (!"GET".equals(request.getMethod())) {
            return NhomApi.KHAC;
        }
        return switch (duongDan(request)) {
            case "/api/listings", "/api/listings/" -> NhomApi.TIM_KIEM;
            case "/api/recommendations", "/api/recommendations/" -> NhomApi.GOI_Y;
            default -> NhomApi.KHAC;
        };
    }

    private static String duongDan(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        return context != null && !context.isEmpty() && uri.startsWith(context) ? uri.substring(context.length()) : uri;
    }
}
