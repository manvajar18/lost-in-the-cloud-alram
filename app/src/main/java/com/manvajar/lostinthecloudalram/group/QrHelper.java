package com.manvajar.lostinthecloudalram.group;

import android.graphics.Bitmap;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.journeyapps.barcodescanner.BarcodeEncoder;
import com.journeyapps.barcodescanner.ScanOptions;

/**
 * Offline ZXing wrapper generating QR bitmaps and configuring the camera scanner.
 */
public final class QrHelper {

    public static final int DEFAULT_QR_SIZE_PX = 512;

    private QrHelper() {
    }

    public static Bitmap renderQrBitmap(int groupId, String groupName, int sizePx)
            throws WriterException {
        String payload = QrPayloadCodec.encode(groupId, groupName);
        BarcodeEncoder encoder = new BarcodeEncoder();
        return encoder.encodeBitmap(payload, BarcodeFormat.QR_CODE, sizePx, sizePx);
    }

    public static ScanOptions buildScanOptions() {
        ScanOptions options = new ScanOptions();
        options.setDesiredBarcodeFormats(ScanOptions.QR_CODE);
        options.setPrompt("Scan family group QR code");
        options.setBeepEnabled(false);
        options.setBarcodeImageEnabled(false);
        options.setOrientationLocked(false);
        return options;
    }
}
