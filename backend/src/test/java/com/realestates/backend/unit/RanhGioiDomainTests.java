package com.realestates.backend.unit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** TS1-003: mã trong các gói domain không nhập Spring, JPA, HTTP hoặc SQL. */
class RanhGioiDomainTests {

    private static final Pattern NHAP_BI_CAM = Pattern.compile(
            "^import\\s+(static\\s+)?(org\\.springframework|jakarta\\.|javax\\.persistence|javax\\.sql|java\\.sql|"
                    + "org\\.hibernate|java\\.net\\.http|org\\.apache\\.http)",
            Pattern.MULTILINE);

    @Test
    @DisplayName("Không có import persistence, framework hoặc HTTP trong gói domain")
    void domainKhongPhuThuocHaTang() throws IOException {
        Path goc = Path.of("src", "main", "java", "com", "realestates", "backend");
        List<String> viPham = new ArrayList<>();
        int[] soTep = {0};
        try (Stream<Path> tep = Files.walk(goc)) {
            for (Path p : tep.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> p.toString().replace('\\', '/').contains("/domain/")).toList()) {
                soTep[0]++;
                var khop = NHAP_BI_CAM.matcher(Files.readString(p, StandardCharsets.UTF_8));
                while (khop.find()) {
                    viPham.add(p + " -> " + khop.group());
                }
            }
        }
        assertThat(soTep[0]).isPositive();
        assertThat(viPham).isEmpty();
    }
}
