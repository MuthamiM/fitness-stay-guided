package com.buddyapps.habittracker.auth;

import android.os.Build;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.buddyapps.habittracker.data.SettingsDao;

import java.security.KeyStore;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;

/** PIN storage + lockout. Never stores the PIN itself. */
public class PinStore {
    public static final int MIN_LEN = 6;
    public static final int MAX_LEN = 6;
    public static final int MAX_FAILS = 5;
    public static final long LOCKOUT_MS = 30_000L;
    private static final int ITERATIONS = 100_000;
    private static final int KEY_BITS = 256;
    private static final int SALT_BYTES = 16;

    private static final String KEY_SALT = "pin_salt";
    private static final String KEY_HASH = "pin_hash";
    private static final String KEY_FAILS = "pin_fails";
    private static final String KEY_LOCK_UNTIL = "pin_lock_until"; // wall-clock ms
    private static final String KEY_LOCK_UNTIL_ELAPSED = "pin_lock_until_elapsed"; // elapsedRealtime ms

    private static final String KS_ALIAS = "fitness.pin.v1";
    private static final String KEY_WRAP_CT = "pin_wrap_ct";
    private static final String KEY_WRAP_IV = "pin_wrap_iv";

    private final SettingsDao settings;

    public PinStore(SettingsDao settings) {
        this.settings = settings;
    }

    public boolean hasPin() {
        String salt = settings.get(KEY_SALT, null);
        String hash = settings.get(KEY_HASH, null);
        return salt != null && salt.length() > 0 && hash != null && hash.length() > 0;
    }

    public boolean isValidPinFormat(String pin) {
        if (pin == null) return false;
        if (pin.length() < MIN_LEN || pin.length() > MAX_LEN) return false;
        for (int i = 0; i < pin.length(); i++) {
            char c = pin.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    public boolean createPin(String pin) {
        if (!isValidPinFormat(pin)) return false;
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        String hash = hash(pin, salt);
        if (hash == null) return false;
        String saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP);
        settings.put(KEY_SALT, saltB64);
        settings.put(KEY_HASH, hash);
        settings.putInt(KEY_FAILS, 0);
        settings.putLong(KEY_LOCK_UNTIL, 0L);
        settings.putLong(KEY_LOCK_UNTIL_ELAPSED, 0L);
        // Best-effort device-bound wrap. Plain verifier remains as fallback.
        wrapVerifier(saltB64, hash);
        return true;
    }

    /** Returns true if PIN matches. Handles lockout/failure counting. */
    public VerifyResult verify(String pin) {
        long remaining = lockoutRemainingMs();
        if (remaining > 0) {
            return VerifyResult.locked(remaining);
        }
        if (!hasPin()) {
            return VerifyResult.noPin();
        }
        String saltB64 = settings.get(KEY_SALT, "");
        String expectedHash = settings.get(KEY_HASH, "");
        byte[] salt;
        try {
            salt = Base64.decode(saltB64, Base64.NO_WRAP);
        } catch (IllegalArgumentException e) {
            return VerifyResult.corrupt();
        }
        String actual = hash(pin == null ? "" : pin, salt);
        if (actual == null) return VerifyResult.corrupt();

        boolean matched = false;
        boolean usedWrapped = false;
        String wrappedCt = settings.get(KEY_WRAP_CT, "");
        String wrappedIv = settings.get(KEY_WRAP_IV, "");
        if (wrappedCt != null && wrappedCt.length() > 0 && wrappedIv != null && wrappedIv.length() > 0) {
            String unwrapped = unwrapVerifier(wrappedCt, wrappedIv);
            if (unwrapped != null) {
                // unwrapped format: saltB64 + ":" + hashB64
                String expectedPacked = saltB64 + ":" + expectedHash;
                if (constantTimeEquals(expectedPacked, unwrapped) && constantTimeEquals(expectedHash, actual)) {
                    matched = true;
                    usedWrapped = true;
                } else if (constantTimeEquals(expectedPacked, unwrapped)) {
                    // wrapped verifier matches stored record but entered pin hash differs (should not happen)
                    matched = false;
                    usedWrapped = true;
                } else {
                    // wrapped payload doesn't match stored plain verifier; fall back to plain.
                    usedWrapped = false;
                }
            }
            // unwrap failed (missing/invalidated key etc) => fall back to plain verifier.
        }

        if (!usedWrapped) {
            matched = constantTimeEquals(expectedHash, actual);
        }

        if (matched) {
            settings.putInt(KEY_FAILS, 0);
            settings.putLong(KEY_LOCK_UNTIL, 0L);
            settings.putLong(KEY_LOCK_UNTIL_ELAPSED, 0L);
            // Re-wrap on successful unlock when wrapped missing/invalid (best effort).
            if (!usedWrapped) {
                wrapVerifier(saltB64, expectedHash);
            }
            return VerifyResult.ok();
        }
        int fails = settings.getInt(KEY_FAILS, 0) + 1;
        settings.putInt(KEY_FAILS, fails);
        if (fails >= MAX_FAILS) {
            long untilWall = System.currentTimeMillis() + LOCKOUT_MS;
            long untilElapsed = SystemClock.elapsedRealtime() + LOCKOUT_MS;
            settings.putLong(KEY_LOCK_UNTIL, untilWall);
            settings.putLong(KEY_LOCK_UNTIL_ELAPSED, untilElapsed);
            settings.putInt(KEY_FAILS, 0); // reset counter after lockout starts
            return VerifyResult.locked(LOCKOUT_MS);
        }
        return VerifyResult.wrong(MAX_FAILS - fails);
    }

    public long lockoutRemainingMs() {
        long untilElapsed = settings.getLong(KEY_LOCK_UNTIL_ELAPSED, 0L);
        if (untilElapsed > 0L) {
            long rem = untilElapsed - SystemClock.elapsedRealtime();
            // Accept elapsedRealtime only when plausible (<= LOCKOUT_MS). After reboot it resets and can look huge.
            if (rem > 0 && rem <= LOCKOUT_MS) {
                return rem;
            }
            if (rem <= 0L) {
                // expired normally
                settings.putLong(KEY_LOCK_UNTIL_ELAPSED, 0L);
                settings.putLong(KEY_LOCK_UNTIL, 0L);
                return 0L;
            }
            // rem > LOCKOUT_MS => stale elapsed value (reboot). Clear it and fall back to wall clock.
            settings.putLong(KEY_LOCK_UNTIL_ELAPSED, 0L);
        }
        // Fallback to wall clock (e.g. after reboot elapsedRealtime resets)
        long untilWall = settings.getLong(KEY_LOCK_UNTIL, 0L);
        if (untilWall > 0L) {
            long rem = untilWall - System.currentTimeMillis();
            if (rem > LOCKOUT_MS) rem = LOCKOUT_MS; // clamp stale/future-skew values
            if (rem > 0) return rem;
            settings.putLong(KEY_LOCK_UNTIL, 0L);
            settings.putLong(KEY_LOCK_UNTIL_ELAPSED, 0L);
            return 0L;
        }
        if (untilElapsed > 0L) {
            settings.putLong(KEY_LOCK_UNTIL_ELAPSED, 0L);
        }
        return 0L;
    }

    public void clearForRecovery() {
        // Used only when corrupt; caller should force create flow but keep data.
        settings.put(KEY_SALT, "");
        settings.put(KEY_HASH, "");
        settings.put(KEY_WRAP_CT, "");
        settings.put(KEY_WRAP_IV, "");
        settings.putInt(KEY_FAILS, 0);
        settings.putLong(KEY_LOCK_UNTIL, 0L);
        settings.putLong(KEY_LOCK_UNTIL_ELAPSED, 0L);
        deleteKeystoreKey();
    }

    private void wrapVerifier(String saltB64, String hashB64) {
        try {
            SecretKey key = getOrCreateKeystoreKey();
            if (key == null) return;
            if (!tryWrapWithKey(key, saltB64, hashB64)) {
                // Key may be invalidated; regenerate once and retry.
                deleteKeystoreKey();
                clearWrappedVerifier();
                SecretKey fresh = getOrCreateKeystoreKey();
                if (fresh == null) return;
                tryWrapWithKey(fresh, saltB64, hashB64);
            }
        } catch (Exception ignored) {
            // Keystore unavailable/invalidated/etc: keep plain verifier fallback.
        }
    }

    private boolean tryWrapWithKey(SecretKey key, String saltB64, String hashB64) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] plain = (saltB64 + ":" + hashB64).getBytes("UTF-8");
            byte[] ct = cipher.doFinal(plain);
            settings.put(KEY_WRAP_CT, Base64.encodeToString(ct, Base64.NO_WRAP));
            settings.put(KEY_WRAP_IV, Base64.encodeToString(iv, Base64.NO_WRAP));
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private String unwrapVerifier(String ctB64, String ivB64) {
        try {
            SecretKey key = getKeystoreKey();
            if (key == null) {
                // Missing key: clear stale wrapped payload so next successful unlock can re-wrap cleanly.
                clearWrappedVerifier();
                return null;
            }
            byte[] ct = Base64.decode(ctB64, Base64.NO_WRAP);
            byte[] iv = Base64.decode(ivB64, Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] plain = cipher.doFinal(ct);
            return new String(plain, "UTF-8");
        } catch (Exception ignored) {
            // Missing/invalidated key or bad payload: clear broken wrap and fall back to plain verifier.
            deleteKeystoreKey();
            clearWrappedVerifier();
            return null;
        }
    }

    private void clearWrappedVerifier() {
        settings.put(KEY_WRAP_CT, "");
        settings.put(KEY_WRAP_IV, "");
    }

    private SecretKey getOrCreateKeystoreKey() {
        try {
            SecretKey existing = getKeystoreKey();
            if (existing != null) return existing;
            if (Build.VERSION.SDK_INT < 23) return null;
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    KS_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setUserAuthenticationRequired(false)
                    .build();
            kg.init(spec);
            return kg.generateKey();
        } catch (Exception ignored) {
            return null;
        }
    }

    private void deleteKeystoreKey() {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(KS_ALIAS)) ks.deleteEntry(KS_ALIAS);
        } catch (Exception ignored) { }
    }

    private SecretKey getKeystoreKey() {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            KeyStore.Entry entry = ks.getEntry(KS_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
            return null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String hash(String pin, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_BITS);
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            byte[] key = skf.generateSecret(spec).getEncoded();
            return Base64.encodeToString(key, Base64.NO_WRAP);
        } catch (NoSuchAlgorithmException e) {
            return null;
        } catch (InvalidKeySpecException e) {
            return null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        if (a.length() != b.length()) return false;
        int r = 0;
        for (int i = 0; i < a.length(); i++) {
            r |= a.charAt(i) ^ b.charAt(i);
        }
        return r == 0;
    }

    public static final class VerifyResult {
        public final boolean ok;
        public final boolean locked;
        public final boolean noPin;
        public final boolean corrupt;
        public final int attemptsLeft;
        public final long lockRemainingMs;

        private VerifyResult(boolean ok, boolean locked, boolean noPin, boolean corrupt, int attemptsLeft, long lockRemainingMs) {
            this.ok = ok;
            this.locked = locked;
            this.noPin = noPin;
            this.corrupt = corrupt;
            this.attemptsLeft = attemptsLeft;
            this.lockRemainingMs = lockRemainingMs;
        }

        static VerifyResult ok() { return new VerifyResult(true, false, false, false, MAX_FAILS, 0L); }
        static VerifyResult wrong(int left) { return new VerifyResult(false, false, false, false, left, 0L); }
        static VerifyResult locked(long rem) { return new VerifyResult(false, true, false, false, 0, rem); }
        static VerifyResult noPin() { return new VerifyResult(false, false, true, false, 0, 0L); }
        static VerifyResult corrupt() { return new VerifyResult(false, false, false, true, 0, 0L); }
    }
}
