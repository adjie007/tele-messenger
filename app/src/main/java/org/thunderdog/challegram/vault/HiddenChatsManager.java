package org.thunderdog.challegram.vault;

import android.os.Build;

import androidx.annotation.NonNull;

import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.unsorted.AppContext;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import me.vkryl.core.reference.ReferenceList;

public final class HiddenChatsManager {
  public interface Listener {
    void onHiddenChatChanged (long chatId, boolean hidden);
  }

  private final int accountId;
  private final File file;
  private final Set<Long> hiddenChatIds = new LinkedHashSet<>();
  private final ReferenceList<Listener> listeners = new ReferenceList<>();
  private boolean loaded;

  public HiddenChatsManager (@NonNull Tdlib tdlib) {
    this.accountId = tdlib.accountId();
    this.file = new File(AppContext.get().getFilesDir(), "vault/hidden_chats_" + accountId + ".bin");
    load();
  }

  public void addListener (Listener listener) {
    listeners.add(listener);
  }

  public void removeListener (Listener listener) {
    listeners.remove(listener);
  }

  public boolean isHidden (long chatId) {
    synchronized (hiddenChatIds) {
      return hiddenChatIds.contains(chatId);
    }
  }

  public boolean hasHiddenChats () {
    synchronized (hiddenChatIds) {
      return !hiddenChatIds.isEmpty();
    }
  }

  public @NonNull long[] getHiddenChatIds () {
    synchronized (hiddenChatIds) {
      long[] ids = new long[hiddenChatIds.size()];
      int index = 0;
      for (long id : hiddenChatIds) {
        ids[index++] = id;
      }
      return ids;
    }
  }

  public boolean hideChat (long chatId) {
    return hideChats(new long[] { chatId });
  }

  public boolean hideChats (@NonNull long[] chatIds) {
    List<Long> changed = new ArrayList<>(chatIds.length);
    synchronized (hiddenChatIds) {
      for (long chatId : chatIds) {
        if (hiddenChatIds.add(chatId)) {
          changed.add(chatId);
        }
      }
      if (changed.isEmpty()) {
        return false;
      }
      saveLocked();
    }
    for (long chatId : changed) {
      notifyHiddenChanged(chatId, true);
    }
    return true;
  }

  public boolean unhideChat (long chatId) {
    boolean changed;
    synchronized (hiddenChatIds) {
      changed = hiddenChatIds.remove(chatId);
      if (changed) {
        saveLocked();
      }
    }
    if (changed) {
      notifyHiddenChanged(chatId, false);
    }
    return changed;
  }

  public boolean clear () {
    long[] oldIds;
    synchronized (hiddenChatIds) {
      if (hiddenChatIds.isEmpty()) {
        return false;
      }
      oldIds = getHiddenChatIds();
      hiddenChatIds.clear();
      deleteFileLocked();
    }
    for (long chatId : oldIds) {
      notifyHiddenChanged(chatId, false);
    }
    return true;
  }

  private void notifyHiddenChanged (long chatId, boolean hidden) {
    for (Listener listener : listeners) {
      listener.onHiddenChatChanged(chatId, hidden);
    }
  }

  private void load () {
    if (loaded) {
      return;
    }
    loaded = true;
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || !file.isFile()) {
      return;
    }
    try {
      byte[] encrypted = readFile(file);
      byte[] plain = VaultCrypto.decryptHiddenChats(encrypted);
      if (plain == null || plain.length < 4) {
        return;
      }
      ByteBuffer buffer = ByteBuffer.wrap(plain).order(ByteOrder.BIG_ENDIAN);
      int count = buffer.getInt();
      if (count < 0 || count > 100_000 || plain.length != 4 + count * 8) {
        return;
      }
      synchronized (hiddenChatIds) {
        for (int i = 0; i < count; i++) {
          hiddenChatIds.add(buffer.getLong());
        }
      }
    } catch (Throwable ignored) {
      // Corrupted file or invalidated key: treat as empty vault.
    }
  }

  private void saveLocked () {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
      return;
    }
    if (hiddenChatIds.isEmpty()) {
      deleteFileLocked();
      return;
    }
    try {
      byte[] plain = new byte[4 + hiddenChatIds.size() * 8];
      ByteBuffer buffer = ByteBuffer.wrap(plain).order(ByteOrder.BIG_ENDIAN);
      buffer.putInt(hiddenChatIds.size());
      for (long chatId : hiddenChatIds) {
        buffer.putLong(chatId);
      }
      byte[] encrypted = VaultCrypto.encryptHiddenChats(plain);
      File parent = file.getParentFile();
      if (parent != null && !parent.exists()) {
        parent.mkdirs();
      }
      File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
      try (FileOutputStream out = new FileOutputStream(tmp)) {
        out.write(encrypted);
        out.flush();
      }
      if (file.exists() && !file.delete()) {
        file.deleteOnExit();
      }
      if (!tmp.renameTo(file)) {
        try (FileOutputStream out = new FileOutputStream(file)) {
          out.write(encrypted);
          out.flush();
        }
        tmp.delete();
      }
    } catch (Throwable ignored) {
      // Keep data in memory even if persistence fails.
    }
  }

  private void deleteFileLocked () {
    try {
      if (file.exists()) {
        file.delete();
      }
      File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
      if (tmp.exists()) {
        tmp.delete();
      }
    } catch (Throwable ignored) { }
  }

  private static byte[] readFile (File file) throws Exception {
    try (FileInputStream in = new FileInputStream(file)) {
      long length = in.getChannel().size();
      if (length <= 0 || length > 10 * 1024 * 1024) {
        return null;
      }
      byte[] data = new byte[(int) length];
      int offset = 0;
      while (offset < data.length) {
        int read = in.read(data, offset, data.length - offset);
        if (read <= 0) {
          break;
        }
        offset += read;
      }
      return offset == data.length ? data : null;
    }
  }
}
