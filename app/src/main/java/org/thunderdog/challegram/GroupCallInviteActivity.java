package org.thunderdog.challegram;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.service.GroupCallInvitations;
import org.thunderdog.challegram.service.TGCallService;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.telegram.TdlibManager;
import org.thunderdog.challegram.tool.Screen;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.unsorted.Passcode;

/** An incoming invitation to a group call, also over the lock screen */
public class GroupCallInviteActivity extends Activity implements GroupCallInvitations.Listener {
  private int accountId;
  private long chatId, messageId;
  private TextView nameView, textView;
  // The ringing notification times out by itself, without telling anyone
  private final Runnable timeout = this::finish;

  @Override
  protected void onCreate (Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
      setShowWhenLocked(true);
      setTurnScreenOn(true);
    } else {
      getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
    }

    LinearLayout layout = new LinearLayout(this);
    layout.setOrientation(LinearLayout.VERTICAL);
    layout.setGravity(Gravity.CENTER);
    layout.setBackgroundColor(0xff17212b);
    nameView = text(26f);
    textView = text(16f);
    Button answerButton = new Button(this);
    answerButton.setText(Lang.getString(R.string.AnswerCall));
    answerButton.setOnClickListener(v -> answer());
    Button declineButton = new Button(this);
    declineButton.setText(Lang.getString(R.string.DeclineCall));
    declineButton.setOnClickListener(v -> decline());

    int width = ViewGroup.LayoutParams.MATCH_PARENT;
    int height = ViewGroup.LayoutParams.WRAP_CONTENT;
    layout.addView(nameView, new LinearLayout.LayoutParams(width, height));
    layout.addView(textView, new LinearLayout.LayoutParams(width, height));
    layout.addView(answerButton, new LinearLayout.LayoutParams(width, height));
    layout.addView(declineButton, new LinearLayout.LayoutParams(width, height));
    setContentView(layout);

    GroupCallInvitations.setListener(this);
    handle(getIntent());
  }

  @Override
  protected void onNewIntent (Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    handle(intent);
  }

  @Override
  protected void onDestroy () {
    GroupCallInvitations.removeListener(this);
    nameView.removeCallbacks(timeout);
    super.onDestroy();
  }

  @Override
  public void onInvitationGone (String tag) {
    if (tag.equals(GroupCallInvitations.tag(accountId, chatId, messageId))) {
      finish();
    }
  }

  private TextView text (float size) {
    TextView view = new TextView(this);
    view.setTextColor(Color.WHITE);
    view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
    view.setGravity(Gravity.CENTER_HORIZONTAL);
    int padding = Screen.dp(16f);
    view.setPadding(padding, padding, padding, padding);
    return view;
  }

  private void handle (Intent intent) {
    accountId = intent.getIntExtra(GroupCallInvitations.EXTRA_ACCOUNT_ID, -1);
    chatId = intent.getLongExtra(GroupCallInvitations.EXTRA_CHAT_ID, 0);
    messageId = intent.getLongExtra(GroupCallInvitations.EXTRA_MESSAGE_ID, 0);
    if (accountId < 0 || messageId == 0) {
      finish();
      return;
    }
    if (intent.getBooleanExtra(GroupCallInvitations.EXTRA_ANSWER, false)) {
      answer();
      return;
    }
    nameView.removeCallbacks(timeout);
    nameView.postDelayed(timeout, GroupCallInvitations.RING_MS);
    nameView.setText(Lang.getString(R.string.GroupCall));
    textView.setText(Lang.getString(R.string.GroupCallIncoming));
    Tdlib tdlib = TdlibManager.instanceForAccountId(accountId).account(accountId).tdlib();
    final long requestedMessageId = messageId;
    final long requestedChatId = chatId;
    tdlib.awaitInitialization(() -> tdlib.send(new TdApi.GetMessage(requestedChatId, requestedMessageId), (message, error) -> UI.post(() -> {
      if (requestedMessageId != messageId || message == null ||
        message.content.getConstructor() != TdApi.MessageGroupCall.CONSTRUCTOR) {
        return;
      }
      TdApi.MessageGroupCall call = (TdApi.MessageGroupCall) message.content;
      if (call.isActive || call.wasMissed || call.duration > 0) {
        finish();
        return;
      }
      if (message.senderId.getConstructor() == TdApi.MessageSenderUser.CONSTRUCTOR &&
        !Passcode.instance().isLockedForIncomingCalls()) {
        nameView.setText(tdlib.cache().userName(((TdApi.MessageSenderUser) message.senderId).userId));
      }
      textView.setText(Lang.getString(call.isVideo ? R.string.GroupCallIncomingVideo : R.string.GroupCallIncoming));
    })));
  }

  private void answer () {
    if (TGCallService.currentInstance() != null) {
      Toast.makeText(this, Lang.getString(R.string.GroupCallEndCurrentFirst), Toast.LENGTH_LONG).show();
      finish();
      return;
    }
    if (Passcode.instance().isLockedForIncomingCalls()) {
      // The notification stays, to answer once unlocked
      Toast.makeText(this, Lang.getString(R.string.GroupCallUnlockFirst), Toast.LENGTH_LONG).show();
      Intent app = getPackageManager().getLaunchIntentForPackage(getPackageName());
      if (app != null) {
        startActivity(app);
      }
      finish();
      return;
    }
    KeyguardManager keyguard = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
    boolean isLocked = keyguard != null && keyguard.isKeyguardLocked();
    GroupCallInvitations.cancel(accountId, chatId, messageId);
    Intent intent = new Intent(this, GroupCallActivity.class);
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    intent.putExtra(GroupCallActivity.EXTRA_ACCOUNT_ID, accountId);
    intent.putExtra(GroupCallActivity.EXTRA_MESSAGE_CHAT_ID, chatId);
    intent.putExtra(GroupCallActivity.EXTRA_MESSAGE_ID, messageId);
    intent.putExtra(GroupCallActivity.EXTRA_OVER_LOCK_SCREEN, isLocked);
    startActivity(intent);
    finish();
  }

  private void decline () {
    GroupCallInvitations.cancel(accountId, chatId, messageId);
    Tdlib tdlib = TdlibManager.instanceForAccountId(accountId).account(accountId).tdlib();
    final long declinedChatId = chatId, declinedMessageId = messageId;
    tdlib.awaitInitialization(() ->
      tdlib.send(new TdApi.DeclineGroupCallInvitation(declinedChatId, declinedMessageId), (ok, error) -> { }));
    finish();
  }
}
