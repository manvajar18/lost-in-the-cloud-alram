package com.manvajar.lostinthecloudalram.group;

import android.view.View;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.journeyapps.barcodescanner.CaptureActivity;
import com.journeyapps.barcodescanner.DecoratedBarcodeView;
import com.journeyapps.barcodescanner.Size;
import com.manvajar.lostinthecloudalram.R;

/**
 * Portrait-locked QR scanner activity replacing ZXing's default {@code sensorLandscape}
 * CaptureActivity so scanning another phone vertically feels natural and never rotates the host.
 */
public class QrCaptureActivity extends CaptureActivity {

    @Override
    protected DecoratedBarcodeView initializeContent() {
        setContentView(R.layout.activity_qr_capture);

        WindowInsetsControllerCompat controller =
                new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(false);

        DecoratedBarcodeView barcodeView = findViewById(R.id.zxing_barcode_scanner);
        View topBar = findViewById(R.id.qrTopBar);
        TextView statusHint = barcodeView.getStatusView();
        View root = findViewById(R.id.qrRoot);
        View closeBtn = findViewById(R.id.btnQrClose);
        if (closeBtn != null) {
            closeBtn.setOnClickListener(v -> finish());
        }

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            if (topBar != null) {
                topBar.setPadding(
                        topBar.getPaddingLeft(),
                        bars.top + dp(12),
                        topBar.getPaddingRight(),
                        dp(12));
            }
            if (statusHint != null) {
                android.view.ViewGroup.MarginLayoutParams lp =
                        (android.view.ViewGroup.MarginLayoutParams) statusHint.getLayoutParams();
                lp.bottomMargin = bars.bottom + dp(32);
                statusHint.setLayoutParams(lp);
            }
            return insets;
        });

        int boxSizePx = dp(260);
        barcodeView.getBarcodeView().setFramingRectSize(new Size(boxSizePx, boxSizePx));
        if (statusHint != null) {
            statusHint.setText(R.string.prompt_scan_qr);
        }
        return barcodeView;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
