package org.thunderdog.challegram.vault;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.thunderdog.challegram.R;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.navigation.ViewController;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.tool.UI;

public final class VaultUi {
  public static final String EXTRA_OPEN_VAULT = "org.thunderdog.challegram.extra.OPEN_VAULT";

  private VaultUi () { }

  public static void openVault (@NonNull ViewController<?> parent, @NonNull Tdlib tdlib, @Nullable Runnable onUnlocked) {
    final VaultManager vault = tdlib.vault();
    if (!vault.isVaultEnabled()) {
      UI.showToast(Lang.getString(R.string.VaultEnableFirst), android.widget.Toast.LENGTH_SHORT);
      return;
    }
    if (vault.isUnlocked()) {
      if (onUnlocked != null) {
        onUnlocked.run();
      }
      return;
    }
    if (vault.settings().isBiometricEnabled() && VaultBiometric.isAvailable()) {
      final String verifier = vault.settings().getBiometricVerifier();
      if (verifier != null && verifier.length() > 0) {
        VaultBiometric.authenticate(parent.context(), verifier,
          Lang.getString(R.string.VaultBiometricTitle),
          Lang.getString(R.string.VaultBiometricCancel),
          new VaultBiometric.AuthCallback() {
            @Override
            public void onBiometricAuthSuccess () {
              vault.unlock();
              if (onUnlocked != null) {
                onUnlocked.run();
              }
            }

            @Override
            public void onBiometricAuthInvalidated () {
              vault.disableBiometricBecauseInvalidated();
              UI.showToast(Lang.getString(R.string.VaultBiometricInvalidated), android.widget.Toast.LENGTH_SHORT);
              openPin(parent, tdlib, onUnlocked);
            }

            @Override
            public void onBiometricAuthError (boolean fatal) {
              if (fatal) {
                UI.showToast(Lang.getString(R.string.VaultBiometricFailed), android.widget.Toast.LENGTH_SHORT);
              }
              openPin(parent, tdlib, onUnlocked);
            }
          });
        return;
      } else {
        vault.setBiometricEnabled(false);
      }
    }
    openPin(parent, tdlib, onUnlocked);
  }

  private static void openPin (@NonNull ViewController<?> parent, @NonNull Tdlib tdlib, @Nullable Runnable onUnlocked) {
    VaultPinController c = new VaultPinController(parent.context(), tdlib);
    c.setArguments(new VaultPinController.Args(VaultPinController.MODE_UNLOCK, success -> {
      if (success && onUnlocked != null) {
        onUnlocked.run();
      }
    }));
    parent.navigateTo(c);
  }

  public static void requestCreatePinIfNeeded (@NonNull ViewController<?> parent, @NonNull Tdlib tdlib, @NonNull Runnable onReady) {
    VaultManager vault = tdlib.vault();
    if (vault.isVaultEnabled()) {
      onReady.run();
      return;
    }
    VaultPinController c = new VaultPinController(parent.context(), tdlib);
    c.setArguments(new VaultPinController.Args(VaultPinController.MODE_CREATE, success -> {
      if (success) {
        onReady.run();
      }
    }));
    parent.navigateTo(c);
  }

  public static void changePin (@NonNull ViewController<?> parent, @NonNull Tdlib tdlib, @Nullable Runnable onDone) {
    VaultManager vault = tdlib.vault();
    if (!vault.isVaultEnabled()) {
      UI.showToast(Lang.getString(R.string.VaultEnableFirst), android.widget.Toast.LENGTH_SHORT);
      return;
    }
    VaultPinController c = new VaultPinController(parent.context(), tdlib);
    c.setArguments(new VaultPinController.Args(VaultPinController.MODE_CHANGE, success -> {
      if (success && onDone != null) {
        onDone.run();
      }
    }));
    parent.navigateTo(c);
  }

  public static void enrollBiometric (@NonNull ViewController<?> parent, @NonNull Tdlib tdlib, @Nullable Runnable onDone) {
    final VaultManager vault = tdlib.vault();
    if (!vault.isVaultEnabled()) {
      UI.showToast(Lang.getString(R.string.VaultEnableFirst), android.widget.Toast.LENGTH_SHORT);
      return;
    }
    if (!VaultBiometric.isAvailable()) {
      UI.showToast(Lang.getString(R.string.VaultBiometricUnavailable), android.widget.Toast.LENGTH_SHORT);
      if (onDone != null) {
        onDone.run();
      }
      return;
    }
    VaultBiometric.enroll(parent.context(),
      Lang.getString(R.string.VaultBiometricEnrollTitle),
      Lang.getString(R.string.VaultBiometricCancel),
      new VaultBiometric.EnrollCallback() {
        @Override
        public void onBiometricEnrolled (@NonNull String verifier) {
          vault.settings().setBiometricVerifier(verifier);
          vault.setBiometricEnabled(true);
          UI.showToast(Lang.getString(R.string.VaultBiometricEnabled), android.widget.Toast.LENGTH_SHORT);
          if (onDone != null) {
            onDone.run();
          }
        }

        @Override
        public void onBiometricEnrollError (boolean fatal, boolean invalidated) {
          if (invalidated) {
            UI.showToast(Lang.getString(R.string.VaultBiometricInvalidated), android.widget.Toast.LENGTH_SHORT);
          } else if (fatal) {
            UI.showToast(Lang.getString(R.string.VaultBiometricFailed), android.widget.Toast.LENGTH_SHORT);
          }
          if (onDone != null) {
            onDone.run();
          }
        }
      });
  }

  /**
   * Reset menampilkan kembali semua chat tersembunyi, jadi harus diverifikasi:
   * Brankas sedang terbuka (PIN sudah benar), atau pemilik HP lolos sidik jari / kunci layar.
   * Jika HP tidak punya kunci layar, reset hanya bisa lewat PIN.
   */
  public static void resetVault (@NonNull ViewController<?> parent, @NonNull Tdlib tdlib, @Nullable Runnable onDone) {
    final VaultManager vault = tdlib.vault();
    final Runnable doReset = () -> {
      vault.resetVault();
      UI.showToast(Lang.getString(R.string.VaultResetDone), android.widget.Toast.LENGTH_SHORT);
      if (onDone != null) {
        onDone.run();
      }
    };
    if (!vault.isVaultEnabled() || vault.isUnlocked()) {
      doReset.run();
      return;
    }
    if (VaultBiometric.isDeviceCredentialAvailable()) {
      VaultBiometric.authenticateDeviceCredential(parent.context(), Lang.getString(R.string.VaultResetAuthTitle), doReset);
    } else {
      openVault(parent, tdlib, doReset);
    }
  }

  public static void hideChats (@NonNull ViewController<?> parent, @NonNull Tdlib tdlib, @NonNull long[] chatIds, @Nullable Runnable onDone) {
    final VaultManager vault = tdlib.vault();
    Runnable hide = () -> {
      if (chatIds.length == 1) {
        vault.hiddenChats().hideChat(chatIds[0]);
      } else {
        vault.hiddenChats().hideChats(chatIds);
      }
      if (onDone != null) {
        onDone.run();
      }
    };
    if (vault.isVaultEnabled()) {
      hide.run();
    } else {
      requestCreatePinIfNeeded(parent, tdlib, hide);
    }
  }

  /** Menampilkan kembali chat tersembunyi: wajib membuka Brankas (PIN/sidik jari) lebih dulu. */
  public static void unhideChat (@NonNull ViewController<?> parent, @NonNull Tdlib tdlib, long chatId) {
    unhideChat(parent, tdlib, chatId, null);
  }

  public static void unhideChat (@NonNull ViewController<?> parent, @NonNull Tdlib tdlib, long chatId, @Nullable Runnable onDone) {
    final VaultManager vault = tdlib.vault();
    final Runnable unhide = () -> {
      vault.hiddenChats().unhideChat(chatId);
      if (onDone != null) {
        onDone.run();
      }
    };
    if (!vault.isVaultEnabled() || vault.isUnlocked()) {
      unhide.run();
    } else {
      openVault(parent, tdlib, unhide);
    }
  }

  /** Membuka layar pengaturan Brankas; jika Brankas aktif, wajib dibuka dulu. */
  public static void openVaultSettings (@NonNull ViewController<?> parent, @NonNull Tdlib tdlib) {
    final VaultManager vault = tdlib.vault();
    final Runnable open = () -> parent.navigateTo(new HiddenChatsSettingsController(parent.context(), tdlib));
    if (!vault.isVaultEnabled() || vault.isUnlocked()) {
      open.run();
    } else {
      openVault(parent, tdlib, open);
    }
  }

  public static boolean isChatHidden (@NonNull Tdlib tdlib, long chatId) {
    return tdlib.vault().isHidden(chatId);
  }
}
