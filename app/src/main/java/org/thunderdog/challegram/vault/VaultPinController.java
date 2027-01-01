package org.thunderdog.challegram.vault;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.thunderdog.challegram.R;
import org.thunderdog.challegram.component.passcode.PinInputLayout;
import org.thunderdog.challegram.core.Background;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.navigation.HeaderView;
import org.thunderdog.challegram.navigation.Menu;
import org.thunderdog.challegram.navigation.ViewController;
import org.thunderdog.challegram.support.ViewSupport;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.theme.ColorId;
import org.thunderdog.challegram.theme.Theme;
import org.thunderdog.challegram.tool.Screen;
import org.thunderdog.challegram.tool.UI;

import me.vkryl.android.widget.FrameLayoutFix;

public class VaultPinController extends ViewController<VaultPinController.Args> implements Menu, PinInputLayout.Callback {
  public static final int MODE_CREATE = 0;
  public static final int MODE_UNLOCK = 1;
  public static final int MODE_CHANGE = 2;

  public interface Callback {
    void onVaultPinFinished (boolean success);
  }

  public static class Args {
    final int mode;
    final @Nullable Callback callback;

    public Args (int mode, @Nullable Callback callback) {
      this.mode = mode;
      this.callback = callback;
    }
  }

  private static final int STATE_FIRST = 0;
  private static final int STATE_CONFIRM = 1;
  private static final int STATE_OLD = 2;
  private static final int STATE_NEW = 3;
  private static final int STATE_CONFIRM_NEW = 4;

  private final VaultManager vault;
  private int mode = MODE_UNLOCK;
  private int state = STATE_OLD;
  private @Nullable Callback callback;

  private FrameLayoutFix contentView;
  private TextView hintView;
  private PinDotsView dotsView;
  private PinInputLayout pinLayout;

  private final StringBuilder pin = new StringBuilder();
  private @Nullable String firstPin;
  private boolean busy;

  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable lockoutTicker = new Runnable() {
    @Override
    public void run () {
      if (isDestroyed()) {
        return;
      }
      if (vault.isLockedOut()) {
        showLockoutHint();
        handler.postDelayed(this, 1000L);
      } else {
        updateHint();
      }
    }
  };

  public VaultPinController (@NonNull Context context, Tdlib tdlib) {
    super(context, tdlib);
    this.vault = tdlib.vault();
  }

  public VaultPinController setCallback (@Nullable Callback callback) {
    this.callback = callback;
    return this;
  }

  @Override
  public void setArguments (Args args) {
    super.setArguments(args);
    if (args != null) {
      this.mode = args.mode;
      this.callback = args.callback;
    }
    switch (mode) {
      case MODE_CREATE:
        state = STATE_FIRST;
        break;
      case MODE_CHANGE:
        state = STATE_OLD;
        break;
      case MODE_UNLOCK:
      default:
        state = STATE_FIRST;
        break;
    }
    if (hintView != null) {
      updateHint();
    }
  }

  @Override
  public int getId () {
    return R.id.controller_vaultPin;
  }

  @Override
  public CharSequence getName () {
    switch (mode) {
      case MODE_CREATE:
        return Lang.getString(state == STATE_CONFIRM ? R.string.VaultPinConfirm : R.string.VaultPinCreate);
      case MODE_CHANGE:
        if (state == STATE_NEW) {
          return Lang.getString(R.string.VaultPinEnterNew);
        }
        if (state == STATE_CONFIRM_NEW) {
          return Lang.getString(R.string.VaultPinConfirmNew);
        }
        return Lang.getString(R.string.VaultPinEnterOld);
      case MODE_UNLOCK:
      default:
        return Lang.getString(R.string.VaultPinEnter);
    }
  }

  @Override
  protected int getHeaderColorId () {
    return ColorId.passcode;
  }

  @Override
  protected int getHeaderIconColorId () {
    return ColorId.passcodeIcon;
  }

  @Override
  protected int getHeaderTextColorId () {
    return ColorId.passcodeText;
  }

  @Override
  protected boolean useDropShadow () {
    return false;
  }

  @Override
  public boolean shouldDisallowScreenshots () {
    return true;
  }

  @Override
  protected int getMenuId () {
    return R.id.menu_done;
  }

  @Override
  public void fillMenuItems (int id, HeaderView header, LinearLayout menu) {
    header.addDoneButton(menu, this);
  }

  @Override
  public void onMenuItemPressed (int id, View view) {
    if (id == R.id.menu_btn_done) {
      submitPin();
    }
  }

  @Override
  protected View onCreateView (Context context) {
    contentView = new FrameLayoutFix(context);
    ViewSupport.setThemedBackground(contentView, ColorId.passcode, this);
    contentView.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

    hintView = new TextView(context);
    hintView.setTextColor(Theme.getColor(ColorId.passcodeText));
    hintView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
    hintView.setGravity(Gravity.CENTER);
    contentView.addView(hintView, FrameLayoutFix.newParams(
      ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
      Gravity.CENTER_HORIZONTAL | Gravity.TOP,
      Screen.dp(24f), Screen.dp(48f), Screen.dp(24f), 0
    ));

    dotsView = new PinDotsView(context);
    contentView.addView(dotsView, FrameLayoutFix.newParams(
      ViewGroup.LayoutParams.MATCH_PARENT, Screen.dp(48f),
      Gravity.CENTER_HORIZONTAL | Gravity.TOP,
      0, Screen.dp(108f), 0, 0
    ));

    pinLayout = new PinInputLayout(context);
    pinLayout.initWithFeedback(true);
    pinLayout.setCallback(this);
    pinLayout.updateHeights();
    FrameLayoutFix.LayoutParams params = FrameLayoutFix.newParams(pinLayout.getLayoutParams());
    params.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
    params.topMargin = Screen.dp(156f);
    pinLayout.setLayoutParams(params);
    contentView.addView(pinLayout);

    updateHint();
    refreshLockout();
    return contentView;
  }

  private void updateTitle () {
    try {
      HeaderView headerView = context().navigation().getHeaderView();
      if (headerView != null) {
        headerView.updateTextTitle(getId(), getName());
      }
    } catch (Throwable ignored) { }
  }

  private void updateHint () {
    if (hintView == null) {
      return;
    }
    updateTitle();
    if (vault.isLockedOut()) {
      showLockoutHint();
      return;
    }
    int res;
    switch (mode) {
      case MODE_CREATE:
        res = state == STATE_CONFIRM ? R.string.VaultPinHintConfirm : R.string.VaultPinHintCreate;
        break;
      case MODE_CHANGE:
        if (state == STATE_NEW) {
          res = R.string.VaultPinHintChangeNew;
        } else if (state == STATE_CONFIRM_NEW) {
          res = R.string.VaultPinHintConfirm;
        } else {
          res = R.string.VaultPinEnterOld;
        }
        break;
      case MODE_UNLOCK:
      default:
        res = R.string.VaultPinForgotHint;
        break;
    }
    hintView.setText(Lang.getString(res));
  }

  private void showLockoutHint () {
    if (hintView == null) {
      return;
    }
    long remainingMs = vault.getLockoutRemainingMs();
    long seconds = Math.max(1L, (remainingMs + 999L) / 1000L);
    hintView.setText(Lang.getString(R.string.VaultPinLockedOut, (int) seconds));
  }

  private void refreshLockout () {
    handler.removeCallbacks(lockoutTicker);
    if (vault.isLockedOut()) {
      lockoutTicker.run();
    } else {
      updateHint();
    }
  }

  private void clearInput () {
    pin.setLength(0);
    if (dotsView != null) {
      dotsView.setCount(0);
    }
  }

  private void clearInputAndFirst () {
    clearInput();
    firstPin = null;
  }

  @Override
  public void onPinRemove () {
    if (busy || pin.length() == 0) {
      return;
    }
    pin.setLength(pin.length() - 1);
    if (dotsView != null) {
      dotsView.setCount(pin.length());
    }
  }

  @Override
  public boolean onPinRemoveAll () {
    if (busy) {
      return false;
    }
    if (pin.length() == 0) {
      return false;
    }
    clearInput();
    return true;
  }

  @Override
  public void onPinAppend (int number) {
    if (busy || number < 0 || number > 9) {
      return;
    }
    if (vault.isLockedOut()) {
      refreshLockout();
      return;
    }
    if (pin.length() >= VaultCrypto.PIN_MAX_LENGTH) {
      return;
    }
    pin.append((char) ('0' + number));
    if (dotsView != null) {
      dotsView.setCount(pin.length());
    }
    if (mode == MODE_UNLOCK) {
      int expectedLength = vault.settings().getPinLength();
      if (expectedLength >= VaultCrypto.PIN_MIN_LENGTH && pin.length() == expectedLength) {
        submitPin();
      }
    }
  }

  private void showToast (int res) {
    UI.showToast(Lang.getString(res), android.widget.Toast.LENGTH_SHORT);
  }

  private void submitPin () {
    if (busy) {
      return;
    }
    if (vault.isLockedOut()) {
      refreshLockout();
      clearInput();
      return;
    }
    if (pin.length() == 0) {
      return;
    }
    if (mode == MODE_UNLOCK) {
      int expectedLength = vault.settings().getPinLength();
      if (!VaultCrypto.isValidPin(pin.toString()) || (expectedLength > 0 && pin.length() != expectedLength)) {
        showToast(R.string.VaultPinInvalid);
        clearInput();
        return;
      }
    } else if (mode == MODE_CHANGE && state == STATE_OLD && !VaultCrypto.isValidPin(pin.toString())) {
      showToast(R.string.VaultPinInvalid);
      clearInput();
      return;
    }
    switch (mode) {
      case MODE_CREATE: {
        if (state == STATE_FIRST) {
          if (!VaultCrypto.isValidPin(pin.toString())) {
            showToast(R.string.VaultPinInvalid);
            clearInput();
            return;
          }
          firstPin = pin.toString();
          clearInput();
          state = STATE_CONFIRM;
          updateHint();
        } else {
          if (!pin.toString().equals(firstPin)) {
            showToast(R.string.VaultPinMismatch);
            clearInputAndFirst();
            state = STATE_FIRST;
            updateHint();
            return;
          }
          final String newPin = firstPin;
          setBusy(true);
          Background.instance().post(() -> {
            final boolean ok = vault.createPin(newPin);
            UI.post(() -> {
              if (isDestroyed()) {
                return;
              }
              setBusy(false);
              if (ok) {
                finishSuccess();
              } else {
                showToast(R.string.VaultPinInvalid);
                clearInputAndFirst();
                state = STATE_FIRST;
                updateHint();
              }
            });
          });
        }
        break;
      }
      case MODE_CHANGE: {
        if (state == STATE_OLD) {
          final String oldPin = pin.toString();
          setBusy(true);
          Background.instance().post(() -> {
            final VaultManager.PinCheck check = vault.verifyPin(oldPin);
            UI.post(() -> {
              if (isDestroyed()) {
                return;
              }
              setBusy(false);
              if (check.status == VaultManager.PIN_OK) {
                clearInputAndFirst();
                state = STATE_NEW;
                updateHint();
              } else {
                handleFailedCheck(check);
              }
            });
          });
        } else if (state == STATE_NEW) {
          if (!VaultCrypto.isValidPin(pin.toString())) {
            showToast(R.string.VaultPinInvalid);
            clearInput();
            return;
          }
          firstPin = pin.toString();
          clearInput();
          state = STATE_CONFIRM_NEW;
          updateHint();
        } else if (state == STATE_CONFIRM_NEW) {
          if (!pin.toString().equals(firstPin)) {
            showToast(R.string.VaultPinMismatch);
            clearInputAndFirst();
            state = STATE_NEW;
            updateHint();
            return;
          }
          final String newPin = firstPin;
          setBusy(true);
          Background.instance().post(() -> {
            final boolean ok = vault.setNewPin(newPin);
            UI.post(() -> {
              if (isDestroyed()) {
                return;
              }
              setBusy(false);
              if (ok) {
                finishSuccess();
              } else {
                showToast(R.string.VaultPinInvalid);
                clearInputAndFirst();
                state = STATE_NEW;
                updateHint();
              }
            });
          });
        }
        break;
      }
      case MODE_UNLOCK:
      default: {
        final String attempt = pin.toString();
        setBusy(true);
        Background.instance().post(() -> {
          final VaultManager.PinCheck check = vault.verifyPin(attempt);
          UI.post(() -> {
            if (isDestroyed()) {
              return;
            }
            setBusy(false);
            if (check.status == VaultManager.PIN_OK) {
              finishSuccess();
            } else {
              handleFailedCheck(check);
            }
          });
        });
        break;
      }
    }
  }

  private void handleFailedCheck (VaultManager.PinCheck check) {
    clearInput();
    if (check.status == VaultManager.PIN_LOCKED || check.lockoutRemainingMs > 0L || vault.isLockedOut()) {
      refreshLockout();
    } else {
      showToast(R.string.VaultPinWrong);
    }
  }

  private void setBusy (boolean busy) {
    this.busy = busy;
    if (pinLayout != null) {
      pinLayout.setAlpha(busy ? 0.5f : 1f);
    }
  }

  private void finishSuccess () {
    final Callback callback = this.callback;
    final ViewController<?> previous = previousStackItem();
    if (callback != null && previous != null) {
      // The callback may open a screen, which navigation ignores while this one is closing.
      // Posted, so that the closing transition has fully finished.
      previous.addOneShotFocusListener(() -> UI.post(() -> callback.onVaultPinFinished(true)));
    }
    navigateBack();
  }

  @Override
  public void destroy () {
    handler.removeCallbacks(lockoutTicker);
    super.destroy();
  }

  private static final class PinDotsView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int radius = Screen.dp(7f);
    private final int space = Screen.dp(22f);
    private int count;

    PinDotsView (Context context) {
      super(context);
      paint.setColor(Theme.getColor(ColorId.passcodeText));
    }

    void setCount (int count) {
      if (this.count != count) {
        this.count = count;
        invalidate();
      }
    }

    @Override
    protected void onDraw (Canvas canvas) {
      super.onDraw(canvas);
      if (count <= 0) {
        return;
      }
      float totalWidth = (count - 1) * space;
      float startX = getWidth() / 2f - totalWidth / 2f;
      float centerY = getHeight() / 2f;
      for (int i = 0; i < count; i++) {
        canvas.drawCircle(startX + i * space, centerY, radius, paint);
      }
    }
  }
}
