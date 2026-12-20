package org.thunderdog.challegram.vault;

import android.content.Context;
import android.util.SparseIntArray;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;

import org.thunderdog.challegram.R;
import org.thunderdog.challegram.component.base.SettingView;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.navigation.SettingsWrapBuilder;
import org.thunderdog.challegram.navigation.ViewController;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.ui.ListItem;
import org.thunderdog.challegram.ui.RecyclerViewController;
import org.thunderdog.challegram.ui.SettingsAdapter;
import org.thunderdog.challegram.v.CustomRecyclerView;

import java.util.ArrayList;
import java.util.List;

public class HiddenChatsSettingsController extends RecyclerViewController<Void>
  implements View.OnClickListener, ViewController.SettingsIntDelegate, VaultManager.VaultListener {

  private final VaultManager vault;
  private SettingsAdapter adapter;

  public HiddenChatsSettingsController (@NonNull Context context, Tdlib tdlib) {
    super(context, tdlib);
    this.vault = tdlib.vault();
    this.vault.addListener(this);
  }

  @Override
  public int getId () {
    return R.id.controller_hiddenChatsSettings;
  }

  @Override
  public CharSequence getName () {
    return Lang.getString(R.string.VaultTitle);
  }

  @Override
  protected void onCreateView (Context context, CustomRecyclerView recyclerView) {
    adapter = new SettingsAdapter(this) {
      @Override
      protected void setValuedSetting (ListItem item, SettingView view, boolean isUpdate) {
        int itemId = item.getId();
        if (itemId == R.id.btn_vaultEnabled) {
          view.getToggler().setRadioEnabled(vault.isVaultEnabled(), isUpdate);
        } else if (itemId == R.id.btn_vaultBiometric) {
          view.getToggler().setRadioEnabled(vault.settings().isBiometricEnabled() && vault.isVaultEnabled(), isUpdate);
        } else if (itemId == R.id.btn_vaultUnlockLongTitle) {
          view.getToggler().setRadioEnabled(vault.settings().isUnlockLongTitleEnabled(), isUpdate);
        } else if (itemId == R.id.btn_vaultUnlockSearchPin) {
          view.getToggler().setRadioEnabled(vault.settings().isUnlockSearchPinEnabled(), isUpdate);
        } else if (itemId == R.id.btn_vaultHideAllTab) {
          view.getToggler().setRadioEnabled(vault.settings().isHideAllTabEnabled(), isUpdate);
        } else if (itemId == R.id.btn_vaultScreenshotProtect) {
          view.getToggler().setRadioEnabled(vault.settings().isScreenshotProtectEnabled(), isUpdate);
        } else if (itemId == R.id.btn_vaultAutoLock) {
          view.setData(getAutoLockName(vault.settings().getAutoLockMs()));
        } else if (itemId == R.id.btn_vaultNotifyMode) {
          view.setData(getNotifyModeName(vault.settings().getNotifyMode()));
        }
      }
    };
    recyclerView.setAdapter(adapter);
    buildCells();
  }

  private void buildCells () {
    if (adapter == null) {
      return;
    }
    final List<ListItem> items = new ArrayList<>();
    items.add(new ListItem(ListItem.TYPE_EMPTY_OFFSET_SMALL));
    items.add(new ListItem(ListItem.TYPE_SHADOW_TOP));
    if (vault.isVaultEnabled()) {
      items.add(new ListItem(ListItem.TYPE_VALUED_SETTING_COMPACT, R.id.btn_vaultOpenVault, R.drawable.baseline_visibility_24, R.string.VaultOpen));
      items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    }
    items.add(new ListItem(ListItem.TYPE_RADIO_SETTING, R.id.btn_vaultEnabled, 0, R.string.VaultEnable));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_VALUED_SETTING_COMPACT, R.id.btn_vaultChangePin, R.drawable.baseline_lock_24, R.string.VaultChangePin));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_RADIO_SETTING, R.id.btn_vaultBiometric, 0, R.string.VaultBiometric));
    items.add(new ListItem(ListItem.TYPE_SHADOW_BOTTOM));
    items.add(new ListItem(ListItem.TYPE_EMPTY_OFFSET_SMALL));

    items.add(new ListItem(ListItem.TYPE_HEADER, 0, 0, R.string.VaultUnlockOptions));
    items.add(new ListItem(ListItem.TYPE_SHADOW_TOP));
    items.add(new ListItem(ListItem.TYPE_RADIO_SETTING, R.id.btn_vaultUnlockLongTitle, 0, R.string.VaultUnlockLongTitle));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_RADIO_SETTING, R.id.btn_vaultUnlockSearchPin, 0, R.string.VaultUnlockSearchPin));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_VALUED_SETTING_COMPACT, R.id.btn_vaultAutoLock, 0, R.string.VaultAutoLock));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_VALUED_SETTING_COMPACT, R.id.btn_vaultNotifyMode, 0, R.string.VaultNotifyMode));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_RADIO_SETTING, R.id.btn_vaultHideAllTab, 0, R.string.VaultHideAllTab));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_RADIO_SETTING, R.id.btn_vaultScreenshotProtect, 0, R.string.VaultScreenshotProtect));
    items.add(new ListItem(ListItem.TYPE_SHADOW_BOTTOM));
    items.add(new ListItem(ListItem.TYPE_EMPTY_OFFSET_SMALL));

    items.add(new ListItem(ListItem.TYPE_SETTING, R.id.btn_vaultReset, R.drawable.baseline_delete_forever_24, R.string.VaultReset));

    adapter.setItems(items, false);
  }

  private void refresh () {
    runOnUiThreadOptional(() -> {
      if (!isDestroyed()) {
        buildCells();
      }
    });
  }

  @Override
  public void onFocus () {
    super.onFocus();
    refresh();
  }

  private CharSequence getAutoLockName (int ms) {
    switch (ms) {
      case VaultSettings.AUTO_LOCK_INSTANT_MS:
        return Lang.getString(R.string.VaultAutoLockInstant);
      case VaultSettings.AUTO_LOCK_1MIN_MS:
        return Lang.getString(R.string.VaultAutoLock1Min);
      case VaultSettings.AUTO_LOCK_5MIN_MS:
        return Lang.getString(R.string.VaultAutoLock5Min);
      case VaultSettings.AUTO_LOCK_15MIN_MS:
        return Lang.getString(R.string.VaultAutoLock15Min);
      default:
        return Lang.getString(R.string.VaultAutoLock1Min);
    }
  }

  private CharSequence getNotifyModeName (int mode) {
    switch (mode) {
      case VaultSettings.NOTIFY_DISGUISED:
        return Lang.getString(R.string.VaultNotifyDisguised);
      case VaultSettings.NOTIFY_NORMAL:
        return Lang.getString(R.string.VaultNotifyNormal);
      case VaultSettings.NOTIFY_SILENT:
      default:
        return Lang.getString(R.string.VaultNotifySilent);
    }
  }

  @Override
  public void onClick (View v) {
    final int id = v.getId();
    if (id == R.id.btn_vaultOpenVault) {
      VaultUi.openVault(this, tdlib, () -> navigateTo(new HiddenChatsController(context, tdlib)));
    } else if (id == R.id.btn_vaultEnabled) {
      if (vault.isVaultEnabled()) {
        showOptions(Lang.getString(R.string.VaultResetConfirm),
          new int[] { R.id.btn_vaultReset, R.id.btn_cancel },
          new String[] { Lang.getString(R.string.VaultReset), Lang.getString(R.string.Cancel) },
          new int[] { OptionColor.RED, OptionColor.NORMAL },
          new int[] { R.drawable.baseline_delete_forever_24, R.drawable.baseline_cancel_24 },
          (itemView, resultId) -> {
            if (resultId == R.id.btn_vaultReset) {
              VaultUi.resetVault(this, tdlib, this::refresh);
            } else {
              adapter.updateValuedSettingById(R.id.btn_vaultEnabled);
            }
            return true;
          });
        adapter.updateValuedSettingById(R.id.btn_vaultEnabled);
      } else {
        VaultUi.requestCreatePinIfNeeded(this, tdlib, this::refresh);
        adapter.updateValuedSettingById(R.id.btn_vaultEnabled);
      }
    } else if (id == R.id.btn_vaultChangePin) {
      if (!vault.isVaultEnabled()) {
        UI.showToast(Lang.getString(R.string.VaultEnableFirst), Toast.LENGTH_SHORT);
      } else {
        VaultUi.changePin(this, tdlib, this::refresh);
      }
    } else if (id == R.id.btn_vaultBiometric) {
      if (!vault.isVaultEnabled()) {
        UI.showToast(Lang.getString(R.string.VaultEnableFirst), Toast.LENGTH_SHORT);
        adapter.updateValuedSettingById(id);
      } else if (vault.settings().isBiometricEnabled()) {
        vault.setBiometricEnabled(false);
        refresh();
      } else {
        VaultUi.enrollBiometric(this, tdlib, this::refresh);
      }
    } else if (id == R.id.btn_vaultUnlockLongTitle) {
      vault.setUnlockLongTitleEnabled(!vault.settings().isUnlockLongTitleEnabled());
      adapter.updateValuedSettingById(id);
    } else if (id == R.id.btn_vaultUnlockSearchPin) {
      vault.setUnlockSearchPinEnabled(!vault.settings().isUnlockSearchPinEnabled());
      adapter.updateValuedSettingById(id);
    } else if (id == R.id.btn_vaultAutoLock) {
      int current = vault.settings().getAutoLockMs();
      showSettings(new SettingsWrapBuilder(id).setRawItems(new ListItem[] {
        new ListItem(ListItem.TYPE_RADIO_OPTION, R.id.btn_vaultAutoLockInstant, 0, Lang.getString(R.string.VaultAutoLockInstant), id, current == VaultSettings.AUTO_LOCK_INSTANT_MS),
        new ListItem(ListItem.TYPE_RADIO_OPTION, R.id.btn_vaultAutoLock1Min, 0, Lang.getString(R.string.VaultAutoLock1Min), id, current == VaultSettings.AUTO_LOCK_1MIN_MS),
        new ListItem(ListItem.TYPE_RADIO_OPTION, R.id.btn_vaultAutoLock5Min, 0, Lang.getString(R.string.VaultAutoLock5Min), id, current == VaultSettings.AUTO_LOCK_5MIN_MS),
        new ListItem(ListItem.TYPE_RADIO_OPTION, R.id.btn_vaultAutoLock15Min, 0, Lang.getString(R.string.VaultAutoLock15Min), id, current == VaultSettings.AUTO_LOCK_15MIN_MS)
      }).setIntDelegate(this).setAllowResize(false));
    } else if (id == R.id.btn_vaultNotifyMode) {
      int current = vault.settings().getNotifyMode();
      showSettings(new SettingsWrapBuilder(id).setRawItems(new ListItem[] {
        new ListItem(ListItem.TYPE_RADIO_OPTION, R.id.btn_vaultNotifySilent, 0, Lang.getString(R.string.VaultNotifySilent), id, current == VaultSettings.NOTIFY_SILENT),
        new ListItem(ListItem.TYPE_RADIO_OPTION, R.id.btn_vaultNotifyDisguised, 0, Lang.getString(R.string.VaultNotifyDisguised), id, current == VaultSettings.NOTIFY_DISGUISED),
        new ListItem(ListItem.TYPE_RADIO_OPTION, R.id.btn_vaultNotifyNormal, 0, Lang.getString(R.string.VaultNotifyNormal), id, current == VaultSettings.NOTIFY_NORMAL)
      }).setIntDelegate(this).setAllowResize(false));
    } else if (id == R.id.btn_vaultHideAllTab) {
      boolean enabled = vault.settings().isHideAllTabEnabled();
      if (enabled) {
        if (vault.isVaultEnabled()) {
          VaultUi.openVault(this, tdlib, () -> {
            vault.setHideAllTabEnabled(false);
            refresh();
          });
        } else {
          vault.setHideAllTabEnabled(false);
          refresh();
        }
      } else {
        vault.setHideAllTabEnabled(true);
        refresh();
      }
    } else if (id == R.id.btn_vaultScreenshotProtect) {
      vault.setScreenshotProtectEnabled(!vault.settings().isScreenshotProtectEnabled());
      context().checkDisallowScreenshots();
      adapter.updateValuedSettingById(id);
    } else if (id == R.id.btn_vaultReset) {
      showOptions(Lang.getString(R.string.VaultResetConfirm),
        new int[] { R.id.btn_vaultReset, R.id.btn_cancel },
        new String[] { Lang.getString(R.string.VaultReset), Lang.getString(R.string.Cancel) },
        new int[] { OptionColor.RED, OptionColor.NORMAL },
        new int[] { R.drawable.baseline_delete_forever_24, R.drawable.baseline_cancel_24 },
        (itemView, resultId) -> {
          if (resultId == R.id.btn_vaultReset) {
            VaultUi.resetVault(this, tdlib, this::refresh);
          }
          return true;
        });
    }
  }

  @Override
  public void onApplySettings (@IdRes int id, SparseIntArray result) {
    if (result.size() != 1) {
      return;
    }
    int resultId = result.valueAt(0);
    if (id == R.id.btn_vaultAutoLock) {
      int ms;
      if (resultId == R.id.btn_vaultAutoLockInstant) {
        ms = VaultSettings.AUTO_LOCK_INSTANT_MS;
      } else if (resultId == R.id.btn_vaultAutoLock5Min) {
        ms = VaultSettings.AUTO_LOCK_5MIN_MS;
      } else if (resultId == R.id.btn_vaultAutoLock15Min) {
        ms = VaultSettings.AUTO_LOCK_15MIN_MS;
      } else {
        ms = VaultSettings.AUTO_LOCK_1MIN_MS;
      }
      vault.setAutoLockMs(ms);
      adapter.updateValuedSettingById(R.id.btn_vaultAutoLock);
    } else if (id == R.id.btn_vaultNotifyMode) {
      int mode;
      if (resultId == R.id.btn_vaultNotifyDisguised) {
        mode = VaultSettings.NOTIFY_DISGUISED;
      } else if (resultId == R.id.btn_vaultNotifyNormal) {
        mode = VaultSettings.NOTIFY_NORMAL;
      } else {
        mode = VaultSettings.NOTIFY_SILENT;
      }
      vault.setNotifyMode(mode);
      adapter.updateValuedSettingById(R.id.btn_vaultNotifyMode);
    }
  }

  @Override
  public void onVaultStateChanged () {
    refresh();
  }

  @Override
  public void onVaultSettingsChanged () {
    refresh();
  }

  @Override
  public void onHiddenChatsChanged (long chatId, boolean hidden) { }

  @Override
  public void destroy () {
    vault.removeListener(this);
    super.destroy();
  }
}
