/*
 * This file is a part of Tele Messenger, based on Telegram X
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package org.thunderdog.challegram.voip;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.voip.annotation.VideoState;

import tgx.flavor.Flavor;

/**
 * State of the video of the only private call. The camera works only while the user wants it
 * and the screen of the call is visible. Must be used on the main thread.
 */
public final class CallVideo {
  public interface Listener {
    void onCallVideoChanged ();
  }

  private static int callId;
  private static boolean isCameraWanted, isViewVisible, isCameraOn, isRemoteActive;
  private static boolean isCompact;
  // Whether the other party has reported the state of its video, and whether its video arrives
  private static boolean isRemoteStateKnown, hasRemoteFrames;
  private static volatile boolean isRemoteFrameSeen;
  private static final String TAG = "CallVideo";
  private static @Nullable TgCallsController controller;
  private static @Nullable Listener listener;

  private CallVideo () { }

  /** Camera is on from the start in video calls */
  public static void prepare (@NonNull TdApi.Call call) {
    if (callId != call.id) {
      callId = call.id;
      isCameraWanted = call.isVideo;
      isCameraOn = false;
      resetRemoteVideo();
    }
  }

  private static void resetRemoteVideo () {
    isRemoteActive = isRemoteStateKnown = hasRemoteFrames = false;
    isRemoteFrameSeen = false;
  }

  public static void setListener (@Nullable Listener newListener) {
    listener = newListener;
  }

  public static boolean isCameraWanted () {
    return isCameraWanted;
  }

  public static boolean isCameraOn () {
    return isCameraOn;
  }

  public static boolean isRemoteActive () {
    // The report of the other party may not reach us, while its video does
    return isRemoteStateKnown ? isRemoteActive : hasRemoteFrames;
  }

  /** Every frame of the video of the other party, on a thread of the decoder */
  public static void onRemoteFrame (int width, int height) {
    if (!isRemoteFrameSeen) {
      isRemoteFrameSeen = true;
      android.util.Log.i(TAG, "First remote frame: " + width + "x" + height);
      UI.post(() -> {
        hasRemoteFrames = true;
        notifyListener();
      });
    }
  }

  /** In the small window of picture-in-picture */
  public static boolean isCompact () {
    return isCompact;
  }

  public static void setCompact (boolean compact) {
    isCompact = compact;
    notifyListener();
  }

  public static void setCameraWanted (boolean isWanted) {
    isCameraWanted = isWanted;
    update();
  }

  public static void setViewVisible (boolean isVisible) {
    isViewVisible = isVisible;
    update();
  }

  static void attach (@NonNull TgCallsController newController, @NonNull TdApi.Call call) {
    prepare(call);
    controller = newController;
    isCameraOn = false;
    resetRemoteVideo();
    android.util.Log.i(TAG, "Call started, library version " + newController.getLibraryVersion());
    Object sink = Flavor.getRemoteVideoSink();
    if (sink != null) {
      newController.setVideoSink(sink);
    }
    update();
  }

  static void detach (@NonNull TgCallsController oldController) {
    if (controller == oldController) {
      Flavor.releaseCallCamera();
      controller = null;
      isCameraOn = false;
      resetRemoteVideo();
      notifyListener();
    }
  }

  static void onRemoteVideoStateChanged (@NonNull TgCallsController source, @VideoState int state) {
    UI.post(() -> {
      if (controller == source) {
        android.util.Log.i(TAG, "Remote video state: " + state);
        isRemoteStateKnown = true;
        isRemoteActive = state == VideoState.ACTIVE;
        notifyListener();
      }
    });
  }

  private static void update () {
    boolean needCamera = isCameraWanted && isViewVisible && Flavor.hasCameraPermission();
    if (controller != null && isCameraOn != needCamera) {
      isCameraOn = needCamera;
      controller.setVideoEnabled(needCamera);
    }
    notifyListener();
  }

  /** Call once the permission for the camera is granted */
  public static void onPermissionChanged () {
    update();
  }

  private static void notifyListener () {
    if (listener != null) {
      listener.onCallVideoChanged();
    }
  }
}
