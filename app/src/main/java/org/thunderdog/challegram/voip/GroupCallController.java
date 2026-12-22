package org.thunderdog.challegram.voip;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;

import org.thunderdog.challegram.tool.UI;

/** Native group call of tgcalls, voice only. Must be used on the main thread. */
@SuppressWarnings("JavaJniMissingFunction")
public final class GroupCallController {
  public interface Callback {
    void onJoinPayload (int audioSourceId, @NonNull String payload);
    void onNetworkStateChanged (boolean isConnected);
  }

  private final Callback callback;
  private long nativePtr;

  public GroupCallController (@NonNull Callback callback) {
    this.callback = callback;
    this.nativePtr = newInstance();
  }

  public boolean isCreated () {
    return nativePtr != 0;
  }

  public void requestJoinPayload () {
    if (nativePtr != 0) {
      requestJoinPayload(nativePtr);
    }
  }

  public void applyJoinResponse (@NonNull String payload) {
    if (nativePtr != 0) {
      applyJoinResponse(nativePtr, payload);
    }
  }

  public void setMuted (boolean isMuted) {
    if (nativePtr != 0) {
      updateMuted(nativePtr, isMuted);
    }
  }

  public void release () {
    if (nativePtr != 0) {
      destroyInstance(nativePtr);
      nativePtr = 0;
    }
  }

  // Called from tgvoip.cpp

  @Keep
  private void handleJoinPayload (int audioSourceId, String payload) {
    UI.post(() -> {
      if (nativePtr != 0) {
        callback.onJoinPayload(audioSourceId, payload);
      }
    });
  }

  @Keep
  private void handleNetworkState (boolean isConnected) {
    UI.post(() -> {
      if (nativePtr != 0) {
        callback.onNetworkStateChanged(isConnected);
      }
    });
  }

  private native long newInstance ();
  private native void requestJoinPayload (long ptr);
  private native void applyJoinResponse (long ptr, String payload);
  private native void updateMuted (long ptr, boolean isMuted);
  private native void destroyInstance (long ptr);
}
