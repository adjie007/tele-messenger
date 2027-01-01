package org.thunderdog.challegram;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.data.TD;
import org.thunderdog.challegram.service.GroupCallService;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.tool.Screen;
import org.thunderdog.challegram.tool.UI;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Chooses whom to add to a call. Always dark, as the screens of calls it is shown over */
public class AddPeopleDialog {
  public interface Callback {
    void onPicked (long[] userIds);
    void onInviteLink ();
  }

  private static final int COLOR_BACKGROUND = 0xff181818;
  private static final int COLOR_CARD = 0xff232323;
  private static final int COLOR_FIELD = 0xff2b2b2b;
  private static final int COLOR_TEXT = 0xffffffff;
  private static final int COLOR_SUBTITLE = 0xff8a8a8a;
  private static final int COLOR_ACCENT = 0xff8774e1;
  private static final int COLOR_LINK = 0xfff5a623;
  private static final int[] AVATAR_COLORS = {
    0xffe17076, 0xff7bc862, 0xffe5ca77, 0xff65aadd, 0xffa695e7, 0xffee7aae, 0xff6ec9cb
  };

  private final Context context;
  private final Tdlib tdlib;
  private final List<GroupCallService.Invitee> all;
  private final List<GroupCallService.Invitee> shown = new ArrayList<>();
  private final Set<Long> selected = new LinkedHashSet<>();
  private final Map<Long, Drawable> avatars = new HashMap<>();
  private final Set<Long> requestedAvatars = new HashSet<>();
  private final Callback callback;
  private final Dialog dialog;
  private TextView button;
  private boolean isSearching;

  public static void show (Context context, Tdlib tdlib, List<GroupCallService.Invitee> invitees, String buttonText, Callback callback) {
    new AddPeopleDialog(context, tdlib, invitees, callback).show(buttonText);
  }

  private AddPeopleDialog (Context context, Tdlib tdlib, List<GroupCallService.Invitee> invitees, Callback callback) {
    this.context = context;
    this.tdlib = tdlib;
    this.all = new ArrayList<>(invitees);
    this.callback = callback;
    this.dialog = new Dialog(context, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
    // Who was online last comes first
    Collections.sort(all, (a, b) -> {
      TdApi.User left = tdlib.cache().user(a.userId);
      TdApi.User right = tdlib.cache().user(b.userId);
      return left != null && right != null ? tdlib.userComparator().compare(left, right) : a.name.compareToIgnoreCase(b.name);
    });
    shown.addAll(all);
  }

  private final BaseAdapter adapter = new BaseAdapter() {
    @Override
    public int getCount () {
      return shown.size() + (isSearching ? 0 : 1);
    }

    @Override
    public Object getItem (int position) {
      return null;
    }

    @Override
    public long getItemId (int position) {
      return position;
    }

    @Override
    public View getView (int position, View convertView, ViewGroup parent) {
      Row row = convertView instanceof Row ? (Row) convertView : new Row(context);
      if (!isSearching && position == 0) {
        row.bindLink();
      } else {
        row.bind(shown.get(position - (isSearching ? 0 : 1)));
      }
      return row;
    }
  };

  private void show (String buttonText) {
    LinearLayout layout = new LinearLayout(context);
    layout.setOrientation(LinearLayout.VERTICAL);
    layout.setBackground(rounded(COLOR_BACKGROUND, 18f));
    int padding = Screen.dp(12f);
    layout.setPadding(padding, Screen.dp(6f), padding, padding);

    LinearLayout header = new LinearLayout(context);
    header.setGravity(Gravity.CENTER_VERTICAL);
    ImageView close = new ImageView(context);
    close.setImageResource(R.drawable.baseline_close_24);
    close.setColorFilter(COLOR_TEXT);
    close.setScaleType(ImageView.ScaleType.CENTER);
    close.setContentDescription(Lang.getString(R.string.Cancel));
    close.setOnClickListener(v -> dialog.dismiss());
    header.addView(close, new LinearLayout.LayoutParams(Screen.dp(44f), Screen.dp(52f)));
    TextView title = text(20f, COLOR_TEXT);
    title.setText(Lang.getString(R.string.AddPeople));
    title.setPadding(Screen.dp(12f), 0, 0, 0);
    header.addView(title);
    layout.addView(header);

    EditText search = new EditText(context);
    search.setHint(Lang.getString(R.string.Search));
    search.setHintTextColor(COLOR_SUBTITLE);
    search.setTextColor(COLOR_TEXT);
    search.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f);
    search.setSingleLine(true);
    search.setBackground(rounded(COLOR_FIELD, 24f));
    search.setPadding(Screen.dp(16f), 0, Screen.dp(16f), 0);
    search.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.baseline_search_24, 0, 0, 0);
    search.setCompoundDrawablePadding(Screen.dp(12f));
    for (Drawable drawable : search.getCompoundDrawablesRelative()) {
      if (drawable != null) {
        drawable.mutate().setTint(COLOR_SUBTITLE);
      }
    }
    search.addTextChangedListener(new TextWatcher() {
      @Override
      public void beforeTextChanged (CharSequence s, int start, int count, int after) { }

      @Override
      public void onTextChanged (CharSequence s, int start, int before, int count) { }

      @Override
      public void afterTextChanged (Editable s) {
        filter(s.toString().trim());
      }
    });
    LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Screen.dp(48f));
    searchParams.bottomMargin = padding;
    layout.addView(search, searchParams);

    ListView list = new ListView(context);
    list.setBackground(rounded(COLOR_CARD, 14f));
    list.setClipToOutline(true);
    list.setDivider(null);
    list.setAdapter(adapter);
    list.setOnItemClickListener((parent, view, position, id) -> {
      if (!isSearching && position == 0) {
        dialog.dismiss();
        callback.onInviteLink();
        return;
      }
      long userId = shown.get(position - (isSearching ? 0 : 1)).userId;
      if (!selected.remove(userId)) {
        selected.add(userId);
      }
      adapter.notifyDataSetChanged();
      updateButton();
    });
    layout.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

    button = text(16f, COLOR_TEXT);
    button.setText(Lang.uppercase(buttonText));
    button.setGravity(Gravity.CENTER);
    button.setBackground(rounded(COLOR_ACCENT, 24f));
    button.setOnClickListener(v -> {
      long[] userIds = new long[selected.size()];
      int i = 0;
      for (long userId : selected) {
        userIds[i++] = userId;
      }
      dialog.dismiss();
      callback.onPicked(userIds);
    });
    LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Screen.dp(48f));
    buttonParams.topMargin = padding;
    layout.addView(button, buttonParams);
    updateButton();

    dialog.setContentView(layout);
    dialog.show();
    Window window = dialog.getWindow();
    if (window != null) {
      window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      window.setGravity(Gravity.BOTTOM);
      window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
      window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (int) (context.getResources().getDisplayMetrics().heightPixels * .88f));
    }
  }

  private void updateButton () {
    button.setEnabled(!selected.isEmpty());
    button.setAlpha(selected.isEmpty() ? .5f : 1f);
  }

  private void filter (String query) {
    isSearching = !query.isEmpty();
    shown.clear();
    String needle = query.toLowerCase();
    for (GroupCallService.Invitee invitee : all) {
      if (invitee.name.toLowerCase().contains(needle)) {
        shown.add(invitee);
      }
    }
    adapter.notifyDataSetChanged();
  }

  private static GradientDrawable rounded (int color, float radius) {
    GradientDrawable drawable = new GradientDrawable();
    drawable.setColor(color);
    drawable.setCornerRadius(Screen.dp(radius));
    return drawable;
  }

  private static GradientDrawable circle (int color) {
    GradientDrawable drawable = new GradientDrawable();
    drawable.setShape(GradientDrawable.OVAL);
    drawable.setColor(color);
    return drawable;
  }

  private TextView text (float size, int color) {
    TextView view = new TextView(context);
    view.setTextColor(color);
    view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
    view.setSingleLine(true);
    view.setEllipsize(TextUtils.TruncateAt.END);
    return view;
  }

  /** A contact, or the link of the call */
  private class Row extends LinearLayout {
    private final TextView letters, name, subtitle, check;
    private final ImageView avatar;
    private long userId;

    Row (Context context) {
      super(context);
      setGravity(Gravity.CENTER_VERTICAL);
      setPadding(Screen.dp(16f), Screen.dp(7f), Screen.dp(16f), Screen.dp(7f));

      FrameLayout picture = new FrameLayout(context);
      letters = text(15f, COLOR_TEXT);
      letters.setGravity(Gravity.CENTER);
      picture.addView(letters, new FrameLayout.LayoutParams(Screen.dp(42f), Screen.dp(42f)));
      avatar = new ImageView(context);
      picture.addView(avatar, new FrameLayout.LayoutParams(Screen.dp(42f), Screen.dp(42f)));
      addView(picture);

      LinearLayout texts = new LinearLayout(context);
      texts.setOrientation(VERTICAL);
      texts.setPadding(Screen.dp(16f), 0, Screen.dp(12f), 0);
      name = text(16f, COLOR_TEXT);
      subtitle = text(13f, COLOR_SUBTITLE);
      texts.addView(name);
      texts.addView(subtitle);
      addView(texts, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

      check = text(13f, COLOR_TEXT);
      check.setGravity(Gravity.CENTER);
      addView(check, new LayoutParams(Screen.dp(22f), Screen.dp(22f)));
    }

    void bindLink () {
      userId = 0;
      letters.setText("");
      GradientDrawable background = rounded(COLOR_LINK, 12f);
      letters.setBackground(background);
      avatar.setImageResource(R.drawable.baseline_link_24);
      avatar.setScaleType(ImageView.ScaleType.CENTER);
      avatar.setColorFilter(COLOR_TEXT);
      name.setText(Lang.getString(R.string.InviteViaLink));
      subtitle.setVisibility(GONE);
      check.setVisibility(INVISIBLE);
    }

    void bind (GroupCallService.Invitee invitee) {
      userId = invitee.userId;
      TdApi.User user = tdlib.cache().user(userId);
      name.setText(invitee.name);
      subtitle.setVisibility(VISIBLE);
      subtitle.setText(tdlib.status().getPrivateChatSubtitle(userId, user, false));
      avatar.clearColorFilter();
      avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
      Drawable picture = avatars.get(userId);
      avatar.setImageDrawable(picture);
      letters.setBackground(circle(AVATAR_COLORS[(int) (Math.abs(userId) % AVATAR_COLORS.length)]));
      letters.setText(user != null ? TD.getLetters(user).text : "");
      if (picture == null && user != null && user.profilePhoto != null) {
        loadAvatar(userId, user.profilePhoto.small);
      }

      boolean isSelected = selected.contains(userId);
      GradientDrawable mark = circle(isSelected ? COLOR_ACCENT : Color.TRANSPARENT);
      mark.setStroke(Screen.dp(2f), isSelected ? COLOR_ACCENT : COLOR_SUBTITLE);
      check.setBackground(mark);
      check.setText(isSelected ? "✓" : "");
      check.setVisibility(VISIBLE);
    }
  }

  private void loadAvatar (long userId, TdApi.File file) {
    if (!requestedAvatars.add(userId)) {
      return;
    }
    tdlib.send(new TdApi.DownloadFile(file.id, 1, 0, 0, true), (downloaded, error) -> {
      if (downloaded == null || !downloaded.local.isDownloadingCompleted) {
        return;
      }
      Bitmap bitmap = BitmapFactory.decodeFile(downloaded.local.path);
      if (bitmap == null) {
        return;
      }
      UI.post(() -> {
        RoundedBitmapDrawable drawable = RoundedBitmapDrawableFactory.create(context.getResources(), bitmap);
        drawable.setCircular(true);
        avatars.put(userId, drawable);
        adapter.notifyDataSetChanged();
      });
    });
  }
}
