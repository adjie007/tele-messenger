package org.thunderdog.challegram.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.service.GroupCallInvitations;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.telegram.TdlibManager;
import org.thunderdog.challegram.tool.UI;

import java.util.concurrent.atomic.AtomicBoolean;

/** Declines an invitation to a group call from its notification */
public class GroupCallDeclineReceiver extends BroadcastReceiver {
  @Override
  public void onReceive (Context context, Intent intent) {
    int accountId = intent.getIntExtra(GroupCallInvitations.EXTRA_ACCOUNT_ID, -1);
    long chatId = intent.getLongExtra(GroupCallInvitations.EXTRA_CHAT_ID, 0);
    long messageId = intent.getLongExtra(GroupCallInvitations.EXTRA_MESSAGE_ID, 0);
    if (accountId < 0 || messageId == 0) {
      return;
    }
    GroupCallInvitations.cancel(accountId, chatId, messageId);
    Tdlib tdlib = TdlibManager.instanceForAccountId(accountId).account(accountId).tdlib();
    PendingResult result = goAsync();
    AtomicBoolean isFinished = new AtomicBoolean();
    Runnable finish = () -> {
      if (isFinished.compareAndSet(false, true)) {
        result.finish();
      }
    };
    // The process may have just been started by the tap
    tdlib.awaitInitialization(() ->
      tdlib.send(new TdApi.DeclineGroupCallInvitation(chatId, messageId), (ok, error) -> finish.run()));
    // Without network it stays queued, and holding the broadcast longer gets the app killed
    UI.post(finish, 8000);
  }
}
