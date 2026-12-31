/*
 * This file is a part of Tele Messenger, based on Telegram X
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package org.thunderdog.challegram.voip;

import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.U;
import org.thunderdog.challegram.service.TGCallService;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.voip.annotation.VideoState;

import tgx.flavor.Flavor;

/**
 * State of the video of the only private call. The camera works only while the user wants it
 * and the screen of the call is visible. A shared screen takes the place of the camera, and
 * goes on while other apps are in front. Must be used on the main thread.
 */
public final class CallVideo {
  public interface Listener {
    void onCallVideoChanged ();
  }

  private static int callId;
  private static boolean isCameraWanted, isViewVisible, isRemoteActive;
  private static final int SOURCE_NONE = 0, SOURCE_CAMERA = 1, SOURCE_SCREEN = 2;
  private static int source = SOURCE_NONE;
  // The permission of the user to capture the screen, while it is shared
  private static @Nullable Intent screenData;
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
      source = SOURCE_NONE;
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
    return source == SOURCE_CAMERA;
  }

  public static boolean isScreenSharing () {
    return screenData != null;
  }

  public static boolean startScreenShare (@NonNull Intent data) {
    TGCallService service = TGCallService.currentInstance();
    // Android 14+ wants the service of this type before the screen is captured
    if (controller == null || service == null || !service.setScreenSharing(true)) {
      return false;
    }
    screenData = data;
    Flavor.setCallScreenData(data);
    update();
    return true;
  }

  public static void stopScreenShare () {
    if (screenData == null) {
      return;
    }
    screenData = null;
    Flavor.setCallScreenData(null);
    update();
    TGCallService service = TGCallService.currentInstance();
    if (service != null) {
      service.setScreenSharing(false);
    }
  }

  private static void resetScreenShare () {
    screenData = null;
    U.isCallScreenShared = false;
    Flavor.setCallScreenData(null);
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
    source = SOURCE_NONE;
    resetScreenShare();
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
      resetScreenShare();
      controller = null;
      source = SOURCE_NONE;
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
    int newSource = screenData != null ? SOURCE_SCREEN :
      isCameraWanted && isViewVisible && Flavor.hasCameraPermission() ? SOURCE_CAMERA : SOURCE_NONE;
    if (controller != null && source != newSource) {
      // The capturer being replaced must stop before its native source is freed
      if (source == SOURCE_SCREEN || newSource == SOURCE_SCREEN) {
        Flavor.releaseCallCamera();
      }
      source = newSource;
      controller.setVideoSource(newSource != SOURCE_NONE, newSource == SOURCE_SCREEN);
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
