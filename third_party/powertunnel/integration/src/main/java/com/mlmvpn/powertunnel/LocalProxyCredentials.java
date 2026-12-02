package com.mlmvpn.powertunnel;

import java.security.SecureRandom;

/** Per-start local proxy secrets. Keep them in memory, never in logs or persistent preferences. */
public final class LocalProxyCredentials {
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();
    private LocalProxyCredentials() {}

    public static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        char[] chars = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            chars[2 * i] = HEX[(bytes[i] & 0xff) >>> 4];
            chars[2 * i + 1] = HEX[bytes[i] & 0x0f];
        }
        return new String(chars);
    }

    public static boolean isValid(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }
}
