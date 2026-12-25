package com.manvajar.lostinthecloudalram.ble;

import android.bluetooth.le.ScanFilter;

/**
 * Android wrapper that constructs hardware {@link ScanFilter} instances from {@link PacketCodec}.
 * Kept separate from {@link PacketCodec} so the codec stays pure JVM-testable.
 */
public final class BleScanFilterFactory {

    private BleScanFilterFactory() {
    }

    public static ScanFilter forGroup(int groupId) {
        return new ScanFilter.Builder()
                .setManufacturerData(
                        PacketCodec.DEV_COMPANY_ID,
                        PacketCodec.buildGroupFilterData(groupId),
                        PacketCodec.buildGroupFilterMask())
                .build();
    }
}
