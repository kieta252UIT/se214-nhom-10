package com.realestates.backend.contract;

import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/** Ghi bằng chứng N03 khi bật -Dp5.evidence=true. Không ghi cookie, payload hoặc định danh. */
public final class P5HttpEvidence {
    private static final ObjectMapper JSON = new ObjectMapper();

    private P5HttpEvidence() {}

    public static void record(MvcResult result) {
        if (!Boolean.getBoolean("p5.evidence")) {
            return;
        }
        var request = result.getRequest();
        var response = result.getResponse();
        String path = request.getRequestURI().replaceAll("(?i)[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}", "{id}");
        String code = "-";
        if (response.getStatus() >= 400 && response.getContentType() != null
                && response.getContentType().contains("json")) {
            byte[] content = response.getContentAsByteArray();
            if (content.length > 0) {
                try {
                    String value = JSON.readTree(content).path("maLoi").asString("-");
                    if (value.matches("[A-Z0-9_]+")) {
                        code = value;
                    }
                } catch (tools.jackson.core.JacksonException ignored) {
                    // Giữ status, không ghi nội dung lỗi không hợp lệ.
                }
            }
        }
        System.out.printf("P5-HTTP %s %s %d %s%n", request.getMethod(), path, response.getStatus(), code);
    }
}
