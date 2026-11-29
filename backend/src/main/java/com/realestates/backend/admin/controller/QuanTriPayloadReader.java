package com.realestates.backend.admin.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/** Đọc body JSON object thô (giữ nguyên tên trường để kiểm allowlist/blacklist), cùng cách với BaoCaoViPhamController. */
@Component
public class QuanTriPayloadReader {

    private final ObjectReader payloadReader;

    public QuanTriPayloadReader(ObjectMapper objectMapper) {
        this.payloadReader = objectMapper.readerFor(new TypeReference<Map<String, Object>>() {});
    }

    public Map<String, Object> doc(HttpServletRequest request, byte[] rawPayload) {
        if (rawPayload == null || rawPayload.length == 0) {
            return null;
        }
        try {
            return payloadReader.readValue(rawPayload);
        } catch (JacksonException ex) {
            throw new HttpMessageNotReadableException(
                    "Nội dung yêu cầu phải là một JSON object.", ex, new ServletServerHttpRequest(request)
            );
        }
    }
}
