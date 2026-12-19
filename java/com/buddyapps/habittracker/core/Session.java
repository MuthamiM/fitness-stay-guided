package com.buddyapps.habittracker.core;

import android.util.Base64;

import com.buddyapps.habittracker.data.SettingsDao;

import java.security.SecureRandom;

/**
 * Unlock session backed by settings (SQLite). Token persists across cache clears/process death.
 * Invalidate only on explicit lock, >60s background rule, absolute TTL, or app-data clear.
 */
public final class Session {
    private static final long RELOCK_MS = 60_000L;
    private static final long SESSION_TTL_MS = 12L * 60L * 60L * 1000L; // 12 hours
    private static final String KEY_TOKEN = "session_token";
    private static final String KEY_UNLOCKED_AT = "session_unlocked_at";
    private static final String KEY_BG_AT = "session_background_at";

    private static boolean unlocked = false;
    private static int resumedCount = 0;

    private Session() {}

    /** Internal navigation (Main <-> Places/Chat/...) must not look like backgrounding. */
    public static synchronized void onResumed() {
        resumedCount++;
    }

    public static synchronized void onPaused(SettingsDao settings) {
        if (resumedCount > 0) resumedCount--;
        if (resumedCount == 0) onBackground(settings);
    }

    public static synchronized boolean isUnlocked() {
        return unlocked;
    }

    /** Check persisted token (for process restart/cache-clear resilience). */
    public static synchronized boolean isUnlocked(SettingsDao settings) {
        if (unlocked) return true;
        if (settings == null) return false;
        return restorePersistedSession(settings);
    }

    public static synchronized void markUnlocked(SettingsDao settings) {
        unlocked = true;
        if (settings != null) {
            byte[] token = new byte[32];
            new SecureRandom().nextBytes(token);
            settings.put(KEY_TOKEN, Base64.encodeToString(token, Base64.NO_WRAP));
            settings.putLong(KEY_UNLOCKED_AT, System.currentTimeMillis());
            settings.putLong(KEY_BG_AT, 0L);
        }
    }

    public static synchronized void lock(SettingsDao settings) {
        unlocked = false;
        clearPersisted(settings);
    }

    /** Call from Activity.onStop when leaving foreground. */
    public static synchronized void onBackground(SettingsDao settings) {
        if (!unlocked) return;
        if (settings != null) {
            settings.putLong(KEY_BG_AT, System.currentTimeMillis());
        }
    }

    /**
     * Call from Activity.onStart.
     * Foreground continuation (unlocked in-memory, no background marker) is allowed.
     * Restore only when unlocked==false, and only for a clean background return within RELOCK_MS and TTL.
     */
    public static synchronized void onForeground(SettingsDao settings) {
        if (settings == null) {
            return;
        }
        long bgAt = settings.getLong(KEY_BG_AT, 0L);
        if (unlocked && bgAt == 0L) {
            // Foreground continuation (e.g. just unlocked / config change). Do not restore/clear.
            return;
        }
        if (unlocked) {
            // Already unlocked but we have a background marker (normal resume path).
            if (bgAt > 0L) {
                long gap = System.currentTimeMillis() - bgAt;
                long unlockedAt = settings.getLong(KEY_UNLOCKED_AT, 0L);
                long age = System.currentTimeMillis() - unlockedAt;
                if (gap < 0L || gap > RELOCK_MS || unlockedAt <= 0L || age < 0L || age > SESSION_TTL_MS) {
                    lock(settings);
                    return;
                }
                settings.putLong(KEY_BG_AT, 0L);
                return;
            }
            return;
        }
        // unlocked==false: only restore when bgAt>0 and within gap+TTL.
        restorePersistedSession(settings);
    }

    /**
     * Restore only a session that was cleanly backgrounded and returned within RELOCK_MS.
     * A token with bgAt==0 means the app was killed/crashed/force-stopped while foreground: require PIN.
     */
    private static boolean restorePersistedSession(SettingsDao settings) {
        String token = settings.get(KEY_TOKEN, "");
        long unlockedAt = settings.getLong(KEY_UNLOCKED_AT, 0L);
        long bgAt = settings.getLong(KEY_BG_AT, 0L);
        if (token == null || token.length() < 16 || unlockedAt <= 0L) {
            clearPersisted(settings);
            unlocked = false;
            return false;
        }
        long now = System.currentTimeMillis();
        long age = now - unlockedAt;
        if (age < 0L || age > SESSION_TTL_MS) {
            clearPersisted(settings);
            unlocked = false;
            return false;
        }
        // Must have a valid background timestamp. bgAt==0 means foreground kill/crash -> lock.
        if (bgAt <= 0L) {
            clearPersisted(settings);
            unlocked = false;
            return false;
        }
        long gap = now - bgAt;
        if (gap < 0L || gap > RELOCK_MS) {
            clearPersisted(settings);
            unlocked = false;
            return false;
        }
        // Returned within window; clear background marker and keep session active.
        settings.putLong(KEY_BG_AT, 0L);
        unlocked = true;
        return true;
    }

    private static void clearPersisted(SettingsDao settings) {
        if (settings == null) return;
        settings.put(KEY_TOKEN, "");
        settings.putLong(KEY_UNLOCKED_AT, 0L);
        settings.putLong(KEY_BG_AT, 0L);
    }
}
