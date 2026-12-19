package org.thunderdog.challegram.vault;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;

import org.thunderdog.challegram.R;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.navigation.HeaderView;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.ui.ChatsController;

import tgx.td.ChatPosition;

public class HiddenChatsController extends ChatsController implements VaultManager.VaultListener {
  private final VaultManager vault;

  public HiddenChatsController (@NonNull Context context, Tdlib tdlib) {
    super(context, tdlib);
    this.vault = tdlib.vault();
    setArguments(new ChatsController.Arguments(ChatPosition.CHAT_LIST_MAIN));
    this.vault.addListener(this);
  }

  @Override
  protected boolean isVaultMode () {
    return true;
  }

  @Override
  public int getId () {
    return R.id.controller_hiddenChats;
  }

  @Override
  public CharSequence getName () {
    return Lang.getString(R.string.VaultTitle);
  }

  @Override
  protected int getMenuId () {
    return 0;
  }

  @Override
  public void fillMenuItems (int id, HeaderView header, LinearLayout menu) {
    // Vault list has no search or bulk actions; only the back button.
  }

  @Override
  public boolean shouldDisallowScreenshots () {
    return super.shouldDisallowScreenshots() || vault.settings().isScreenshotProtectEnabled();
  }

  @Override
  public void onFocus () {
    super.onFocus();
    if (!vault.isUnlocked()) {
      runOnUiThreadOptional(this::navigateBack);
    }
  }

  @Override
  public void onVaultStateChanged () {
    runOnUiThreadOptional(() -> {
      if (isDestroyed()) {
        return;
      }
      if (!vault.isUnlocked()) {
        navigateBack();
      }
    });
  }

  @Override
  public void onVaultSettingsChanged () {
    runOnUiThreadOptional(() -> {
      if (!isDestroyed()) {
        context().checkDisallowScreenshots();
      }
    });
  }

  @Override
  public void destroy () {
    vault.removeListener(this);
    super.destroy();
  }
}
