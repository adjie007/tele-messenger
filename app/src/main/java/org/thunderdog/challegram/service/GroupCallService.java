package org.thunderdog.challegram.service;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.IBinder;
import android.text.TextUtils;
import android.widget.Toast;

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
import org.thunderdog.challegram.voip.gui.CallSettings;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import me.vkryl.core.StringUtils;
import tgx.flavor.Flavor;

/** Keeps the voice chat of a group going while the app is in background */
public class GroupCallService extends Service implements GroupCallListener, GroupCallController.Callback {
  private static final String EXTRA_ACCOUNT_ID = "account_id";
  private static final String EXTRA_GROUP_CALL_ID = "group_call_id";
  private static final String EXTRA_CHAT_ID = "chat_id";
  private static final String EXTRA_INVITE_LINK = "invite_link";
  private static final String EXTRA_MESSAGE_CHAT_ID = "message_chat_id";
  private static final String EXTRA_MESSAGE_ID = "message_id";
  private static final String EXTRA_UPGRADE_CALL_ID = "upgrade_call_id";
  private static final String EXTRA_AFTER_CALL_ID = "after_call_id";
  private static final String EXTRA_VIDEO = "video";
  private static final String EXTRA_USER_IDS = "user_ids";
  private static final String EXTRA_COPY_LINK = "copy_link";
  private static final int NOTIFICATION_ID = 0x6743;
  private static final int E2E_TIMEOUT_MS = 50;

  private static @Nullable GroupCallService current;
  private static @Nullable Runnable listener;

  // The two are read by the threads that encrypt the call
  private volatile @Nullable Tdlib tdlib;
  private @Nullable GroupCallController controller;
  private volatile int groupCallId;
  // TDLib holds the requests to encrypt while the call is joined, so none are sent then
  private volatile boolean isE2eReady;
  private boolean isSwitching;
  // An encrypted call that isn't of a group; its id is known only after it is joined
  private boolean isConference;
  // How to join it; null until the link of a call being created is known
  private @Nullable TdApi.InputGroupCall inputGroupCall;
  // The private call being turned into this one, by this side and by the other one
  private int upgradeCallId, afterCallId;
  private boolean isVideoCall;
  private @Nullable long[] userIdsToInvite;
  private boolean needCopyLink;
  private static int upgradedAccountId, upgradedCallId;
  private String inputKey = "";
  private final List<PendingParticipant> pendingParticipants = new ArrayList<>();
  private final Map<Integer, String[]> pendingEmojis = new LinkedHashMap<>();
  private @Nullable String[] emojis;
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

  /** Joins an encrypted call that isn't of a group, by its link or by the message of an invitation */
  public static void joinConference (Context context, int accountId, @Nullable String inviteLink, long messageChatId, long messageId) {
    Intent intent = new Intent(context, GroupCallService.class);
    intent.putExtra(EXTRA_ACCOUNT_ID, accountId);
    intent.putExtra(EXTRA_INVITE_LINK, inviteLink);
    intent.putExtra(EXTRA_MESSAGE_CHAT_ID, messageChatId);
    intent.putExtra(EXTRA_MESSAGE_ID, messageId);
    ContextCompat.startForegroundService(context, intent);
  }

  /** Turns a private call into an encrypted group call and invites the users to it */
  public static void upgrade (Context context, int accountId, int callId, long[] userIds, boolean isVideo, boolean copyLink) {
    Intent intent = new Intent(context, GroupCallService.class);
    intent.putExtra(EXTRA_ACCOUNT_ID, accountId);
    intent.putExtra(EXTRA_UPGRADE_CALL_ID, callId);
    intent.putExtra(EXTRA_USER_IDS, userIds);
    intent.putExtra(EXTRA_VIDEO, isVideo);
    intent.putExtra(EXTRA_COPY_LINK, copyLink);
    ContextCompat.startForegroundService(context, intent);
  }

  public @Nullable Tdlib tdlib () {
    return tdlib;
  }

  /** The way for anyone to join, to be sent by hand */
  public void copyInviteLink () {
    Tdlib tdlib = this.tdlib;
    if (tdlib == null || !isJoined) {
      return;
    }
    if (isConference) {
      tdlib.send(new TdApi.GetGroupCall(groupCallId), (groupCall, error) -> UI.post(() -> {
        if (groupCall != null && !StringUtils.isEmpty(groupCall.inviteLink)) {
          UI.copyText(groupCall.inviteLink, R.string.CopiedLink);
        } else if (error != null) {
          UI.showError(error);
        }
      }));
    } else {
      tdlib.send(new TdApi.GetVideoChatInviteLink(groupCallId, false), (link, error) -> UI.post(() -> {
        if (link != null) {
          UI.copyText(link.url, R.string.CopiedLink);
        } else {
          UI.showError(error);
        }
      }));
    }
  }

  /** Follows the other side of a private call into the group call it was turned into */
  public static void joinAfterCall (Context context, int accountId, int callId, String inviteLink, boolean isVideo) {
    Intent intent = new Intent(context, GroupCallService.class);
    intent.putExtra(EXTRA_ACCOUNT_ID, accountId);
    intent.putExtra(EXTRA_INVITE_LINK, inviteLink);
    intent.putExtra(EXTRA_AFTER_CALL_ID, callId);
    intent.putExtra(EXTRA_VIDEO, isVideo);
    ContextCompat.startForegroundService(context, intent);
  }

  /** A way into the call when Android doesn't let it start by itself */
  public static void showJoinNotification (Context context, int accountId, String inviteLink) {
    Intent intent = new Intent(context, GroupCallActivity.class);
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    intent.putExtra(GroupCallActivity.EXTRA_ACCOUNT_ID, accountId);
    intent.putExtra(GroupCallActivity.EXTRA_INVITE_LINK, inviteLink);
    Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ?
      new Notification.Builder(context, U.getOtherNotificationChannel()) :
      new Notification.Builder(context);
    builder
      .setSmallIcon(R.drawable.round_call_24_white)
      .setContentTitle(Lang.getString(R.string.GroupCall))
      .setContentText(Lang.getString(R.string.GroupCallTapToJoin))
      .setAutoCancel(true)
      .setContentIntent(PendingIntent.getActivity(context, NOTIFICATION_ID + 1, intent,
        PendingIntent.FLAG_UPDATE_CURRENT | Intents.mutabilityFlags(false)));
    NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
    manager.notify(NOTIFICATION_ID + 1, builder.build());
  }

  /** Whether the call is being turned into a group call right now */
  public static boolean isUpgrading () {
    return current != null && current.upgradeCallId != 0 && current.inputGroupCall == null;
  }

  /** Whether this side turned the private call into a group call */
  public static boolean hasUpgraded (int accountId, int callId) {
    return upgradedAccountId == accountId && upgradedCallId == callId;
  }

  private static final class PendingParticipant {
    final int groupCallId;
    final TdApi.GroupCallParticipant participant;

    PendingParticipant (int groupCallId, TdApi.GroupCallParticipant participant) {
      this.groupCallId = groupCallId;
      this.participant = participant;
    }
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
    String inviteLink = intent != null ? intent.getStringExtra(EXTRA_INVITE_LINK) : null;
    long messageChatId = intent != null ? intent.getLongExtra(EXTRA_MESSAGE_CHAT_ID, 0) : 0;
    long messageId = intent != null ? intent.getLongExtra(EXTRA_MESSAGE_ID, 0) : 0;
    TdApi.InputGroupCall input =
      inviteLink != null ? new TdApi.InputGroupCallLink(inviteLink) :
      messageId != 0 ? new TdApi.InputGroupCallMessage(messageChatId, messageId) : null;
    int newUpgradeCallId = intent != null ? intent.getIntExtra(EXTRA_UPGRADE_CALL_ID, 0) : 0;
    boolean isNewConference = input != null || newUpgradeCallId != 0;
    String newInputKey = !isNewConference ? "" :
      inviteLink + "/" + messageChatId + "/" + messageId + "/" + newUpgradeCallId;
    if (newTdlib == null || (newGroupCallId == 0 && !isNewConference)) {
      stopSelf();
      return START_NOT_STICKY;
    }
    boolean isSame = controller != null && tdlib == newTdlib &&
      (isNewConference ? inputKey.equals(newInputKey) : !isConference && groupCallId == newGroupCallId);
    if (!isSame) {
      isSwitching = true;
      release(true);
      isSwitching = false;
      tdlib = newTdlib;
      groupCallId = newGroupCallId;
      chatId = newChatId;
      inputGroupCall = input;
      inputKey = newInputKey;
      isConference = isNewConference;
      upgradeCallId = newUpgradeCallId;
      afterCallId = intent.getIntExtra(EXTRA_AFTER_CALL_ID, 0);
      isVideoCall = intent.getBooleanExtra(EXTRA_VIDEO, false);
      userIdsToInvite = intent.getLongArrayExtra(EXTRA_USER_IDS);
      needCopyLink = intent.getBooleanExtra(EXTRA_COPY_LINK, false);
    }
    if (!showForeground()) {
      // Refused with the microphone; Android crashes an app whose service doesn't show in
      // foreground at all, so it does without it before it stops
      showForegroundBriefly();
      if (inviteLink != null) {
        showJoinNotification(this, accountId, inviteLink);
      }
      leave();
      stopForeground(true);
      stopSelf();
      return START_NOT_STICKY;
    }
    if (!isSame) {
      start();
    } else if (newUpgradeCallId != 0) {
      // Add Member again while the call is being moved
      long[] userIds = intent.getLongArrayExtra(EXTRA_USER_IDS);
      needCopyLink |= inputGroupCall == null && intent.getBooleanExtra(EXTRA_COPY_LINK, false);
      if (userIds != null) {
        if (inputGroupCall != null) {
          invite(userIds);
        } else {
          userIdsToInvite = userIds;
        }
      }
    }
    return START_NOT_STICKY;
  }

  private void showForegroundBriefly () {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      Notification.Builder builder = new Notification.Builder(this, U.getOtherNotificationChannel())
        .setSmallIcon(R.drawable.round_call_24_white)
        .setContentTitle(Lang.getString(R.string.GroupCall));
      try {
        startForeground(NOTIFICATION_ID, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
      } catch (IllegalStateException | SecurityException e) {
        Log.e(Log.TAG_VOIP, "Unable to show the service at all", e);
      }
    }
  }

  private boolean showForeground () {
    Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ?
      new Notification.Builder(this, U.getOtherNotificationChannel()) :
      new Notification.Builder(this);
    Intent open = new Intent(this, GroupCallActivity.class);
    builder
      .setSmallIcon(R.drawable.round_call_24_white)
      .setContentTitle(Lang.getString(R.string.VoiceChat))
      .setContentText(tdlib != null && chatId != 0 ? tdlib.chatTitle(chatId) : null)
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
    int privateCallId = upgradeCallId != 0 ? upgradeCallId : afterCallId;
    if (privateCallId == 0) {
      setupAudio();
    } else {
      // The private call has the audio until it ends; the microphone stays as it was in it
      CallSettings settings = tdlib.cache().getCallSettings(privateCallId);
      isMuted = settings != null && settings.isMicMuted();
    }

    GroupCallController newController = new GroupCallController(this, isConference);
    controller = newController;
    if (!newController.isCreated()) {
      fail(null);
      return;
    }
    Tdlib tdlib = this.tdlib;
    int callId = groupCallId;
    tdlib.listeners().subscribeForGlobalUpdates(this);
    if (isConference) {
      newController.requestJoinPayload();
      notifyListener();
      return;
    }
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
    if (isConference) {
      TdApi.Function<TdApi.GroupCallInfo> function = inputGroupCall != null ?
        new TdApi.JoinGroupCall(inputGroupCall, parameters) :
        new TdApi.CreateGroupCall(parameters);
      Tdlib joinTdlib = tdlib;
      // The process may have just been started by answering
      joinTdlib.awaitInitialization(() -> joinTdlib.send(function, (info, error) -> UI.post(() -> {
        if (controller != joining) {
          // Left while joining
          if (info != null) {
            joinTdlib.client().send(new TdApi.LeaveGroupCall(info.groupCallId), joinTdlib.silentHandler());
          }
          return;
        }
        if (error != null) {
          fail(error);
          return;
        }
        groupCallId = info.groupCallId;
        // What came before the id of the call was known
        for (PendingParticipant pending : pendingParticipants) {
          if (pending.groupCallId == groupCallId) {
            applyParticipant(pending.participant);
          }
        }
        pendingParticipants.clear();
        String[] pending = pendingEmojis.get(groupCallId);
        if (pending != null) {
          emojis = pending;
        }
        pendingEmojis.clear();
        onJoined(joining, info.joinPayload);
      })));
      return;
    }
    tdlib.send(new TdApi.JoinVideoChat(groupCallId, null, parameters, ""), (response, error) -> UI.post(() -> {
      if (controller != joining) {
        return;
      }
      if (error != null) {
        fail(error);
        return;
      }
      onJoined(joining, response.text);
    }));
  }

  private void onJoined (GroupCallController joining, String joinPayload) {
    Tdlib tdlib = this.tdlib;
    if (tdlib == null) {
      return;
    }
    joining.applyJoinResponse(joinPayload);
    joining.setMuted(isMuted);
    isJoined = true;
    isE2eReady = true;
    tdlib.client().send(new TdApi.LoadGroupCallParticipants(groupCallId, 100), tdlib.silentHandler());
    // Again after a rejoin
    if (isCameraOn) {
      sendVideoEnabled(true);
    }
    updateVideos();
    notifyListener();
    if (upgradeCallId != 0 && inputGroupCall == null) {
      requestInviteLink(joining);
    } else if (afterCallId != 0) {
      // Once: a rejoin keeps the camera and the speaker as the user has them
      afterCallId = 0;
      takeOver(joining);
    }
  }

  private void requestInviteLink (GroupCallController joining) {
    Tdlib tdlib = this.tdlib;
    if (tdlib == null) {
      return;
    }
    tdlib.send(new TdApi.GetGroupCall(groupCallId), (groupCall, error) -> UI.post(() -> {
      if (controller == joining && groupCall != null) {
        finishUpgrade(groupCall.inviteLink);
      }
    }));
    // The private call goes on if the link doesn't come
    UI.post(() -> {
      if (controller == joining && inputGroupCall == null) {
        UI.showToast(R.string.GroupCallUpgradeFailed, Toast.LENGTH_SHORT);
        leave();
      }
    }, 15000);
  }

  private void finishUpgrade (@Nullable String inviteLink) {
    Tdlib tdlib = this.tdlib;
    GroupCallController controller = this.controller;
    if (tdlib == null || controller == null || !isJoined || upgradeCallId == 0 || inputGroupCall != null ||
      StringUtils.isEmpty(inviteLink)) {
      return;
    }
    TdApi.Call call = tdlib.cache().getCall(upgradeCallId);
    if (call == null || TD.isFinished(call)) {
      // The other side hung up meanwhile
      leave();
      return;
    }
    inputGroupCall = new TdApi.InputGroupCallLink(inviteLink);
    upgradedAccountId = tdlib.id();
    upgradedCallId = call.id;
    TGCallService service = TGCallService.currentInstance();
    int duration = Math.max(0, tdlib.context().calls().getCallDuration(tdlib, call.id));
    tdlib.client().send(new TdApi.DiscardCall(call.id, false, inviteLink, duration, call.isVideo,
      service != null ? service.getConnectionId() : 0), tdlib.silentHandler());
    if (userIdsToInvite != null) {
      invite(userIdsToInvite);
      userIdsToInvite = null;
    }
    if (needCopyLink) {
      needCopyLink = false;
      UI.copyText(inviteLink, R.string.CopiedLink);
    }
    takeOver(controller);
  }

  /** Takes the audio and the camera once the private call let them go, and shows the screen */
  private void takeOver (GroupCallController joining) {
    if (UI.getUiState() == UI.State.RESUMED) {
      startActivity(new Intent(this, GroupCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    awaitPrivateCallEnd(joining, 30);
  }

  private void awaitPrivateCallEnd (GroupCallController joining, int attemptsLeft) {
    UI.post(() -> {
      if (controller != joining) {
        return;
      }
      if (attemptsLeft > 0 && TGCallService.currentInstance() != null) {
        awaitPrivateCallEnd(joining, attemptsLeft - 1);
        return;
      }
      setupAudio();
      joining.setMuted(isMuted);
      if (isVideoCall && Flavor.hasCameraPermission()) {
        setCameraWanted(true);
      }
    }, 500);
  }

  private void setupAudio () {
    AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
    audio.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN);
    audio.setMode(AudioManager.MODE_IN_COMMUNICATION);
    audio.setSpeakerphoneOn(!audio.isWiredHeadsetOn() && !audio.isBluetoothA2dpOn());
  }

  @Override
  public @Nullable byte[] onTransformData (@NonNull byte[] data, long userId, boolean isEncrypt, int unencryptedPrefixSize) {
    Tdlib tdlib = this.tdlib;
    int callId = groupCallId;
    if (tdlib == null || callId == 0 || !isE2eReady) {
      return null;
    }
    TdApi.Function<TdApi.Data> function = isEncrypt ?
      new TdApi.EncryptGroupCallData(callId, new TdApi.GroupCallDataChannelMain(), data, unencryptedPrefixSize) :
      new TdApi.DecryptGroupCallData(callId, new TdApi.MessageSenderUser(userId), new TdApi.GroupCallDataChannelMain(), data);
    CountDownLatch latch = new CountDownLatch(1);
    AtomicReference<byte[]> result = new AtomicReference<>();
    tdlib.client().send(function, object -> {
      if (object.getConstructor() == TdApi.Data.CONSTRUCTOR) {
        result.set(((TdApi.Data) object).data);
      }
      latch.countDown();
    });
    try {
      // A late frame is worth nothing
      latch.await(E2E_TIMEOUT_MS, TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    return result.get();
  }

  @Override
  public void onGroupCallVerificationStateChanged (int updatedGroupCallId, int generation, String[] newEmojis) {
    UI.post(() -> {
      if (controller == null || !isConference) {
        return;
      }
      if (groupCallId == 0) {
        pendingEmojis.put(updatedGroupCallId, newEmojis);
      } else if (updatedGroupCallId == groupCallId) {
        emojis = newEmojis;
        notifyListener();
      }
    });
  }

  /** Emoji that are the same for everyone in an encrypted call, or empty */
  public String verificationEmojis () {
    return emojis != null ? TextUtils.join(" ", emojis) : "";
  }

  public boolean isOfGroup () {
    return !isConference;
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
      finishUpgrade(groupCall.inviteLink);
      if (!groupCall.isActive) {
        leave();
      } else if (isJoined && groupCall.needRejoin) {
        isJoined = false;
        isE2eReady = false;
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
      if (controller != null && isConference && groupCallId == 0) {
        pendingParticipants.add(new PendingParticipant(updatedGroupCallId, participant));
        return;
      }
      if (controller == null || updatedGroupCallId != groupCallId) {
        return;
      }
      applyParticipant(participant);
      updateVideos();
      notifyListener();
    });
  }

  private void applyParticipant (TdApi.GroupCallParticipant participant) {
      TdApi.MessageSender id = participant.participantId;
      String key = id.getConstructor() == TdApi.MessageSenderUser.CONSTRUCTOR ?
        "u" + ((TdApi.MessageSenderUser) id).userId :
        "c" + ((TdApi.MessageSenderChat) id).chatId;
      if (participant.order.isEmpty()) {
        participants.remove(key);
      } else {
        participants.put(key, participant);
        if (controller != null && id.getConstructor() == TdApi.MessageSenderUser.CONSTRUCTOR) {
          long userId = ((TdApi.MessageSenderUser) id).userId;
          controller.setAudioSource(participant.audioSourceId, userId);
          if (participant.screenSharingAudioSourceId != 0) {
            controller.setAudioSource(participant.screenSharingAudioSourceId, userId);
          }
        }
      }
      if (participant.isCurrentUser) {
        self = id;
        isMutedByAdmin = participant.isMutedForAllUsers && !participant.canUnmuteSelf;
        if (isMutedByAdmin && !isMuted) {
          isMuted = true;
          if (controller != null) {
            controller.setMuted(true);
          }
        }
      }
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
    if (isConference) {
      return Lang.getString(R.string.GroupCall);
    }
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

  /** Contacts that can be invited to an encrypted call, without bots and deleted accounts */
  public static void loadContacts (Tdlib tdlib, Set<Long> excludedUserIds, @NonNull InviteesCallback callback) {
    tdlib.send(new TdApi.SearchContacts("", 200), (users, error) -> UI.post(() -> {
      if (error != null) {
        UI.showError(error);
        return;
      }
      List<Invitee> invitees = new ArrayList<>();
      for (long userId : users.userIds) {
        TdApi.User user = tdlib.cache().user(userId);
        if (user == null || tdlib.isSelfUserId(userId) || excludedUserIds.contains(userId) ||
          user.type.getConstructor() != TdApi.UserTypeRegular.CONSTRUCTOR) {
          continue;
        }
        invitees.add(new Invitee(userId, TD.getUserName(user)));
      }
      callback.onInvitees(invitees);
    }));
  }

  /** Who isn't in the chat yet: members of its group, or contacts for a call without one */
  public void loadInvitees (@NonNull InviteesCallback callback) {
    Tdlib tdlib = this.tdlib;
    if (tdlib == null) {
      return;
    }
    if (isConference) {
      Set<Long> joined = new HashSet<>();
      for (TdApi.GroupCallParticipant participant : participants.values()) {
        if (participant.participantId.getConstructor() == TdApi.MessageSenderUser.CONSTRUCTOR) {
          joined.add(((TdApi.MessageSenderUser) participant.participantId).userId);
        }
      }
      loadContacts(tdlib, joined, callback);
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
    if (isConference) {
      for (long userId : userIds) {
        tdlib.send(new TdApi.InviteGroupCallParticipant(groupCallId, userId, isVideoCall || isCameraWanted), (result, error) -> UI.post(() -> {
          if (error != null) {
            UI.showError(error);
          } else if (result.getConstructor() != TdApi.InviteGroupCallParticipantResultSuccess.CONSTRUCTOR) {
            UI.showToast(Lang.getString(R.string.GroupCallInviteFailed, tdlib.cache().userName(userId)), Toast.LENGTH_LONG);
          }
        }));
      }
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
    if (TGCallService.currentInstance() == null) {
      Flavor.clearGroupVideoSinks();
    }
    if (tdlib != null) {
      tdlib.listeners().unsubscribeFromGlobalUpdates(this);
      if (sendLeave && groupCallId != 0) {
        tdlib.client().send(new TdApi.LeaveGroupCall(groupCallId), tdlib.silentHandler());
      }
    }
    if (TGCallService.currentInstance() == null) {
      AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
      audio.setSpeakerphoneOn(false);
      audio.setMode(AudioManager.MODE_NORMAL);
      audio.abandonAudioFocus(null);
    }
    participants.clear();
    self = null;
    // A new call must not use the id of the left one to encrypt
    isE2eReady = false;
    groupCallId = 0;
    inputGroupCall = null;
    inputKey = "";
    isConference = isVideoCall = false;
    upgradeCallId = afterCallId = 0;
    needCopyLink = false;
    userIdsToInvite = null;
    emojis = null;
    pendingParticipants.clear();
    pendingEmojis.clear();
    isJoined = isConnected = isMutedByAdmin = false;
    isMuted = true;
    isCameraWanted = isCameraOn = false;
    current = null;
    if (!isSwitching) {
      notifyListener();
    }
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
