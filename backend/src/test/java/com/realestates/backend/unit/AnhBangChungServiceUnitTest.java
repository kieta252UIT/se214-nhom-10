package com.realestates.backend.unit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.auth.exception.AuthValidationException;
import com.realestates.backend.listing.application.AnhStoragePort;
import com.realestates.backend.report.application.AnhBangChungService;
import com.realestates.backend.report.application.AnhBangChungService.TepTaiLen;
import com.realestates.backend.report.application.AnhBangChungStorage;
import com.realestates.backend.report.domain.AnhBangChungRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AnhBangChungServiceUnitTest {

    private final CurrentPermissionAndCsrfService quyen = mock(CurrentPermissionAndCsrfService.class);
    private final AnhBangChungRepository repository = mock(AnhBangChungRepository.class);
    private final AnhStoragePort storage = mock(AnhStoragePort.class);
    private final AnhBangChungService service = new AnhBangChungService(quyen, repository, new AnhBangChungStorage(storage));

    @Test
    void xoaBuSauLoiGhiDb() throws IOException {
        byte[] png = png(8);
        when(quyen.thucThiGhiCoKiemLaiQuyenTrongTransaction(eq("cookie"),
                eq(ThaoTacNghiepVu.TAI_ANH_BANG_CHUNG_BAO_CAO), isNull(), isNull(), isNull(), any()))
                .thenThrow(new IllegalStateException("DB unavailable"));

        assertThatThrownBy(() -> service.taiAnh("cookie", () -> new TepTaiLen(png, "image/png")))
                .isInstanceOf(AuthProviderUnavailableException.class);
        var order = inOrder(storage, quyen);
        var key = ArgumentCaptor.forClass(String.class);
        order.verify(storage).luu(key.capture(), eq(png), eq("image/png"));
        order.verify(quyen).thucThiGhiCoKiemLaiQuyenTrongTransaction(eq("cookie"),
                eq(ThaoTacNghiepVu.TAI_ANH_BANG_CHUNG_BAO_CAO), isNull(), isNull(), isNull(), any());
        order.verify(storage).xoaNeuTonTai(key.getValue());
    }

    @Test
    void tuChoiAnhQuaGioiHanDiemAnhVaMimeSai() throws IOException {
        byte[] anhQuaLon = png(4097);
        byte[] anhHopLe = png(8);
        assertThatThrownBy(() -> service.taiAnh("cookie", () -> new TepTaiLen(anhQuaLon, "image/png")))
                .isInstanceOf(AuthValidationException.class);
        assertThatThrownBy(() -> service.taiAnh("cookie", () -> new TepTaiLen(anhHopLe, "application/pdf")))
                .isInstanceOf(AuthValidationException.class);
        verifyNoInteractions(repository, storage);
    }

    private static byte[] png(int width) throws IOException {
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, 1, BufferedImage.TYPE_INT_RGB), "png", output);
        return output.toByteArray();
    }
}
