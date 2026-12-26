package com.manvajar.lostinthecloudalram.group;

import android.graphics.Bitmap;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.journeyapps.barcodescanner.BarcodeEncoder;
import com.journeyapps.barcodescanner.ScanOptions;

import java.util.EnumMap;
import java.util.Map;

/**
 * Offline ZXing wrapper generating high-contrast QR bitmaps and configuring the portrait scanner.
 */
public final class QrHelper {

    public static final int DEFAULT_QR_SIZE_PX = 640;

    private QrHelper() {
    }

    public static Bitmap renderQrBitmap(int groupId, String groupName, int sizePx)
            throws WriterException {
        String payload = QrPayloadCodec.encode(groupId, groupName);
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        hints.put(EncodeHintType.MARGIN, 3);
        BarcodeEncoder encoder = new BarcodeEncoder();
        return encoder.encodeBitmap(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints);
    }

    public static ScanOptions buildScanOptions() {
        ScanOptions options = new ScanOptions();
        options.setCaptureActivity(QrCaptureActivity.class);
        options.setDesiredBarcodeFormats(ScanOptions.QR_CODE);
        options.setCameraId(0);
        options.setPrompt("Point at the family group QR code");
        options.setBeepEnabled(false);
        options.setBarcodeImageEnabled(false);
        options.setOrientationLocked(true);
        return options;
    }
}
