package org.thunderdog.challegram.service;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.GroupCallActivity;
import org.thunderdog.challegram.Log;
import org.thunderdog.challegram.R;
import org.thunderdog.challegram.U;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.data.TD;
import org.thunderdog.challegram.telegram.GroupCallListener;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.telegram.TdlibManager;
import org.thunderdog.challegram.tool.Intents;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.voip.GroupCallController;
import org.thunderdog.challegram.voip.VoIP;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tgx.flavor.Flavor;

/** Keeps the voice chat of a group going while the app is in background */
public class GroupCallService extends Service implements GroupCallListener, GroupCallController.Callback {
  private static final String EXTRA_ACCOUNT_ID = "account_id";
  private static final String EXTRA_GROUP_CALL_ID = "group_call_id";
  private static final String EXTRA_CHAT_ID = "chat_id";
  private static final int NOTIFICATION_ID = 0x6743;

  private static @Nullable GroupCallService current;
  private static @Nullable Runnable listener;

  private @Nullable Tdlib tdlib;
  private @Nullable GroupCallController controller;
  private int groupCallId;
  private long chatId;
  private boolean isJoined, isConnected, isMuted = true, isMutedByAdmin;
  private boolean isCameraWanted, isCameraOn, isViewVisible;
  private static final int MAX_VIDEOS = 4;
  public static final String SELF_VIDEO = "self";
  private @Nullable TdApi.MessageSender self;
  private final Map<String, TdApi.GroupCallParticipant> participants = new LinkedHashMap<>();

  public static void join (Context context, int accountId, int groupCallId, long chatId) {
    Intent intent = new Intent(context, GroupCallService.class);
    intent.putExtra(EXTRA_ACCOUNT_ID, accountId);
    intent.putExtra(EXTRA_GROUP_CALL_ID, groupCallId);
    intent.putExtra(EXTRA_CHAT_ID, chatId);
    ContextCompat.startForegroundService(context, intent);
  }

  public static @Nullable GroupCallService current () {
    return current;
  }

  public static void setListener (@Nullable Runnable newListener) {
    listener = newListener;
  }

  public static void leaveCurrent () {
    UI.post(() -> {
      if (current != null) {
        current.leave();
      }
    });
  }

  @Override
  public IBinder onBind (Intent intent) {
    return null;
  }

  @Override
  public int onStartCommand (Intent intent, int flags, int startId) {
    int accountId = intent != null ? intent.getIntExtra(EXTRA_ACCOUNT_ID, -1) : -1;
    int newGroupCallId = intent != null ? intent.getIntExtra(EXTRA_GROUP_CALL_ID, 0) : 0;
    long newChatId = intent != null ? intent.getLongExtra(EXTRA_CHAT_ID, 0) : 0;
    Tdlib newTdlib = accountId >= 0 ? TdlibManager.getTdlib(accountId) : null;
    if (newTdlib == null || newGroupCallId == 0) {
      stopSelf();
      return START_NOT_STICKY;
    }
    boolean isSame = controller != null && tdlib == newTdlib && groupCallId == newGroupCallId;
    if (!isSame) {
      release(true);
      tdlib = newTdlib;
      groupCallId = newGroupCallId;
      chatId = newChatId;
    }
    if (!showForeground()) {
      leave();
      return START_NOT_STICKY;
    }
    if (!isSame) {
      start();
    }
    return START_NOT_STICKY;
  }

  private boolean showForeground () {
    Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ?
      new Notification.Builder(this, U.getOtherNotificationChannel()) :
      new Notification.Builder(this);
    Intent open = new Intent(this, GroupCallActivity.class);
    builder
      .setSmallIcon(R.drawable.round_call_24_white)
      .setContentTitle(Lang.getString(R.string.VoiceChat))
      .setContentText(tdlib != null ? tdlib.chatTitle(chatId) : null)
      .setOngoing(true)
      .setContentIntent(PendingIntent.getActivity(this, NOTIFICATION_ID, open, Intents.mutabilityFlags(false)));
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        startForeground(NOTIFICATION_ID, builder.build(),
          ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE | ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
      } else {
        startForeground(NOTIFICATION_ID, builder.build());
      }
      return true;
    } catch (IllegalStateException | SecurityException e) {
      Log.e(Log.TAG_VOIP, "Unable to show the voice chat in foreground", e);
      return false;
    }
  }

  private void start () {
    current = this;
    VoIP.initialize(this);
    AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
    audio.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN);
    audio.setMode(AudioManager.MODE_IN_COMMUNICATION);
    audio.setSpeakerphoneOn(!audio.isWiredHeadsetOn() && !audio.isBluetoothA2dpOn());

    GroupCallController newController = new GroupCallController(this);
    controller = newController;
    if (!newController.isCreated()) {
      fail(null);
      return;
    }
    Tdlib tdlib = this.tdlib;
    int callId = groupCallId;
    tdlib.listeners().subscribeForGlobalUpdates(this);
    // Updates of participants come only after the call is received
    tdlib.send(new TdApi.GetGroupCall(callId), (groupCall, error) -> UI.post(() -> {
      if (controller != newController) {
        return;
      }
      if (error != null) {
        fail(error);
      } else {
        newController.requestJoinPayload();
      }
    }));
    notifyListener();
  }

  @Override
  public void onJoinPayload (int audioSourceId, @NonNull String payload) {
    Tdlib tdlib = this.tdlib;
    GroupCallController joining = controller;
    if (tdlib == null || joining == null) {
      return;
    }
    TdApi.GroupCallJoinParameters parameters =
      new TdApi.GroupCallJoinParameters(audioSourceId, payload, isMuted, false);
    tdlib.send(new TdApi.JoinVideoChat(groupCallId, null, parameters, ""), (response, error) -> UI.post(() -> {
      if (controller != joining) {
        return;
      }
      if (error != null) {
        fail(error);
        return;
      }
      joining.applyJoinResponse(response.text);
      joining.setMuted(isMuted);
      isJoined = true;
      tdlib.client().send(new TdApi.LoadGroupCallParticipants(groupCallId, 100), tdlib.silentHandler());
      // Again after a rejoin
      if (isCameraOn) {
        sendVideoEnabled(true);
      }
      updateVideos();
      notifyListener();
    }));
  }

  @Override
  public void onNetworkStateChanged (boolean isConnected) {
    this.isConnected = isConnected;
    notifyListener();
  }

  @Override
  public void onGroupCallUpdated (TdApi.GroupCall groupCall) {
    UI.post(() -> {
      if (controller == null || groupCall.id != groupCallId) {
        return;
      }
      if (!groupCall.isActive) {
        leave();
      } else if (isJoined && groupCall.needRejoin) {
        isJoined = false;
        controller.requestJoinPayload();
      } else if (isJoined && !groupCall.isJoined) {
        // Removed by an administrator, or joined from another device
        leave();
      }
    });
  }

  @Override
  public void onGroupCallParticipantUpdated (int updatedGroupCallId, TdApi.GroupCallParticipant participant) {
    UI.post(() -> {
      if (controller == null || updatedGroupCallId != groupCallId) {
        return;
      }
      TdApi.MessageSender id = participant.participantId;
      String key = id.getConstructor() == TdApi.MessageSenderUser.CONSTRUCTOR ?
        "u" + ((TdApi.MessageSenderUser) id).userId :
        "c" + ((TdApi.MessageSenderChat) id).chatId;
      if (participant.order.isEmpty()) {
        participants.remove(key);
      } else {
        participants.put(key, participant);
      }
      if (participant.isCurrentUser) {
        self = id;
        isMutedByAdmin = participant.isMutedForAllUsers && !participant.canUnmuteSelf;
        if (isMutedByAdmin && !isMuted) {
          isMuted = true;
          controller.setMuted(true);
        }
      }
      updateVideos();
      notifyListener();
    });
  }

  /** The camera and the videos of others work only while the screen of the call is visible */
  public void setViewVisible (boolean isVisible) {
    if (isViewVisible != isVisible) {
      isViewVisible = isVisible;
      updateCamera();
      updateVideos();
    }
  }

  public void setCameraWanted (boolean isWanted) {
    isCameraWanted = isWanted;
    updateCamera();
    notifyListener();
  }

  public boolean isCameraWanted () {
    return isCameraWanted;
  }

  public boolean canToggleCamera () {
    return isJoined;
  }

  private void updateCamera () {
    boolean needCamera = isJoined && isCameraWanted && isViewVisible && Flavor.hasCameraPermission();
    if (controller != null && isCameraOn != needCamera) {
      isCameraOn = needCamera;
      controller.setVideoEnabled(needCamera);
      sendVideoEnabled(needCamera);
      notifyListener();
    }
  }

  private void sendVideoEnabled (boolean isEnabled) {
    if (tdlib == null) {
      return;
    }
    tdlib.send(new TdApi.ToggleGroupCallIsMyVideoEnabled(groupCallId, isEnabled), (ok, error) -> {
      if (error != null && isEnabled) {
        UI.post(() -> {
          UI.showError(error);
          setCameraWanted(false);
        });
      }
    });
  }

  /** Videos on the screen: screen sharing first, then cameras, in the order of the participants */
  private List<Video> visibleVideos () {
    List<TdApi.GroupCallParticipant> list = sortedParticipants();
    List<Video> videos = new ArrayList<>();
    for (int pass = 0; pass < 2; pass++) {
      for (TdApi.GroupCallParticipant participant : list) {
        TdApi.GroupCallParticipantVideoInfo info = pass == 0 ? participant.screenSharingVideoInfo : participant.videoInfo;
        if (!participant.isCurrentUser && info != null && !info.isPaused && videos.size() < MAX_VIDEOS) {
          videos.add(new Video(participant, info));
        }
      }
    }
    return videos;
  }

  private static final class Video {
    final TdApi.GroupCallParticipant participant;
    final TdApi.GroupCallParticipantVideoInfo info;

    Video (TdApi.GroupCallParticipant participant, TdApi.GroupCallParticipantVideoInfo info) {
      this.participant = participant;
      this.info = info;
    }
  }

  private void updateVideos () {
    GroupCallController controller = this.controller;
    if (controller == null || !isJoined) {
      return;
    }
    if (isViewVisible) {
      for (Video video : visibleVideos()) {
        TdApi.MessageSender id = video.participant.participantId;
        long senderId = id.getConstructor() == TdApi.MessageSenderUser.CONSTRUCTOR ?
          ((TdApi.MessageSenderUser) id).userId :
          ((TdApi.MessageSenderChat) id).chatId;
        controller.addVideo(video.info, video.participant.audioSourceId, senderId,
          Flavor.getGroupVideoSink(video.info.endpointId));
      }
    }
    controller.commitVideos();
  }

  /** Keys of the tiles to show, the own camera last */
  public String[] videoKeys () {
    List<String> keys = new ArrayList<>();
    for (Video video : visibleVideos()) {
      keys.add(video.info.endpointId);
    }
    if (isCameraOn) {
      keys.add(SELF_VIDEO);
    }
    return keys.toArray(new String[0]);
  }

  public void toggleMuted () {
    if (controller == null || tdlib == null || !isJoined || isMutedByAdmin) {
      return;
    }
    isMuted = !isMuted;
    controller.setMuted(isMuted);
    TdApi.MessageSender sender = self != null ? self : new TdApi.MessageSenderUser(tdlib.myUserId());
    tdlib.send(new TdApi.ToggleGroupCallParticipantIsMuted(groupCallId, sender, isMuted), tdlib.typedOkHandler());
    notifyListener();
  }

  public boolean isMuted () {
    return isMuted;
  }

  public boolean isMutedByAdmin () {
    return isMutedByAdmin;
  }

  public boolean isConnected () {
    return isJoined && isConnected;
  }

  public String title () {
    return tdlib != null ? tdlib.chatTitle(chatId) : "";
  }

  public String participantList () {
    Tdlib tdlib = this.tdlib;
    if (tdlib == null) {
      return "";
    }
    List<TdApi.GroupCallParticipant> list = sortedParticipants();
    StringBuilder result = new StringBuilder();
    for (TdApi.GroupCallParticipant participant : list) {
      result
        .append(participant.isMutedForAllUsers ? "\uD83D\uDD07  " : "\uD83C\uDFA4  ")
        .append(tdlib.senderName(participant.participantId))
        .append('\n');
    }
    return result.toString();
  }

  /** A member of the group that can be invited to the chat */
  public static final class Invitee {
    public final long userId;
    public final String name;

    Invitee (long userId, String name) {
      this.userId = userId;
      this.name = name;
    }
  }

  public interface InviteesCallback {
    void onInvitees (@NonNull List<Invitee> invitees);
  }

  /** Members of the group that aren't in the chat yet, without bots and deleted accounts */
  public void loadInvitees (@NonNull InviteesCallback callback) {
    Tdlib tdlib = this.tdlib;
    if (tdlib == null) {
      return;
    }
    tdlib.send(new TdApi.SearchChatMembers(chatId, "", 200, null), (members, error) -> UI.post(() -> {
      if (this.tdlib != tdlib) {
        return;
      }
      if (error != null) {
        UI.showError(error);
        return;
      }
      List<Invitee> invitees = new ArrayList<>();
      for (TdApi.ChatMember member : members.members) {
        if (member.memberId.getConstructor() != TdApi.MessageSenderUser.CONSTRUCTOR) {
          continue;
        }
        long userId = ((TdApi.MessageSenderUser) member.memberId).userId;
        TdApi.User user = tdlib.cache().user(userId);
        if (user == null || tdlib.isSelfUserId(userId) || participants.containsKey("u" + userId) ||
          user.type.getConstructor() != TdApi.UserTypeRegular.CONSTRUCTOR) {
          continue;
        }
        invitees.add(new Invitee(userId, TD.getUserName(user)));
      }
      callback.onInvitees(invitees);
    }));
  }

  public void invite (@NonNull long[] userIds) {
    Tdlib tdlib = this.tdlib;
    if (tdlib == null || !isJoined) {
      return;
    }
    // TDLib takes at most 10 users at once
    for (int start = 0; start < userIds.length; start += 10) {
      long[] batch = Arrays.copyOfRange(userIds, start, Math.min(start + 10, userIds.length));
      tdlib.send(new TdApi.InviteVideoChatParticipants(groupCallId, batch), (ok, error) -> {
        if (error != null) {
          UI.post(() -> UI.showError(error));
        }
      });
    }
  }

  private List<TdApi.GroupCallParticipant> sortedParticipants () {
    List<TdApi.GroupCallParticipant> list = new ArrayList<>(participants.values());
    Collections.sort(list, (a, b) -> b.order.compareTo(a.order));
    return list;
  }

  private void fail (@Nullable TdApi.Error error) {
    if (error != null) {
      UI.showError(error);
    }
    leave();
  }

  public void leave () {
    release(true);
    stopForeground(true);
    stopSelf();
  }

  private void release (boolean sendLeave) {
    GroupCallController old = controller;
    if (old == null) {
      return;
    }
    controller = null;
    old.release();
    Flavor.clearGroupVideoSinks();
    if (tdlib != null) {
      tdlib.listeners().unsubscribeFromGlobalUpdates(this);
      if (sendLeave) {
        tdlib.client().send(new TdApi.LeaveGroupCall(groupCallId), tdlib.silentHandler());
      }
    }
    AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
    audio.setSpeakerphoneOn(false);
    audio.setMode(AudioManager.MODE_NORMAL);
    audio.abandonAudioFocus(null);
    participants.clear();
    self = null;
    isJoined = isConnected = isMutedByAdmin = false;
    isMuted = true;
    isCameraWanted = isCameraOn = false;
    current = null;
    notifyListener();
  }

  @Override
  public void onDestroy () {
    release(true);
    super.onDestroy();
  }

  private static void notifyListener () {
    if (listener != null) {
      listener.run();
    }
  }
}
