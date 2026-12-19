package org.thunderdog.challegram.vault;

import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class VaultCrypto {
  public static final int PIN_MIN_LENGTH = 4;
  public static final int PIN_MAX_LENGTH = 8;
  public static final int PBKDF2_ITERATIONS = 200_000;
  public static final int SALT_LENGTH = 16;

  private static final String KEYSTORE = "AndroidKeyStore";
  private static final String HIDDEN_CHATS_KEY_ALIAS = "tele_messenger_vault_chats_v1";
  private static final String BIOMETRIC_KEY_ALIAS = "tele_messenger_vault_biometric_v1";
  private static final int GCM_TAG_BITS = 128;

  private static final SecureRandom RANDOM = new SecureRandom();

  private VaultCrypto () { }

  public static boolean isValidPin (@Nullable String pin) {
    if (pin == null || pin.length() < PIN_MIN_LENGTH || pin.length() > PIN_MAX_LENGTH) {
      return false;
    }
    for (int i = 0; i < pin.length(); i++) {
      char c = pin.charAt(i);
      if (c < '0' || c > '9') {
        return false;
      }
    }
    return true;
  }

  public static byte[] randomBytes (int length) {
    byte[] bytes = new byte[length];
    RANDOM.nextBytes(bytes);
    return bytes;
  }

  public static String encode (byte[] bytes) {
    return Base64.encodeToString(bytes, Base64.NO_WRAP);
  }

  public static byte[] decode (String encoded) {
    return Base64.decode(encoded, Base64.NO_WRAP);
  }

  public static String generateSalt () {
    return encode(randomBytes(SALT_LENGTH));
  }

  public static String hashPin (String pin, String saltEncoded) {
    byte[] salt = decode(saltEncoded);
    byte[] hash = pbkdf2HmacSha256(pin.getBytes(StandardCharsets.UTF_8), salt, PBKDF2_ITERATIONS, 32);
    return encode(hash);
  }

  public static boolean verifyPin (String pin, String saltEncoded, String expectedHashEncoded) {
    try {
      String actual = hashPin(pin, saltEncoded);
      byte[] expected = decode(expectedHashEncoded);
      byte[] actualBytes = decode(actual);
      return MessageDigest.isEqual(expected, actualBytes);
    } catch (Throwable t) {
      return false;
    }
  }

  private static byte[] pbkdf2HmacSha256 (byte[] password, byte[] salt, int iterations, int keyLengthBytes) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(password, "HmacSHA256"));
      int blockCount = (keyLengthBytes + 31) / 32;
      byte[] result = new byte[keyLengthBytes];
      for (int block = 1; block <= blockCount; block++) {
        mac.reset();
        mac.update(salt);
        mac.update((byte) (block >>> 24));
        mac.update((byte) (block >>> 16));
        mac.update((byte) (block >>> 8));
        mac.update((byte) block);
        byte[] u = mac.doFinal();
        byte[] t = Arrays.copyOf(u, u.length);
        for (int i = 1; i < iterations; i++) {
          u = mac.doFinal(u);
          for (int j = 0; j < t.length; j++) {
            t[j] ^= u[j];
          }
        }
        int offset = (block - 1) * 32;
        int copyLength = Math.min(32, keyLengthBytes - offset);
        System.arraycopy(t, 0, result, offset, copyLength);
      }
      return result;
    } catch (GeneralSecurityException e) {
      throw new RuntimeException(e);
    }
  }

  private static KeyStore loadKeyStore () throws GeneralSecurityException, IOException {
    KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
    keyStore.load(null);
    return keyStore;
  }

  private static SecretKey getOrCreateAesKey (String alias, boolean userAuthRequired, boolean invalidatedByEnrollment)
    throws GeneralSecurityException, IOException {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
      throw new GeneralSecurityException("Android Keystore AES requires API 23+");
    }
    KeyStore keyStore = loadKeyStore();
    if (keyStore.containsAlias(alias)) {
      KeyStore.Entry entry = keyStore.getEntry(alias, null);
      if (entry instanceof KeyStore.SecretKeyEntry) {
        return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
      }
    }
    KeyGenerator keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
    KeyGenParameterSpec.Builder builder = new KeyGenParameterSpec.Builder(alias,
      KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .setUserAuthenticationRequired(userAuthRequired);
    if (userAuthRequired) {
      builder.setUserAuthenticationValidityDurationSeconds(-1);
      if (invalidatedByEnrollment && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        builder.setInvalidatedByBiometricEnrollment(true);
      }
    }
    keyGenerator.init(builder.build());
    return keyGenerator.generateKey();
  }

  public static void deleteKey (String alias) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
      return;
    }
    try {
      KeyStore keyStore = loadKeyStore();
      if (keyStore.containsAlias(alias)) {
        keyStore.deleteEntry(alias);
      }
    } catch (Throwable ignored) { }
  }

  public static byte[] encryptHiddenChats (byte[] plain) throws GeneralSecurityException, IOException {
    SecretKey key = getOrCreateAesKey(HIDDEN_CHATS_KEY_ALIAS, false, false);
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.ENCRYPT_MODE, key);
    byte[] iv = cipher.getIV();
    byte[] ciphertext = cipher.doFinal(plain);
    byte[] result = new byte[2 + iv.length + ciphertext.length];
    result[0] = 1;
    result[1] = (byte) iv.length;
    System.arraycopy(iv, 0, result, 2, iv.length);
    System.arraycopy(ciphertext, 0, result, 2 + iv.length, ciphertext.length);
    return result;
  }

  public static byte[] decryptHiddenChats (byte[] data) throws GeneralSecurityException, IOException {
    if (data == null || data.length < 3 || data[0] != 1) {
      throw new GeneralSecurityException("Unsupported vault data");
    }
    int ivLength = data[1] & 0xff;
    if (data.length < 2 + ivLength) {
      throw new GeneralSecurityException("Invalid vault data");
    }
    byte[] iv = Arrays.copyOfRange(data, 2, 2 + ivLength);
    byte[] ciphertext = Arrays.copyOfRange(data, 2 + ivLength, data.length);
    SecretKey key = getOrCreateAesKey(HIDDEN_CHATS_KEY_ALIAS, false, false);
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
    return cipher.doFinal(ciphertext);
  }

  public static boolean isBiometricCryptoAvailable () {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.M;
  }

  public static SecretKey getOrCreateBiometricKey () throws GeneralSecurityException, IOException {
    return getOrCreateAesKey(BIOMETRIC_KEY_ALIAS, true, true);
  }

  public static String encodeBiometricBlob (byte[] iv, byte[] ciphertext) {
    byte[] result = new byte[2 + iv.length + ciphertext.length];
    result[0] = 1;
    result[1] = (byte) iv.length;
    System.arraycopy(iv, 0, result, 2, iv.length);
    System.arraycopy(ciphertext, 0, result, 2 + iv.length, ciphertext.length);
    return encode(result);
  }

  public static void deleteBiometricKey () {
    deleteKey(BIOMETRIC_KEY_ALIAS);
  }

  public static String createBiometricVerifier () throws GeneralSecurityException, IOException {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
      throw new GeneralSecurityException("Biometric keystore requires API 23+");
    }
    deleteKey(BIOMETRIC_KEY_ALIAS);
    SecretKey key = getOrCreateAesKey(BIOMETRIC_KEY_ALIAS, true, true);
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.ENCRYPT_MODE, key);
    byte[] iv = cipher.getIV();
    byte[] plain = randomBytes(32);
    byte[] ciphertext = cipher.doFinal(plain);
    return encodeBiometricBlob(iv, ciphertext);
  }

  public static Cipher createBiometricDecryptCipher (String verifierEncoded)
    throws GeneralSecurityException, IOException {
    byte[] data = decode(verifierEncoded);
    if (data.length < 3 || data[0] != 1) {
      throw new GeneralSecurityException("Invalid biometric verifier");
    }
    int ivLength = data[1] & 0xff;
    byte[] iv = Arrays.copyOfRange(data, 2, 2 + ivLength);
    SecretKey key = getOrCreateAesKey(BIOMETRIC_KEY_ALIAS, true, true);
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
    return cipher;
  }

  public static byte[] getBiometricVerifierCiphertext (String verifierEncoded) {
    byte[] data = decode(verifierEncoded);
    int ivLength = data[1] & 0xff;
    return Arrays.copyOfRange(data, 2 + ivLength, data.length);
  }

  public static boolean simplifyForLogs () {
    return true;
  }
}
