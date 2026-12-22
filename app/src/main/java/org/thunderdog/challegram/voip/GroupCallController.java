package org.thunderdog.challegram.voip;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.drinkless.tdlib.TdApi;

import org.thunderdog.challegram.tool.UI;

import tgx.flavor.Flavor;

/** Native group call of tgcalls. Must be used on the main thread. */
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

  public void setVideoEnabled (boolean isEnabled) {
    if (nativePtr != 0) {
      updateVideoEnabled(nativePtr, isEnabled);
    }
  }

  /** Collects a video to receive; applied by {@link #commitVideos()} */
  public void addVideo (@NonNull TdApi.GroupCallParticipantVideoInfo video, int audioSourceId, long userId, @Nullable Object sink) {
    if (nativePtr == 0) {
      return;
    }
    String[] semantics = new String[video.sourceGroups.length];
    int[][] sourceIds = new int[video.sourceGroups.length][];
    for (int i = 0; i < semantics.length; i++) {
      semantics[i] = video.sourceGroups[i].semantics;
      sourceIds[i] = video.sourceGroups[i].sourceIds;
    }
    addVideoChannel(nativePtr, video.endpointId, audioSourceId, userId, semantics, sourceIds, sink);
  }

  public void commitVideos () {
    if (nativePtr != 0) {
      commitVideoChannels(nativePtr);
    }
  }

  public void release () {
    if (nativePtr != 0) {
      // The camera must be stopped before the native video source is freed
      Flavor.releaseCallCamera();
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
  private native void updateVideoEnabled (long ptr, boolean isEnabled);
  private native void addVideoChannel (long ptr, String endpointId, int audioSourceId, long userId, String[] semantics, int[][] sourceIds, Object sink);
  private native void commitVideoChannels (long ptr);
  private native void destroyInstance (long ptr);
}
