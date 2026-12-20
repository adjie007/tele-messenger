package org.thunderdog.challegram.vault;

import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.telegram.TdlibSettingsManager;
import org.thunderdog.challegram.unsorted.Settings;

import me.vkryl.leveldb.LevelDB;

public final class VaultSettings {
  public static final int NOTIFY_SILENT = 0;
  public static final int NOTIFY_DISGUISED = 1;
  public static final int NOTIFY_NORMAL = 2;

  public static final int AUTO_LOCK_INSTANT_MS = 0;
  public static final int AUTO_LOCK_1MIN_MS = 60_000;
  public static final int AUTO_LOCK_5MIN_MS = 300_000;
  public static final int AUTO_LOCK_15MIN_MS = 900_000;
  public static final int DEFAULT_AUTO_LOCK_MS = AUTO_LOCK_1MIN_MS;

  private static final String KEY_ENABLED = "vault_enabled";
  private static final String KEY_PIN_HASH = "vault_pin_hash";
  private static final String KEY_PIN_SALT = "vault_pin_salt";
  private static final String KEY_PIN_LENGTH = "vault_pin_length";
  private static final String KEY_BIOMETRIC_ENABLED = "vault_biometric_enabled";
  private static final String KEY_BIOMETRIC_VERIFIER = "vault_biometric_verifier";
  private static final String KEY_FAILED_ATTEMPTS = "vault_failed_attempts";
  private static final String KEY_LOCKED_UNTIL = "vault_locked_until";
  private static final String KEY_LOCK_ELAPSED_UNTIL = "vault_lock_elapsed_until";
  private static final String KEY_LOCK_DELAY = "vault_lock_delay";
  private static final String KEY_AUTO_LOCK_MS = "vault_auto_lock_ms";
  private static final String KEY_NOTIFY_MODE = "vault_notify_mode";
  private static final String KEY_UNLOCK_LONG_TITLE = "vault_unlock_long_title";
  private static final String KEY_UNLOCK_SEARCH_PIN = "vault_unlock_search_pin";
  private static final String KEY_HIDE_ALL_TAB = "vault_hide_all_tab";
  private static final String KEY_SCREENSHOT_PROTECT = "vault_screenshot_protect";

  private final int accountId;

  public VaultSettings (Tdlib tdlib) {
    this.accountId = tdlib.accountId();
  }

  private String key (String key) {
    return TdlibSettingsManager.key(key, accountId);
  }

  public boolean isEnabled () {
    return Settings.instance().getBoolean(key(KEY_ENABLED), false);
  }

  public void setEnabled (boolean enabled) {
    if (enabled) {
      Settings.instance().putBoolean(key(KEY_ENABLED), true);
    } else {
      Settings.instance().remove(key(KEY_ENABLED));
    }
  }

  public String getPinHash () {
    return Settings.instance().getString(key(KEY_PIN_HASH), null);
  }

  public String getPinSalt () {
    return Settings.instance().getString(key(KEY_PIN_SALT), null);
  }

  public boolean hasPin () {
    return getPinHash() != null && getPinSalt() != null;
  }

  public int getPinLength () {
    int length = Settings.instance().getInt(key(KEY_PIN_LENGTH), 0);
    return length >= VaultCrypto.PIN_MIN_LENGTH && length <= VaultCrypto.PIN_MAX_LENGTH ? length : 0;
  }

  public void setPin (String hash, String salt, int length) {
    Settings.instance().edit()
      .putString(key(KEY_PIN_HASH), hash)
      .putString(key(KEY_PIN_SALT), salt)
      .putInt(key(KEY_PIN_LENGTH), length)
      .apply();
  }

  public void clearPin () {
    Settings.instance().edit()
      .remove(key(KEY_PIN_HASH))
      .remove(key(KEY_PIN_SALT))
      .remove(key(KEY_PIN_LENGTH))
      .remove(key(KEY_ENABLED))
      .remove(key(KEY_BIOMETRIC_ENABLED))
      .remove(key(KEY_BIOMETRIC_VERIFIER))
      .apply();
  }

  public boolean isBiometricEnabled () {
    return isEnabled() && Settings.instance().getBoolean(key(KEY_BIOMETRIC_ENABLED), false);
  }

  public void setBiometricEnabled (boolean enabled) {
    if (enabled) {
      Settings.instance().putBoolean(key(KEY_BIOMETRIC_ENABLED), true);
    } else {
      Settings.instance().edit()
        .remove(key(KEY_BIOMETRIC_ENABLED))
        .remove(key(KEY_BIOMETRIC_VERIFIER))
        .apply();
    }
  }

  public String getBiometricVerifier () {
    return Settings.instance().getString(key(KEY_BIOMETRIC_VERIFIER), null);
  }

  public void setBiometricVerifier (String verifier) {
    if (verifier != null) {
      Settings.instance().putString(key(KEY_BIOMETRIC_VERIFIER), verifier);
    } else {
      Settings.instance().remove(key(KEY_BIOMETRIC_VERIFIER));
    }
  }

  public int getFailedAttempts () {
    return Settings.instance().getInt(key(KEY_FAILED_ATTEMPTS), 0);
  }

  public void setFailedAttempts (int attempts) {
    if (attempts > 0) {
      Settings.instance().putInt(key(KEY_FAILED_ATTEMPTS), attempts);
    } else {
      Settings.instance().remove(key(KEY_FAILED_ATTEMPTS));
    }
  }

  public long getLockedUntil () {
    return Settings.instance().getLong(key(KEY_LOCKED_UNTIL), 0L);
  }

  public void setLockedUntil (long time) {
    if (time > 0) {
      Settings.instance().putLong(key(KEY_LOCKED_UNTIL), time);
    } else {
      Settings.instance().remove(key(KEY_LOCKED_UNTIL));
    }
  }

  public long getLockElapsedUntil () {
    return Settings.instance().getLong(key(KEY_LOCK_ELAPSED_UNTIL), 0L);
  }

  public long getLockDelay () {
    return Settings.instance().getLong(key(KEY_LOCK_DELAY), 0L);
  }

  public void setLockElapsed (long elapsedUntil, long delay) {
    if (elapsedUntil > 0 && delay > 0) {
      Settings.instance().putLong(key(KEY_LOCK_ELAPSED_UNTIL), elapsedUntil);
      Settings.instance().putLong(key(KEY_LOCK_DELAY), delay);
    } else {
      Settings.instance().remove(key(KEY_LOCK_ELAPSED_UNTIL));
      Settings.instance().remove(key(KEY_LOCK_DELAY));
    }
  }

  public void resetBruteForce () {
    setLockElapsed(0, 0);
    setFailedAttempts(0);
    setLockedUntil(0);
  }

  public int getAutoLockMs () {
    return Settings.instance().getInt(key(KEY_AUTO_LOCK_MS), DEFAULT_AUTO_LOCK_MS);
  }

  public void setAutoLockMs (int ms) {
    if (ms == DEFAULT_AUTO_LOCK_MS) {
      Settings.instance().remove(key(KEY_AUTO_LOCK_MS));
    } else {
      Settings.instance().putInt(key(KEY_AUTO_LOCK_MS), ms);
    }
  }

  public int getNotifyMode () {
    return Settings.instance().getInt(key(KEY_NOTIFY_MODE), NOTIFY_SILENT);
  }

  public void setNotifyMode (int mode) {
    if (mode == NOTIFY_SILENT) {
      Settings.instance().remove(key(KEY_NOTIFY_MODE));
    } else {
      Settings.instance().putInt(key(KEY_NOTIFY_MODE), mode);
    }
  }

  public boolean isUnlockLongTitleEnabled () {
    return Settings.instance().getBoolean(key(KEY_UNLOCK_LONG_TITLE), true);
  }

  public void setUnlockLongTitleEnabled (boolean enabled) {
    if (enabled) {
      Settings.instance().remove(key(KEY_UNLOCK_LONG_TITLE));
    } else {
      Settings.instance().putBoolean(key(KEY_UNLOCK_LONG_TITLE), false);
    }
  }

  public boolean isUnlockSearchPinEnabled () {
    return Settings.instance().getBoolean(key(KEY_UNLOCK_SEARCH_PIN), false);
  }

  public void setUnlockSearchPinEnabled (boolean enabled) {
    if (enabled) {
      Settings.instance().putBoolean(key(KEY_UNLOCK_SEARCH_PIN), true);
    } else {
      Settings.instance().remove(key(KEY_UNLOCK_SEARCH_PIN));
    }
  }

  public boolean isHideAllTabEnabled () {
    return Settings.instance().getBoolean(key(KEY_HIDE_ALL_TAB), false);
  }

  public void setHideAllTabEnabled (boolean enabled) {
    if (enabled) {
      Settings.instance().putBoolean(key(KEY_HIDE_ALL_TAB), true);
    } else {
      Settings.instance().remove(key(KEY_HIDE_ALL_TAB));
    }
  }

  public boolean isScreenshotProtectEnabled () {
    return Settings.instance().getBoolean(key(KEY_SCREENSHOT_PROTECT), true);
  }

  public void setScreenshotProtectEnabled (boolean enabled) {
    if (enabled) {
      Settings.instance().remove(key(KEY_SCREENSHOT_PROTECT));
    } else {
      Settings.instance().putBoolean(key(KEY_SCREENSHOT_PROTECT), false);
    }
  }

  public void clearAll () {
    Settings.instance().edit()
      .remove(key(KEY_ENABLED))
      .remove(key(KEY_PIN_HASH))
      .remove(key(KEY_PIN_SALT))
      .remove(key(KEY_PIN_LENGTH))
      .remove(key(KEY_BIOMETRIC_ENABLED))
      .remove(key(KEY_BIOMETRIC_VERIFIER))
      .remove(key(KEY_FAILED_ATTEMPTS))
      .remove(key(KEY_LOCKED_UNTIL))
      .remove(key(KEY_AUTO_LOCK_MS))
      .remove(key(KEY_NOTIFY_MODE))
      .remove(key(KEY_UNLOCK_LONG_TITLE))
      .remove(key(KEY_UNLOCK_SEARCH_PIN))
      .remove(key(KEY_HIDE_ALL_TAB))
      .remove(key(KEY_SCREENSHOT_PROTECT))
      .apply();
  }
}
