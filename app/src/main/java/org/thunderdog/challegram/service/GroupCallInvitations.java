package org.thunderdog.challegram.service;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.RingtoneManager;
import android.os.Build;

import androidx.annotation.Nullable;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.BuildConfig;
import org.thunderdog.challegram.GroupCallInviteActivity;
import org.thunderdog.challegram.Log;
import org.thunderdog.challegram.R;
import org.thunderdog.challegram.U;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.receiver.GroupCallDeclineReceiver;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.tool.Intents;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.unsorted.AppContext;
import org.thunderdog.challegram.unsorted.Passcode;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Rings when someone invites to a group call that isn't of a chat */
public final class GroupCallInvitations {
  public static final String EXTRA_ACCOUNT_ID = "account_id";
  public static final String EXTRA_CHAT_ID = "chat_id";
  public static final String EXTRA_MESSAGE_ID = "message_id";
  public static final String EXTRA_ANSWER = "answer";

  private static final int NOTIFICATION_ID = 0x6750;
  public static final long RING_MS = 60000;

  public interface Listener {
    /** The invitation no longer waits for an answer */
    void onInvitationGone (String tag);
  }

  private static @Nullable Listener listener;
  // So that deleting a long history doesn't ask the system to cancel each of its messages
  private static final Set<String> ringing = Collections.newSetFromMap(new ConcurrentHashMap<>());

  private GroupCallInvitations () { }

  public static void setListener (Listener newListener) {
    listener = newListener;
  }

  public static void removeListener (Listener oldListener) {
    if (listener == oldListener) {
      listener = null;
    }
  }

  public static String tag (int accountId, long chatId, long messageId) {
    return "group_call:" + accountId + ":" + chatId + ":" + messageId;
  }

  private static boolean isWaiting (TdApi.MessageGroupCall call) {
    return !call.isActive && !call.wasMissed && call.duration == 0;
  }

  public static void onNewMessage (Tdlib tdlib, TdApi.Message message) {
    if (!BuildConfig.CALLS_AVAILABLE || message.isOutgoing || message.sendingState != null ||
      message.content.getConstructor() != TdApi.MessageGroupCall.CONSTRUCTOR ||
      !isWaiting((TdApi.MessageGroupCall) message.content)) {
      return;
    }
    // Old invitations also arrive after being offline
    long leftMs = message.date * 1000L + RING_MS - tdlib.currentTimeMillis();
    if (leftMs <= 0) {
      return;
    }
    boolean isVideo = ((TdApi.MessageGroupCall) message.content).isVideo;
    tdlib.send(new TdApi.GetOption("can_accept_calls"), (value, error) -> {
      // Calls can be turned off for this device in the list of devices
      if (value != null && value.getConstructor() == TdApi.OptionValueBoolean.CONSTRUCTOR &&
        !((TdApi.OptionValueBoolean) value).value) {
        return;
      }
      UI.post(() -> show(tdlib, message, isVideo, Math.min(leftMs, RING_MS)));
    });
  }

  public static void onContentChanged (int accountId, long chatId, long messageId, TdApi.MessageContent content) {
    if (content.getConstructor() == TdApi.MessageGroupCall.CONSTRUCTOR && !isWaiting((TdApi.MessageGroupCall) content)) {
      cancel(accountId, chatId, messageId);
    }
  }

  public static void onDeleted (int accountId, long chatId, long[] messageIds) {
    for (long messageId : messageIds) {
      if (ringing.contains(tag(accountId, chatId, messageId))) {
        cancel(accountId, chatId, messageId);
      }
    }
  }

  public static void cancel (int accountId, long chatId, long messageId) {
    String tag = tag(accountId, chatId, messageId);
    ringing.remove(tag);
    NotificationManager manager = manager();
    if (manager != null) {
      manager.cancel(tag, NOTIFICATION_ID);
    }
    UI.post(() -> {
      if (listener != null) {
        listener.onInvitationGone(tag);
      }
    });
  }

  private static @Nullable NotificationManager manager () {
    return (NotificationManager) AppContext.get().getSystemService(Context.NOTIFICATION_SERVICE);
  }

  private static Intent screen (int accountId, long chatId, long messageId, boolean answer) {
    Intent intent = new Intent(AppContext.get(), GroupCallInviteActivity.class);
    // Also makes the pending intents of different invitations distinct
    intent.setAction(tag(accountId, chatId, messageId) + (answer ? ":answer" : ""));
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    intent.putExtra(EXTRA_ACCOUNT_ID, accountId);
    intent.putExtra(EXTRA_CHAT_ID, chatId);
    intent.putExtra(EXTRA_MESSAGE_ID, messageId);
    intent.putExtra(EXTRA_ANSWER, answer);
    return intent;
  }

  private static void show (Tdlib tdlib, TdApi.Message message, boolean isVideo, long leftMs) {
    NotificationManager manager = manager();
    if (manager == null) {
      return;
    }
    Context context = AppContext.get();
    int accountId = tdlib.id();
    long userId = message.senderId.getConstructor() == TdApi.MessageSenderUser.CONSTRUCTOR ?
      ((TdApi.MessageSenderUser) message.senderId).userId : 0;
    // The app passcode hides who calls, as for private calls
    String name = userId != 0 && !Passcode.instance().isLockedForIncomingCalls() ?
      tdlib.cache().userName(userId) : Lang.getString(R.string.GroupCall);
    String text = Lang.getString(isVideo ? R.string.GroupCallIncomingVideo : R.string.GroupCallIncoming);
    // Another call goes on: no ringing over it
    boolean isBusy = TGCallService.currentInstance() != null || GroupCallService.current() != null;

    PendingIntent screen = PendingIntent.getActivity(context, 0,
      screen(accountId, message.chatId, message.id, false),
      PendingIntent.FLAG_UPDATE_CURRENT | Intents.mutabilityFlags(false));
    PendingIntent answer = PendingIntent.getActivity(context, 0,
      screen(accountId, message.chatId, message.id, true),
      PendingIntent.FLAG_UPDATE_CURRENT | Intents.mutabilityFlags(false));
    Intent declineIntent = new Intent(context, GroupCallDeclineReceiver.class);
    declineIntent.setAction(tag(accountId, message.chatId, message.id));
    declineIntent.putExtra(EXTRA_ACCOUNT_ID, accountId);
    declineIntent.putExtra(EXTRA_CHAT_ID, message.chatId);
    declineIntent.putExtra(EXTRA_MESSAGE_ID, message.id);
    PendingIntent decline = PendingIntent.getBroadcast(context, 0, declineIntent,
      PendingIntent.FLAG_UPDATE_CURRENT | Intents.mutabilityFlags(false));

    String channelId = null;
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !isBusy) {
      channelId = tdlib.notifications().ensureCallChannel(message.chatId);
      if (channelId == null || !tdlib.notifications().canShowOnCallChannel(channelId)) {
        channelId = U.getIncomingCallsInAppNotificationChannel();
      }
    }
    Notification.Builder builder;
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      builder = new Notification.Builder(context, channelId != null ? channelId : U.getOtherNotificationChannel());
      builder.setTimeoutAfter(leftMs);
    } else {
      builder = new Notification.Builder(context);
    }
    builder
      .setSmallIcon(R.drawable.round_call_24_white)
      .setContentTitle(name)
      .setContentText(text)
      .setContentIntent(screen)
      .setAutoCancel(true)
      .addAction(R.drawable.round_call_end_24_white, Lang.getString(R.string.DeclineCall), decline)
      .addAction(R.drawable.round_call_24_white, Lang.getString(R.string.AnswerCall), answer);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
      builder.setCategory(Notification.CATEGORY_CALL);
    }
    if (!isBusy) {
      builder.setPriority(Notification.PRIORITY_MAX);
      builder.setFullScreenIntent(screen, true);
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), AudioManager.STREAM_RING);
        builder.setVibrate(new long[] {0, 700, 500, 700});
      }
    }
    ringing.add(tag(accountId, message.chatId, message.id));
    try {
      Notification.Builder plain = builder;
      Notification notification = null;
      // Only this style rings at the volume of calls
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isBusy) {
        try {
          Notification.Builder styled = Notification.Builder.recoverBuilder(context, plain.build());
          styled.setActions();
          styled.setStyle(Notification.CallStyle.forIncomingCall(
            new android.app.Person.Builder().setName(name).setImportant(true).build(), decline, answer
          ).setIsVideo(isVideo));
          notification = styled.build();
          notification.flags |= Notification.FLAG_INSISTENT;
          manager.notify(tag(accountId, message.chatId, message.id), NOTIFICATION_ID, notification);
        } catch (RuntimeException e) {
          Log.e(Log.TAG_VOIP, "Unable to show the invitation as a call", e);
          notification = null;
        }
      }
      if (notification == null) {
        notification = plain.build();
        if (!isBusy) {
          notification.flags |= Notification.FLAG_INSISTENT;
        }
        manager.notify(tag(accountId, message.chatId, message.id), NOTIFICATION_ID, notification);
      }
    } catch (RuntimeException e) {
      Log.e(Log.TAG_VOIP, "Unable to show the invitation", e);
      return;
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
      UI.post(() -> cancel(accountId, message.chatId, message.id), leftMs);
    }
  }
}
