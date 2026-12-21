package org.thunderdog.challegram.vault;

import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

import org.thunderdog.challegram.tool.UI;

import java.security.GeneralSecurityException;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;

public final class VaultBiometric {
  public interface AuthCallback {
    void onBiometricAuthSuccess ();
    void onBiometricAuthInvalidated ();
    void onBiometricAuthError (boolean fatal);
  }

  public interface EnrollCallback {
    void onBiometricEnrolled (@NonNull String verifier);
    void onBiometricEnrollError (boolean fatal, boolean invalidated);
  }

  private VaultBiometric () { }

  public static boolean isAvailable () {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || !VaultCrypto.isBiometricCryptoAvailable()) {
      return false;
    }
    try {
      BiometricManager manager = BiometricManager.from(UI.getContext());
      int result = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG);
      return result == BiometricManager.BIOMETRIC_SUCCESS;
    } catch (Throwable t) {
      return false;
    }
  }

  /** True jika HP punya kunci layar (PIN/pola/sandi) atau sidik jari kuat yang bisa dipakai verifikasi. */
  public static boolean isDeviceCredentialAvailable () {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      return false;
    }
    try {
      int result = BiometricManager.from(UI.getContext()).canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_STRONG | BiometricManager.Authenticators.DEVICE_CREDENTIAL
      );
      return result == BiometricManager.BIOMETRIC_SUCCESS;
    } catch (Throwable t) {
      return false;
    }
  }

  /**
   * Verifikasi pemilik HP dengan sidik jari atau kunci layar, tanpa kunci kriptografi.
   * Dipakai untuk tindakan berisiko seperti Reset Brankas ketika PIN tidak dimasukkan.
   */
  public static void authenticateDeviceCredential (@NonNull FragmentActivity activity, @NonNull CharSequence title, @NonNull Runnable onSuccess) {
    if (!isDeviceCredentialAvailable()) {
      return;
    }
    try {
      BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        .setConfirmationRequired(false)
        .build();
      final boolean[] completed = { false };
      BiometricPrompt prompt = new BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
        new BiometricPrompt.AuthenticationCallback() {
          @Override
          public void onAuthenticationSucceeded (@NonNull BiometricPrompt.AuthenticationResult result) {
            if (!completed[0]) {
              completed[0] = true;
              onSuccess.run();
            }
          }
        });
      prompt.authenticate(info);
    } catch (Throwable ignored) { }
  }

  public static @Nullable BiometricPrompt.PromptInfo buildPromptInfo (CharSequence title, CharSequence negativeButtonText) {
    try {
      return new BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setNegativeButtonText(negativeButtonText)
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .setConfirmationRequired(false)
        .build();
    } catch (Throwable t) {
      return null;
    }
  }

  public static void enroll (@NonNull FragmentActivity activity, @NonNull CharSequence title, @NonNull CharSequence negativeButtonText, @NonNull EnrollCallback callback) {
    if (!isAvailable()) {
      callback.onBiometricEnrollError(false, false);
      return;
    }
    BiometricPrompt.PromptInfo info = buildPromptInfo(title, negativeButtonText);
    if (info == null) {
      callback.onBiometricEnrollError(false, false);
      return;
    }
    final SecretKey key;
    final Cipher cipher;
    final byte[] plain = VaultCrypto.randomBytes(32);
    try {
      VaultCrypto.deleteBiometricKey();
      key = VaultCrypto.getOrCreateBiometricKey();
      cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key);
    } catch (KeyPermanentlyInvalidatedException e) {
      callback.onBiometricEnrollError(true, true);
      return;
    } catch (Throwable t) {
      callback.onBiometricEnrollError(false, false);
      return;
    }
    final boolean[] completed = { false };
    BiometricPrompt prompt = new BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
      new BiometricPrompt.AuthenticationCallback() {
        @Override
        public void onAuthenticationError (int errorCode, @NonNull CharSequence errString) {
          if (completed[0]) {
            return;
          }
          completed[0] = true;
          if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON || errorCode == BiometricPrompt.ERROR_USER_CANCELED || errorCode == BiometricPrompt.ERROR_CANCELED) {
            callback.onBiometricEnrollError(false, false);
          } else {
            callback.onBiometricEnrollError(true, false);
          }
        }

        @Override
        public void onAuthenticationSucceeded (@NonNull BiometricPrompt.AuthenticationResult result) {
          if (completed[0]) {
            return;
          }
          completed[0] = true;
          try {
            BiometricPrompt.CryptoObject crypto = result.getCryptoObject();
            Cipher usedCipher = crypto != null ? crypto.getCipher() : cipher;
            byte[] ciphertext = usedCipher.doFinal(plain);
            byte[] iv = usedCipher.getIV() != null ? usedCipher.getIV() : cipher.getIV();
            if (iv == null) {
              callback.onBiometricEnrollError(false, false);
              return;
            }
            callback.onBiometricEnrolled(VaultCrypto.encodeBiometricBlob(iv, ciphertext));
          } catch (GeneralSecurityException e) {
            callback.onBiometricEnrollError(true, true);
          } catch (Throwable t) {
            callback.onBiometricEnrollError(false, false);
          }
        }

        @Override
        public void onAuthenticationFailed () {
          // Stay in prompt; user can retry.
        }
      });
    prompt.authenticate(info, new BiometricPrompt.CryptoObject(cipher));
  }

  public static void authenticate (@NonNull FragmentActivity activity, @NonNull String verifier, @NonNull CharSequence title, @NonNull CharSequence negativeButtonText, @NonNull AuthCallback callback) {
    if (!VaultCrypto.isBiometricCryptoAvailable() || verifier.length() == 0) {
      callback.onBiometricAuthError(false);
      return;
    }
    BiometricPrompt.PromptInfo info = buildPromptInfo(title, negativeButtonText);
    if (info == null) {
      callback.onBiometricAuthError(false);
      return;
    }
    final Cipher cipher;
    final byte[] ciphertext;
    try {
      cipher = VaultCrypto.createBiometricDecryptCipher(verifier);
      ciphertext = VaultCrypto.getBiometricVerifierCiphertext(verifier);
    } catch (KeyPermanentlyInvalidatedException e) {
      callback.onBiometricAuthInvalidated();
      return;
    } catch (GeneralSecurityException | java.io.IOException e) {
      // Not proof that the fingerprint changed: fall back to PIN and keep the key and the setting.
      callback.onBiometricAuthError(false);
      return;
    } catch (Throwable t) {
      callback.onBiometricAuthError(false);
      return;
    }
    final boolean[] completed = { false };
    BiometricPrompt prompt = new BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
      new BiometricPrompt.AuthenticationCallback() {
        @Override
        public void onAuthenticationError (int errorCode, @NonNull CharSequence errString) {
          if (completed[0]) {
            return;
          }
          completed[0] = true;
          if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON || errorCode == BiometricPrompt.ERROR_USER_CANCELED || errorCode == BiometricPrompt.ERROR_CANCELED) {
            callback.onBiometricAuthError(false);
          } else {
            callback.onBiometricAuthError(true);
          }
        }

        @Override
        public void onAuthenticationSucceeded (@NonNull BiometricPrompt.AuthenticationResult result) {
          if (completed[0]) {
            return;
          }
          completed[0] = true;
          try {
            BiometricPrompt.CryptoObject crypto = result.getCryptoObject();
            Cipher usedCipher = crypto != null ? crypto.getCipher() : cipher;
            usedCipher.doFinal(ciphertext);
            callback.onBiometricAuthSuccess();
          } catch (GeneralSecurityException e) {
            callback.onBiometricAuthInvalidated();
          } catch (Throwable t) {
            callback.onBiometricAuthInvalidated();
          }
        }

        @Override
        public void onAuthenticationFailed () {
          // Stay in prompt; user can retry.
        }
      });
    try {
      prompt.authenticate(info, new BiometricPrompt.CryptoObject(cipher));
    } catch (Throwable t) {
      completed[0] = true;
      callback.onBiometricAuthError(false);
    }
  }
}
