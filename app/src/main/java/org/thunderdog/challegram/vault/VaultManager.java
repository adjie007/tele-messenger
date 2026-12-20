package org.thunderdog.challegram.vault;

import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.telegram.TdlibCounter;
import org.thunderdog.challegram.tool.UI;

import me.vkryl.core.reference.ReferenceList;
import tgx.td.ChatPosition;

public final class VaultManager implements UI.StateListener {
  public interface VaultListener {
    default void onVaultStateChanged () { }
    default void onVaultSettingsChanged () { }
    default void onHiddenChatsChanged (long chatId, boolean hidden) { }
  }

  public static final int PIN_OK = 0;
  public static final int PIN_WRONG = 1;
  public static final int PIN_LOCKED = 2;
  public static final int PIN_INVALID = 3;

  public static final class PinCheck {
    public final int status;
    public final long lockoutRemainingMs;

    PinCheck (int status, long lockoutRemainingMs) {
      this.status = status;
      this.lockoutRemainingMs = lockoutRemainingMs;
    }
  }

  private static final long[] LOCKOUT_DELAYS_MS = {
    30_000L,      // 5 salah
    60_000L,      // 10 salah
    300_000L,     // 15 salah
    900_000L,     // 20 salah
    1_800_000L,   // 25 salah
    3_600_000L    // 30+ salah
  };

  private final Tdlib tdlib;
  private final VaultSettings settings;
  private final HiddenChatsManager hiddenChats;
  private final HiddenChatsManager.Listener hiddenChatsListener;
  private final ReferenceList<VaultListener> listeners = new ReferenceList<>();
  private boolean unlocked;
  private boolean paused;
  private long pausedAt;

  public VaultManager (@NonNull Tdlib tdlib) {
    this.tdlib = tdlib;
    this.settings = new VaultSettings(tdlib);
    this.hiddenChats = new HiddenChatsManager(tdlib);
    // ReferenceList menyimpan pendengar dengan referensi lemah: simpan di field agar tidak di-GC.
    this.hiddenChatsListener = (chatId, hidden) -> {
      notifyHiddenChatsChanged(chatId, hidden);
      tdlib.onVaultHiddenChatStateChanged(chatId, hidden);
    };
    this.hiddenChats.addListener(hiddenChatsListener);
    UI.addStateListener(this);
  }

  public VaultSettings settings () {
    return settings;
  }

  public HiddenChatsManager hiddenChats () {
    return hiddenChats;
  }

  public void addListener (VaultListener listener) {
    listeners.add(listener);
  }

  public void removeListener (VaultListener listener) {
    listeners.remove(listener);
  }

  private void notifyVaultStateChanged () {
    for (VaultListener listener : listeners) {
      listener.onVaultStateChanged();
    }
  }

  private void notifyVaultSettingsChanged () {
    for (VaultListener listener : listeners) {
      listener.onVaultSettingsChanged();
    }
  }

  private void notifyHiddenChatsChanged (long chatId, boolean hidden) {
    for (VaultListener listener : listeners) {
      listener.onHiddenChatsChanged(chatId, hidden);
    }
  }

  public boolean isVaultEnabled () {
    return settings.isEnabled() && settings.hasPin();
  }

  public boolean isHidden (long chatId) {
    return hiddenChats.isHidden(chatId);
  }

  public boolean hasHiddenChats () {
    return hiddenChats.hasHiddenChats();
  }

  public boolean isUnlocked () {
    return isVaultEnabled() && unlocked;
  }

  public void lock () {
    if (unlocked) {
      unlocked = false;
      notifyVaultStateChanged();
    }
  }

  public void unlock () {
    if (!unlocked) {
      unlocked = true;
      notifyVaultStateChanged();
    }
  }

  public long getLockoutRemainingMs () {
    synchronized (this) {
      return computeLockoutRemainingMs();
    }
  }

  /** Memulai jeda: disimpan dengan jam dinding dan jam monoton (elapsedRealtime) supaya mengubah jam HP tidak melewati jeda. */
  private void startLockout (long delay) {
    settings.setLockedUntil(System.currentTimeMillis() + delay);
    settings.setLockElapsed(SystemClock.elapsedRealtime() + delay, delay);
  }

  private long computeLockoutRemainingMs () {
    long wallUntil = settings.getLockedUntil();
    if (wallUntil <= 0L) {
      return 0L;
    }
    long remaining = wallUntil - System.currentTimeMillis();
    long elapsedUntil = settings.getLockElapsedUntil();
    long delay = settings.getLockDelay();
    if (elapsedUntil > 0L && delay > 0L) {
      long remainingElapsed = elapsedUntil - SystemClock.elapsedRealtime();
      if (remainingElapsed > delay) {
        // Penghitung monoton lebih kecil dari saat jeda dimulai: HP di-restart. Jam dinding bisa saja diubah,
        // jadi jeda dimulai ulang dari awal.
        startLockout(delay);
        return delay;
      }
      remaining = Math.max(remaining, remainingElapsed);
    }
    if (remaining <= 0L) {
      settings.setLockedUntil(0);
      settings.setLockElapsed(0, 0);
      return 0L;
    }
    return remaining;
  }

  public boolean isLockedOut () {
    return getLockoutRemainingMs() > 0L;
  }

  private static long lockoutDelayForAttempts (int failedAttempts) {
    if (failedAttempts <= 0 || failedAttempts % 5 != 0) {
      return 0L;
    }
    int level = failedAttempts / 5; // 1-based
    int index = Math.min(level - 1, LOCKOUT_DELAYS_MS.length - 1);
    return LOCKOUT_DELAYS_MS[Math.max(0, index)];
  }

  public @NonNull PinCheck verifyPin (@NonNull String pin) {
    synchronized (this) {
      long lockRemaining = computeLockoutRemainingMs();
      if (lockRemaining > 0L) {
        return new PinCheck(PIN_LOCKED, lockRemaining);
      }
      if (!isVaultEnabled()) {
        return new PinCheck(PIN_WRONG, 0L);
      }
      String hash = settings.getPinHash();
      String salt = settings.getPinSalt();
      if (hash == null || salt == null) {
        return new PinCheck(PIN_WRONG, 0L);
      }
      if (VaultCrypto.verifyPin(pin, salt, hash)) {
        settings.resetBruteForce();
        if (!unlocked) {
          unlocked = true;
          notifyVaultStateChanged();
        }
        return new PinCheck(PIN_OK, 0L);
      }
      int attempts = settings.getFailedAttempts() + 1;
      settings.setFailedAttempts(attempts);
      long delay = lockoutDelayForAttempts(attempts);
      if (delay > 0L) {
        startLockout(delay);
      }
      if (unlocked) {
        unlocked = false;
        notifyVaultStateChanged();
      }
      return new PinCheck(PIN_WRONG, delay);
    }
  }

  /**
   * Dipakai oleh jalur "ketik PIN di pencarian". Tebakan yang salah dihitung dan
   * memicu jeda yang sama dengan layar PIN, supaya PIN tidak bisa ditebak tanpa batas
   * lewat kolom pencarian. Jika Brankas sedang terbuka, tebakan salah tidak dihitung
   * dan tidak mengunci Brankas (pengguna hanya sedang mencari angka).
   */
  public boolean verifyPinSilently (@NonNull String pin) {
    synchronized (this) {
      if (!isVaultEnabled() || isLockedOut()) {
        return false;
      }
      String hash = settings.getPinHash();
      String salt = settings.getPinSalt();
      if (hash == null || salt == null) {
        return false;
      }
      if (!VaultCrypto.verifyPin(pin, salt, hash)) {
        if (!unlocked) {
          int attempts = settings.getFailedAttempts() + 1;
          settings.setFailedAttempts(attempts);
          long delay = lockoutDelayForAttempts(attempts);
          if (delay > 0L) {
            startLockout(delay);
          }
        }
        return false;
      }
      settings.resetBruteForce();
      if (!unlocked) {
        unlocked = true;
        notifyVaultStateChanged();
      }
      return true;
    }
  }

  public boolean createPin (@NonNull String pin) {
    if (!VaultCrypto.isValidPin(pin)) {
      return false;
    }
    synchronized (this) {
      String salt = VaultCrypto.generateSalt();
      String hash = VaultCrypto.hashPin(pin, salt);
      settings.setPin(hash, salt, pin.length());
      settings.setEnabled(true);
      settings.resetBruteForce();
      unlocked = true;
    }
    notifyVaultStateChanged();
    notifyVaultSettingsChanged();
    return true;
  }

  public boolean setNewPin (@NonNull String pin) {
    if (!VaultCrypto.isValidPin(pin)) {
      return false;
    }
    synchronized (this) {
      String salt = VaultCrypto.generateSalt();
      String hash = VaultCrypto.hashPin(pin, salt);
      settings.setPin(hash, salt, pin.length());
      settings.setEnabled(true);
      settings.resetBruteForce();
      unlocked = true;
    }
    notifyVaultStateChanged();
    notifyVaultSettingsChanged();
    return true;
  }

  public @NonNull PinCheck changePin (@NonNull String oldPin, @NonNull String newPin) {
    if (!VaultCrypto.isValidPin(newPin)) {
      return new PinCheck(PIN_INVALID, 0L);
    }
    PinCheck oldCheck = verifyPin(oldPin);
    if (oldCheck.status != PIN_OK) {
      return oldCheck;
    }
    setNewPin(newPin);
    return new PinCheck(PIN_OK, 0L);
  }

  public boolean setBiometricEnabled (boolean enabled) {
    if (enabled && !isVaultEnabled()) {
      return false;
    }
    settings.setBiometricEnabled(enabled);
    if (!enabled) {
      VaultCrypto.deleteBiometricKey();
    }
    notifyVaultSettingsChanged();
    return true;
  }

  public void disableBiometricBecauseInvalidated () {
    settings.setBiometricEnabled(false);
    VaultCrypto.deleteBiometricKey();
    notifyVaultSettingsChanged();
  }

  public void resetVault () {
    hiddenChats.clear();
    synchronized (this) {
      settings.clearAll();
      unlocked = false;
    }
    VaultCrypto.deleteBiometricKey();
    notifyVaultStateChanged();
    notifyVaultSettingsChanged();
  }

  public void setHideAllTabEnabled (boolean enabled) {
    if (settings.isHideAllTabEnabled() != enabled) {
      settings.setHideAllTabEnabled(enabled);
      notifyVaultSettingsChanged();
    }
  }

  public void setNotifyMode (int mode) {
    if (settings.getNotifyMode() != mode) {
      settings.setNotifyMode(mode);
      notifyVaultSettingsChanged();
      tdlib.context().onUpdateAllNotifications();
    }
  }

  public void setAutoLockMs (int ms) {
    if (settings.getAutoLockMs() != ms) {
      settings.setAutoLockMs(ms);
      notifyVaultSettingsChanged();
    }
  }

  public void setUnlockLongTitleEnabled (boolean enabled) {
    if (settings.isUnlockLongTitleEnabled() != enabled) {
      settings.setUnlockLongTitleEnabled(enabled);
      notifyVaultSettingsChanged();
    }
  }

  public void setUnlockSearchPinEnabled (boolean enabled) {
    if (settings.isUnlockSearchPinEnabled() != enabled) {
      settings.setUnlockSearchPinEnabled(enabled);
      notifyVaultSettingsChanged();
    }
  }

  public void setScreenshotProtectEnabled (boolean enabled) {
    if (settings.isScreenshotProtectEnabled() != enabled) {
      settings.setScreenshotProtectEnabled(enabled);
      notifyVaultSettingsChanged();
    }
  }

  public boolean canDisguiseNotifications () {
    return settings.getNotifyMode() == VaultSettings.NOTIFY_SILENT ||
      settings.getNotifyMode() == VaultSettings.NOTIFY_DISGUISED;
  }

  @Override
  public void onUiStateChanged (int newState) {
    if (newState == UI.State.PAUSED) {
      if (!paused) {
        paused = true;
        pausedAt = SystemClock.elapsedRealtime();
        if (unlocked && settings.getAutoLockMs() <= 0) {
          lock();
        }
      }
    } else if (newState == UI.State.RESUMED) {
      if (paused) {
        paused = false;
        if (unlocked) {
          int autoLockMs = settings.getAutoLockMs();
          if (autoLockMs <= 0 || SystemClock.elapsedRealtime() - pausedAt >= autoLockMs) {
            lock();
          }
        }
      }
    } else if (newState == UI.State.DESTROYED) {
      lock();
    }
  }

  public @NonNull TdlibCounter hiddenContribution (@NonNull TdApi.ChatList chatList) {
    TdlibCounter result = new TdlibCounter();
    long[] ids = hiddenChats.getHiddenChatIds();
    for (long chatId : ids) {
      TdApi.Chat chat = tdlib.chat(chatId);
      if (chat == null) {
        continue;
      }
      TdlibCounter contribution = contributionForChat(chat, chatList);
      result.totalChatCount += contribution.totalChatCount;
      result.chatCount += contribution.chatCount;
      result.chatUnmutedCount += contribution.chatUnmutedCount;
      result.markedAsUnreadCount += contribution.markedAsUnreadCount;
      result.markedAsUnreadUnmutedCount += contribution.markedAsUnreadUnmutedCount;
      result.messageCount += contribution.messageCount;
      result.messageUnmutedCount += contribution.messageUnmutedCount;
    }
    return result;
  }

  public @NonNull TdlibCounter contributionForChat (@NonNull TdApi.Chat chat, @NonNull TdApi.ChatList chatList) {
    TdlibCounter result = new TdlibCounter();
    TdApi.ChatPosition position = ChatPosition.findPosition(chat, chatList);
    if (position == null || position.order == 0) {
      return result;
    }
    result.totalChatCount = 1;
    boolean muted = !tdlib.chatNotificationsEnabled(chat);
    boolean unread = chat.unreadCount > 0 || chat.isMarkedAsUnread;
    if (unread) {
      result.chatCount = 1;
      if (!muted) {
        result.chatUnmutedCount = 1;
      }
    }
    if (chat.isMarkedAsUnread) {
      result.markedAsUnreadCount = 1;
      if (!muted) {
        result.markedAsUnreadUnmutedCount = 1;
      }
    }
    if (chat.unreadCount > 0) {
      result.messageCount = chat.unreadCount;
      if (!muted) {
        result.messageUnmutedCount = chat.unreadCount;
      }
    }
    return result;
  }

  public @Nullable TdApi.Chat chat (long chatId) {
    return tdlib.chat(chatId);
  }
}
