package org.thunderdog.challegram.vault;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;

import org.thunderdog.challegram.R;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.navigation.ViewController;
import org.thunderdog.challegram.support.ViewSupport;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.theme.ColorId;
import org.thunderdog.challegram.theme.Theme;

import me.vkryl.android.widget.FrameLayoutFix;

public class EmptyChatsController extends ViewController<Void> {
  public EmptyChatsController (@NonNull Context context, Tdlib tdlib) {
    super(context, tdlib);
  }

  @Override
  public int getId () {
    return R.id.controller_emptyChats;
  }

  @Override
  public CharSequence getName () {
    return Lang.getString(R.string.Chats);
  }

  @Override
  protected View onCreateView (Context context) {
    FrameLayoutFix contentView = new FrameLayoutFix(context);
    ViewSupport.setThemedBackground(contentView, ColorId.filling, this);
    contentView.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

    TextView emptyView = new TextView(context);
    emptyView.setText(Lang.getString(R.string.VaultChatsEmpty));
    emptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
    emptyView.setTextColor(Theme.getColor(ColorId.textNeutral));
    emptyView.setGravity(Gravity.CENTER);
    contentView.addView(emptyView, FrameLayoutFix.newParams(
      ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER
    ));
    return contentView;
  }
}
