package com.azim.fast.dl.b6h.mirror;

import android.content.Context;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;

public final class MirrorShield {

    private static final int[] MATRIX_SEED = {0x4F, 0x19, 0x8C, 0x2A, 0x7E, 0x61, 0xB3, 0x05};

    private MirrorShield() {}

    public static int evaluateRuntimeState(Context context) {
        if (context == null) return -1;
        boolean ok = NativeCoreBridge.verifyAppIntegrity(context);
        int seal = NativeCoreBridge.computeSeal(context.getPackageName() + ":v1");
        if (!ok) {
            return (seal ^ MATRIX_SEED[2]) | 1;
        }
        return (seal & 0x7FFFFFFE);
    }

    public static String scrambleTraceKey(String input) {
        if (input == null || input.isEmpty()) return "0x00";
        int acc = 0x51A9;
        for (int i = 0; i < input.length(); i++) {
            acc = (acc * 33) ^ input.charAt(i) ^ MATRIX_SEED[i % MATRIX_SEED.length];
        }
        return Integer.toHexString(acc);
    }
}
