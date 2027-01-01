package org.thunderdog.challegram;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.service.GroupCallService;
import org.thunderdog.challegram.tool.Screen;

import java.util.Arrays;
import java.util.List;

import tgx.flavor.Flavor;

/** Screen of the voice chat of a group. The call itself lives in GroupCallService */
public class GroupCallActivity extends Activity {
  public static final String EXTRA_ACCOUNT_ID = "account_id";
  public static final String EXTRA_GROUP_CALL_ID = "group_call_id";
  public static final String EXTRA_CHAT_ID = "chat_id";
  public static final String EXTRA_INVITE_LINK = "invite_link";
  public static final String EXTRA_MESSAGE_CHAT_ID = "message_chat_id";
  public static final String EXTRA_MESSAGE_ID = "message_id";
  /** Answered on a locked phone, so the call is shown without unlocking it */
  public static final String EXTRA_OVER_LOCK_SCREEN = "over_lock_screen";

  private static final int REQUEST_MICROPHONE = 1;
  private static final int REQUEST_CAMERA = 2;

  private TextView titleView, stateView, listView;
  private Button muteButton, cameraButton, switchButton, inviteButton;
  private View videoGrid;
  private boolean isJoining;

  @Override
  protected void onCreate (Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    updateLockScreenFlag();
    LinearLayout layout = new LinearLayout(this);
    layout.setOrientation(LinearLayout.VERTICAL);
    layout.setBackgroundColor(0xff17212b);
    layout.setFitsSystemWindows(true);

    titleView = text(22f);
    stateView = text(14f);
    listView = text(16f);
    listView.setGravity(Gravity.START);

    ScrollView scroll = new ScrollView(this);
    scroll.addView(listView);

    muteButton = new Button(this);
    muteButton.setOnClickListener(v -> {
      GroupCallService service = GroupCallService.current();
      if (service != null) {
        service.toggleMuted();
      }
    });
    Button leaveButton = new Button(this);
    leaveButton.setText(Lang.getString(R.string.VoiceChatLeave));
    leaveButton.setOnClickListener(v -> {
      GroupCallService service = GroupCallService.current();
      if (service != null) {
        service.leave();
      }
      finish();
    });

    cameraButton = new Button(this);
    cameraButton.setOnClickListener(v -> {
      GroupCallService service = GroupCallService.current();
      if (service == null) {
        return;
      }
      boolean isWanted = !service.isCameraWanted();
      if (isWanted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
        checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
        requestPermissions(new String[] {Manifest.permission.CAMERA}, REQUEST_CAMERA);
      } else {
        service.setCameraWanted(isWanted);
      }
    });
    switchButton = new Button(this);
    switchButton.setText(Lang.getString(R.string.VoiceChatSwitchCamera));
    switchButton.setOnClickListener(v -> Flavor.switchCallCamera());
    videoGrid = Flavor.createGroupVideoGrid(this);
    inviteButton = new Button(this);
    inviteButton.setText(Lang.getString(R.string.VoiceChatAddMembers));
    inviteButton.setOnClickListener(v -> {
      GroupCallService service = GroupCallService.current();
      if (service != null) {
        service.loadInvitees(invitees -> showInvitees(service, invitees));
      }
    });

    int width = ViewGroup.LayoutParams.MATCH_PARENT;
    int height = ViewGroup.LayoutParams.WRAP_CONTENT;
    layout.addView(titleView, new LinearLayout.LayoutParams(width, height));
    layout.addView(stateView, new LinearLayout.LayoutParams(width, height));
    if (videoGrid != null) {
      layout.addView(videoGrid, new LinearLayout.LayoutParams(width, 0, 2f));
    }
    layout.addView(scroll, new LinearLayout.LayoutParams(width, 0, 1f));
    layout.addView(inviteButton, new LinearLayout.LayoutParams(width, height));
    layout.addView(muteButton, new LinearLayout.LayoutParams(width, height));
    layout.addView(cameraButton, new LinearLayout.LayoutParams(width, height));
    layout.addView(switchButton, new LinearLayout.LayoutParams(width, height));
    layout.addView(leaveButton, new LinearLayout.LayoutParams(width, height));
    setContentView(layout);

    if (savedInstanceState == null) {
      joinFromIntent();
    }
  }

  @Override
  protected void onNewIntent (Intent intent) {
    super.onNewIntent(intent);
    // Another call is joined while the screen of one is on top
    if (intent.hasExtra(EXTRA_GROUP_CALL_ID) || intent.hasExtra(EXTRA_INVITE_LINK) || intent.hasExtra(EXTRA_MESSAGE_ID)) {
      setIntent(intent);
      updateLockScreenFlag();
      joinFromIntent();
    }
  }

  private void updateLockScreenFlag () {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
      setShowWhenLocked(getIntent().getBooleanExtra(EXTRA_OVER_LOCK_SCREEN, false));
    } else if (getIntent().getBooleanExtra(EXTRA_OVER_LOCK_SCREEN, false)) {
      getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
    }
  }

  private void joinFromIntent () {
    if (getIntent().hasExtra(EXTRA_GROUP_CALL_ID) || getIntent().hasExtra(EXTRA_INVITE_LINK) ||
      getIntent().hasExtra(EXTRA_MESSAGE_ID)) {
      isJoining = true;
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, REQUEST_MICROPHONE);
      } else {
        join();
      }
    }
  }

  @Override
  public void onRequestPermissionsResult (int requestCode, String[] permissions, int[] grantResults) {
    boolean isGranted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
    if (requestCode == REQUEST_CAMERA) {
      GroupCallService service = GroupCallService.current();
      if (isGranted && service != null) {
        service.setCameraWanted(true);
      }
    } else if (isGranted) {
      join();
    } else {
      finish();
    }
  }

  private void join () {
    Intent intent = getIntent();
    if (intent.hasExtra(EXTRA_INVITE_LINK) || intent.hasExtra(EXTRA_MESSAGE_ID)) {
      GroupCallService.joinConference(this,
        intent.getIntExtra(EXTRA_ACCOUNT_ID, -1),
        intent.getStringExtra(EXTRA_INVITE_LINK),
        intent.getLongExtra(EXTRA_MESSAGE_CHAT_ID, 0),
        intent.getLongExtra(EXTRA_MESSAGE_ID, 0)
      );
      return;
    }
    GroupCallService.join(this,
      intent.getIntExtra(EXTRA_ACCOUNT_ID, -1),
      intent.getIntExtra(EXTRA_GROUP_CALL_ID, 0),
      intent.getLongExtra(EXTRA_CHAT_ID, 0)
    );
  }

  @Override
  protected void onStart () {
    super.onStart();
    GroupCallService.setListener(this::update);
    update();
  }

  @Override
  protected void onStop () {
    GroupCallService.setListener(null);
    GroupCallService service = GroupCallService.current();
    if (service != null) {
      service.setViewVisible(false);
    }
    super.onStop();
  }

  private void showInvitees (GroupCallService service, List<GroupCallService.Invitee> invitees) {
    if (isFinishing() || isDestroyed()) {
      return;
    }
    showPicker(this, invitees, userIds -> {
      if (GroupCallService.current() == service) {
        service.invite(userIds);
      }
    });
  }

  public interface PickCallback {
    void onPicked (long[] userIds);
  }

  /** Lets choose whom to add to a call */
  public static void showPicker (Context context, List<GroupCallService.Invitee> invitees, PickCallback callback) {
    if (invitees.isEmpty()) {
      Toast.makeText(context, Lang.getString(R.string.VoiceChatNobodyToAdd), Toast.LENGTH_SHORT).show();
      return;
    }
    String[] names = new String[invitees.size()];
    for (int i = 0; i < names.length; i++) {
      names[i] = invitees.get(i).name;
    }
    boolean[] checked = new boolean[names.length];
    new AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
      .setTitle(Lang.getString(R.string.VoiceChatAddMembers))
      .setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
      .setNegativeButton(Lang.getString(R.string.Cancel), null)
      .setPositiveButton(Lang.getString(R.string.VoiceChatSendInvite), (dialog, which) -> {
        int count = 0;
        long[] userIds = new long[checked.length];
        for (int i = 0; i < checked.length; i++) {
          if (checked[i]) {
            userIds[count++] = invitees.get(i).userId;
          }
        }
        if (count > 0) {
          callback.onPicked(Arrays.copyOf(userIds, count));
        }
      })
      .show();
  }

  private TextView text (float size) {
    TextView view = new TextView(this);
    view.setTextColor(Color.WHITE);
    view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
    view.setGravity(Gravity.CENTER_HORIZONTAL);
    int padding = Screen.dp(12f);
    view.setPadding(padding, padding, padding, padding);
    return view;
  }

  private void update () {
    GroupCallService service = GroupCallService.current();
    if (service == null) {
      // Left, ended, or not started yet
      if (!isJoining) {
        finish();
      }
      stateView.setText(Lang.getString(R.string.VoipConnecting));
      muteButton.setEnabled(false);
      cameraButton.setEnabled(false);
      inviteButton.setEnabled(false);
      switchButton.setVisibility(View.GONE);
      return;
    }
    isJoining = false;
    // No-op unless it changes; the service may have started after the screen
    service.setViewVisible(true);
    inviteButton.setEnabled(service.isConnected());
    KeyguardManager keyguard = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
    inviteButton.setVisibility(keyguard != null && keyguard.isKeyguardLocked() ? View.GONE : View.VISIBLE);
    cameraButton.setEnabled(service.canToggleCamera());
    cameraButton.setText(Lang.getString(service.isCameraWanted() ? R.string.VoiceChatCameraOff : R.string.VoiceChatCameraOn));
    String[] keys = service.videoKeys();
    boolean hasSelf = keys.length > 0 && GroupCallService.SELF_VIDEO.equals(keys[keys.length - 1]);
    switchButton.setVisibility(hasSelf ? View.VISIBLE : View.GONE);
    if (videoGrid != null) {
      videoGrid.setVisibility(keys.length > 0 ? View.VISIBLE : View.GONE);
      Flavor.updateGroupVideoGrid(videoGrid, keys);
    }
    titleView.setText(service.title());
    String state = Lang.getString(!service.isConnected() ? R.string.VoipConnecting :
      service.isOfGroup() ? R.string.VoiceChat : R.string.GroupCallEncrypted);
    String emojis = service.verificationEmojis();
    stateView.setText(emojis.isEmpty() ? state : state + "\n" + emojis);
    listView.setText(service.participantList());
    muteButton.setEnabled(service.isConnected() && !service.isMutedByAdmin());
    muteButton.setText(Lang.getString(
      service.isMutedByAdmin() ? R.string.VoiceChatMutedByAdmin :
      service.isMuted() ? R.string.VoiceChatUnmute : R.string.VoiceChatMute
    ));
  }
}
