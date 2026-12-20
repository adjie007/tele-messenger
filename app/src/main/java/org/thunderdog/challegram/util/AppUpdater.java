/*
 * This file is a part of Telegram X
 * Copyright © 2014 (tgx-android@pm.me)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package org.thunderdog.challegram.util;

import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Build;

import androidx.annotation.IntDef;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.google.android.play.core.appupdate.AppUpdateInfo;
import com.google.android.play.core.appupdate.AppUpdateManager;
import com.google.android.play.core.appupdate.AppUpdateManagerFactory;
import com.google.android.play.core.install.InstallState;
import com.google.android.play.core.install.InstallStateUpdatedListener;
import com.google.android.play.core.install.model.ActivityResult;
import com.google.android.play.core.install.model.AppUpdateType;
import com.google.android.play.core.install.model.InstallErrorCode;
import com.google.android.play.core.install.model.InstallStatus;
import com.google.android.play.core.install.model.UpdateAvailability;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.BaseActivity;
import org.thunderdog.challegram.BuildConfig;
import org.thunderdog.challegram.Log;
import org.thunderdog.challegram.R;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.data.TD;
import org.thunderdog.challegram.navigation.ViewController;
import org.thunderdog.challegram.telegram.AuthorizationListener;
import org.thunderdog.challegram.telegram.ConnectionListener;
import org.thunderdog.challegram.telegram.FileUpdateListener;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.telegram.TdlibContext;
import org.thunderdog.challegram.tool.Intents;
import org.thunderdog.challegram.tool.Strings;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.unsorted.AppContext;
import org.thunderdog.challegram.unsorted.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import me.vkryl.android.AppInstallationUtil;
import me.vkryl.core.StringUtils;
import me.vkryl.core.lambda.RunnableBool;
import me.vkryl.core.reference.ReferenceList;
import tgx.td.Td;

public class AppUpdater implements
  InstallStateUpdatedListener,
  FileUpdateListener,
  ConnectionListener,
  AuthorizationListener {
  public interface Listener {
    void onAppUpdateStateChanged (@State int state, @State int oldState, boolean isApk);
    default void onAppUpdateDownloadProgress (long bytesDownloaded, long totalBytesToDownload) { }
  }

  @Retention(RetentionPolicy.SOURCE)
  @IntDef({
    State.NONE,
    State.CHECKING,
    State.AVAILABLE,
    State.DOWNLOADING,
    State.READY_TO_INSTALL,
    State.INSTALLING
  })
  public @interface State {
    int NONE = 0; // No info whether there's an update
    int CHECKING = 1; // Checking whether there's any update
    int AVAILABLE = 2; // Available, but doing nothing
    int DOWNLOADING = 3; // Downloading an update
    int READY_TO_INSTALL = 4; // Update is downloaded and is ready to be installed
    int INSTALLING = 5;
  }

  @Retention(RetentionPolicy.SOURCE)
  @IntDef({
    FlowType.NONE,
    FlowType.TELEGRAM_CHANNEL,
    FlowType.GOOGLE_PLAY,
    FlowType.GITHUB
  })
  public @interface FlowType {
    int
      NONE = 0,
      TELEGRAM_CHANNEL = 1,
      GOOGLE_PLAY = 2,
      GITHUB = 3;
  }

  private final BaseActivity context;
  private final ReferenceList<Listener> listeners;

  private final AppUpdateManager googlePlayUpdateManager;
  private AppUpdateInfo googlePlayUpdateInfo;
  private boolean googlePlayFlowError;

  private boolean updateOffered;

  private long bytesDownloaded, totalBytesToDownload;
  @Nullable
  private String displayVersion, commit;
  @FlowType
  private int flowType;

  private boolean forceTelegramChannelFlow;
  private Tdlib telegramChannelTdlib;
  private Tdlib.UpdateFileInfo telegramChannelFile;

  @State
  private int state = State.NONE;

  public AppUpdater (BaseActivity context) {
    this.context = context;
    this.listeners = new ReferenceList<>();
    AppUpdateManager appUpdateManager = null;
    if (AppInstallationUtil.allowInAppGooglePlayUpdates(context)) {
      try {
        appUpdateManager = AppUpdateManagerFactory.create(context);
      } catch (Throwable t) {
        Log.e("Unable to initialize Google Play update manager", t);
      }
    }
    this.googlePlayUpdateManager = appUpdateManager;
  }

  @State
  public int state () {
    return state;
  }

  @FlowType
  public int flowType () {
    return flowType;
  }

  public long totalBytesToDownload () {
    return totalBytesToDownload;
  }

  @Nullable
  public String displayVersion () {
    return displayVersion;
  }

  @Nullable
  public String commit () {
    return commit;
  }

  public long bytesDownloaded () {
    return bytesDownloaded;
  }

  public void addListener (Listener listener) {
    listeners.add(listener);
  }

  public void removeListener (Listener listener) {
    listeners.remove(listener);
  }

  public void checkForUpdates () {
    if (state == State.NONE) {
      if (GITHUB_REPO.length() > 0) {
        checkForGithubUpdates();
      } else if (preferTelegramChannelFlow()) {
        checkForTelegramChannelUpdates();
      } else {
        checkForGooglePlayUpdates();
      }
    } else if (state == State.AVAILABLE) {
      offerUpdate();
    }
  }

  private boolean preferTelegramChannelFlow () {
    // TODO: add server config to force
    if (googlePlayUpdateManager == null ||
      forceTelegramChannelFlow) return true;
    if (!googlePlayFlowError) return false;
    return AppInstallationUtil.isAppSideLoaded(AppContext.get());
  }

  public static AppInstallationUtil.PublicMarketUrls publicMarketUrls () {
    return new AppInstallationUtil.PublicMarketUrls(
      BuildConfig.DOWNLOAD_URL,
      BuildConfig.GOOGLE_PLAY_URL,
      BuildConfig.GALAXY_STORE_URL,
      BuildConfig.HUAWEI_APPGALLERY_URL,
      BuildConfig.AMAZON_APPSTORE_URL
    );
  }

  public static AppInstallationUtil.DownloadUrl getDownloadUrl (@Nullable String serverSuggestedDownloadUrl) {
    @AppInstallationUtil.InstallerId int installerId = AppInstallationUtil.getInstallerId(AppContext.get());
    AppInstallationUtil.PublicMarketUrls publicMarketUrls = publicMarketUrls();
    return publicMarketUrls.toDownloadUrl(installerId, serverSuggestedDownloadUrl);
  }

  private void setState (@State int state) {
    if (this.state != state) {
      final int oldState = this.state;
      this.state = state;
      for (Listener listener : listeners) {
        listener.onAppUpdateStateChanged(state, oldState, flowType == FlowType.TELEGRAM_CHANNEL || flowType == FlowType.GITHUB);
      }
    }
  }

  private void checkForGooglePlayUpdates () {
    if (googlePlayUpdateManager == null)
      return;
    setState(State.CHECKING);
    googlePlayUpdateManager.getAppUpdateInfo().addOnSuccessListener(updateInfo -> {
      this.googlePlayUpdateInfo = updateInfo;
      int installStatus = updateInfo.installStatus();
      if (installStatus == InstallStatus.DOWNLOADED) {
        onUpdateAvailable(FlowType.GOOGLE_PLAY, updateInfo.bytesDownloaded(), updateInfo.totalBytesToDownload(), "#" + (updateInfo.availableVersionCode() / 1000), null, true);
      } else if (installStatus == InstallStatus.FAILED) {
        onGooglePlayFlowError();
      } else {
        int updateAvailability = updateInfo.updateAvailability();
        switch (updateAvailability) {
          case UpdateAvailability.UPDATE_AVAILABLE: {
            onUpdateAvailable(FlowType.GOOGLE_PLAY, updateInfo.bytesDownloaded(), updateInfo.totalBytesToDownload(), "#" + (updateInfo.availableVersionCode() / 1000), null, false);
            break;
          }
          case UpdateAvailability.UNKNOWN: {
            onGooglePlayFlowError();
            break;
          }
          case UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS:
          case UpdateAvailability.UPDATE_NOT_AVAILABLE: {
            if (AppInstallationUtil.isAppSideLoaded(AppContext.get())) {
              onGooglePlayFlowError();
            } else {
              onUpdateUnavailable();
            }
            break;
          }
        }
      }
    }).addOnFailureListener(e -> {
      Log.i("Unable to check for app updates", e);
      onGooglePlayFlowError();
    });
  }

  private void onGooglePlayFlowError () {
    if (!this.googlePlayFlowError) {
      this.googlePlayFlowError = true;
      if (preferTelegramChannelFlow()) {
        checkForTelegramChannelUpdates();
      } else {
        onUpdateUnavailable();
      }
    }
  }

  private boolean offerGooglePlayUpdate () {
    int updateType;
    if (context.hasTdlib()) {
      Tdlib tdlib = context.currentTdlib();
      updateType = tdlib.context().inRecoveryMode() || !tdlib.context().hasActiveAccounts() ? AppUpdateType.IMMEDIATE : AppUpdateType.FLEXIBLE;
    } else {
      updateType = AppUpdateType.IMMEDIATE;
    }
    if (googlePlayUpdateInfo.isUpdateTypeAllowed(updateType)) {
      try {
        googlePlayUpdateManager.startUpdateFlowForResult(googlePlayUpdateInfo, updateType, context, Intents.ACTIVITY_RESULT_GOOGLE_PLAY_UPDATE);
        return true;
      } catch (IntentSender.SendIntentException e) {
        Log.e("Unable to offer an update", e);
      }
    }
    return false;
  }

  public void onGooglePlayFlowActivityResult (int resultCode, Intent data) {
    switch (resultCode) {
      case BaseActivity.RESULT_OK: {
        try {
          googlePlayUpdateManager.registerListener(this);
        } catch (Throwable t) {
          Log.e("Unable to register listener", t);
        }
        break;
      }
      case Activity.RESULT_CANCELED:
      case ActivityResult.RESULT_IN_APP_UPDATE_FAILED: {
        onGooglePlayFlowError();
        break;
      }
    }
  }

  @Override
  public void onStateUpdate (@NonNull InstallState state) {
    final int installStatus = state.installStatus();
    if (installStatus == InstallStatus.FAILED) {
      final int errorCode = state.installErrorCode();
      Log.i("Google Play update failed, code: %d", errorCode);
      if (errorCode == InstallErrorCode.ERROR_PLAY_STORE_NOT_FOUND ||
        errorCode == InstallErrorCode.ERROR_APP_NOT_OWNED) {
        forceTelegramChannelFlow = true;
      }
      onGooglePlayFlowError();
    } else if (installStatus == InstallStatus.DOWNLOADING) {
      onUpdateDownloading();
      onUpdateDownloadProgress(state.bytesDownloaded(), state.totalBytesToDownload());
    } else if (installStatus == InstallStatus.DOWNLOADED) {
      googlePlayUpdateManager.unregisterListener(this);
      onUpdateAvailable(FlowType.GOOGLE_PLAY, state.bytesDownloaded(), state.totalBytesToDownload(), displayVersion, commit, true);
    }
  }

  private void checkForTelegramChannelUpdates () {
    setState(State.CHECKING);
    Tdlib tdlib = context.hasTdlib() ? context.currentTdlib() : null;
    if (tdlib == null || tdlib.context().inRecoveryMode() || !tdlib.isAuthorized()) {
      onUpdateUnavailable();
      return;
    }
    if (BuildConfig.EXPERIMENTAL || (!AppInstallationUtil.allowInAppTelegramUpdates(AppContext.get()) && !tdlib.hasUrgentInAppUpdate())) {
      onUpdateUnavailable();
      return;
    }
    tdlib.findUpdateFile(updateFile -> {
      RunnableBool act = updateFileLoadedAndExists -> tdlib.ui().post(() -> {
        if (updateFile != null) {
          this.telegramChannelTdlib = tdlib;
          this.telegramChannelFile = updateFile;
          TdApi.File file = updateFile.document.document;
          tdlib.listeners().addFileListener(file.id, this);
          tdlib.listeners().addAuthorizationChangeListener(this);
          onUpdateAvailable(FlowType.TELEGRAM_CHANNEL,
            file.local.downloadedSize,
            file.expectedSize,
            updateFile.version,
            updateFile.commit,
            updateFileLoadedAndExists
          );
        } else {
          onUpdateUnavailable();
        }
      });
      if (updateFile != null) {
        tdlib.files().isFileLoadedAndExists(updateFile.document.document, act);
      } else {
        act.runWithBool(false);
      }
    });
  }

  private boolean offerTelegramChannelUpdate () {
    switch (Settings.instance().getAutoUpdateMode()) {
      case Settings.AUTO_UPDATE_MODE_PROMPT: {
        ViewController<?> c = context.navigation().getCurrentStackItem();
        if (c != null && c.isFocused()) {
          final long bytesToDownload = totalBytesToDownload() - bytesDownloaded();
          final String displayVersion = displayVersion();
          final String commit = commit();
          ViewController.Options.Builder b = new ViewController.Options.Builder()
            .info(Lang.getMarkdownString(c,
              !StringUtils.isEmpty(displayVersion) ? R.string.AppUpdateAvailableVersionPrompt : R.string.AppUpdateAvailablePrompt,
              (target, argStart, argEnd, argIndex, needFakeBold) -> argIndex != 1 ? Lang.boldCreator().onCreateSpan(target, argStart, argEnd, argIndex, needFakeBold) : null,
              Strings.buildSize(bytesToDownload), displayVersion
            ))
            .item(new ViewController.OptionItem(R.id.btn_update, Lang.getString(R.string.DownloadUpdate), ViewController.OptionColor.BLUE, R.drawable.baseline_system_update_24));
          final String changesUrl = commit != null && !BuildConfig.COMMIT.equals(commit) ? BuildConfig.REMOTE_URL + "/compare/" + BuildConfig.COMMIT + "..." + commit : null;
          if (changesUrl != null) {
            b.item(new ViewController.OptionItem(R.id.btn_sourceCode, Lang.getString(R.string.UpdateSourceChanges), ViewController.OptionColor.NORMAL, R.drawable.baseline_code_24));
          }
          b.cancelItem();
          c.showOptions(b.build(), (optionItemView, id) -> {
            if (id == R.id.btn_update) {
              downloadUpdate();
            } else if (id == R.id.btn_sourceCode) {
              UI.openUrl(changesUrl);
            }
            return true;
          });
          return true;
        }
        break;
      }
      case Settings.AUTO_UPDATE_MODE_ALWAYS: {
        downloadUpdate();
        break;
      }
      case Settings.AUTO_UPDATE_MODE_WIFI_ONLY: {
        if (telegramChannelTdlib.networkType() instanceof TdApi.NetworkTypeWiFi) {
          downloadUpdate();
        } else {
          telegramChannelTdlib.listeners().subscribeToConnectivityUpdates(this);
          return true;
        }
        break;
      }
      case Settings.AUTO_UPDATE_MODE_NEVER: {
        break;
      }
    }
    return false;
  }

  @Override
  public void onConnectionTypeChanged (TdApi.NetworkType type) {
    if (type instanceof TdApi.NetworkTypeWiFi) {
      telegramChannelTdlib.listeners().unsubscribeFromConnectivityUpdates(this);
      checkForUpdates();
    }
  }

  @Override
  public void onAuthorizationStateChanged (TdApi.AuthorizationState authorizationState) {
    if (authorizationState.getConstructor() != TdApi.AuthorizationStateClosed.CONSTRUCTOR) {
      return;
    }
    final Tdlib tdlib = telegramChannelTdlib;
    tdlib.ui().post(() -> {
      if (telegramChannelTdlib != tdlib || telegramChannelFile == null) {
        return;
      }
      // Ids of files are valid only until TDLib closes
      tdlib.listeners().removeAuthorizationChangeListener(this);
      tdlib.listeners().removeFileListener(telegramChannelFile.document.document.id, this);
      if (state != State.READY_TO_INSTALL) {
        telegramChannelFile = null;
        onUpdateUnavailable();
      }
    });
  }

  @Override
  public void onUpdateFile (TdApi.UpdateFile updateFile) {
    telegramChannelTdlib.ui().post(() -> {
      if (telegramChannelFile == null) {
        return;
      }
      TdApi.File currentFile = telegramChannelFile.document.document;
      String uniqueId = updateFile.file.remote.uniqueId;
      if (updateFile.file.id == currentFile.id &&
        StringUtils.equalsOrBothEmpty(uniqueId, currentFile.remote.uniqueId)) {
        Td.copyTo(updateFile.file, currentFile);
        if (TD.isFileLoadedAndExists(updateFile.file)) {
          onUpdateAvailable(FlowType.TELEGRAM_CHANNEL, updateFile.file.local.downloadedSize, updateFile.file.expectedSize, telegramChannelFile.version, telegramChannelFile.commit, true);
        } else if (TD.isFileLoading(updateFile.file)) {
          onUpdateDownloading();
          onUpdateDownloadProgress(updateFile.file.local.downloadedSize, updateFile.file.expectedSize);
        } else {
          onUpdateDownloadCanceled();
        }
      } else {
        telegramChannelTdlib.listeners().removeFileListener(updateFile.file.id, this);
      }
    });
  }

  private void onUpdateAvailable (@FlowType int flowType, long bytesDownloaded, long totalBytesToDownload, @Nullable String displayVersion, @Nullable String commit, boolean readyToInstall) {
    this.flowType = flowType;
    this.bytesDownloaded = bytesDownloaded;
    this.totalBytesToDownload = totalBytesToDownload;
    this.displayVersion = displayVersion;
    this.commit = commit;
    if (readyToInstall) {
      setState(State.READY_TO_INSTALL);
    } else {
      setState(State.AVAILABLE);
      offerUpdate();
    }
  }

  public void offerUpdate () {
    if (!updateOffered) {
      switch (flowType) {
        case FlowType.NONE:
          // Do nothing.
          break;
        case FlowType.GOOGLE_PLAY: {
          updateOffered = offerGooglePlayUpdate();
          break;
        }
        case FlowType.TELEGRAM_CHANNEL: {
          updateOffered = offerTelegramChannelUpdate();
          break;
        }
        case FlowType.GITHUB: {
          updateOffered = offerGithubUpdate();
          break;
        }
      }
    }
  }

  public void downloadUpdate () {
    if (state != State.AVAILABLE) {
      return;
    }
    switch (flowType) {
      case FlowType.NONE:
        // Do nothing.
        break;
      case FlowType.GOOGLE_PLAY: {
        updateOffered = offerGooglePlayUpdate();
        break;
      }
      case FlowType.TELEGRAM_CHANNEL: {
        // TODO add tdlib reference & show progress
        telegramChannelTdlib.files().downloadFile(telegramChannelFile.document.document);
        break;
      }
      case FlowType.GITHUB: {
        downloadGithubUpdate();
        break;
      }
    }
  }

  private void onUpdateDownloadProgress (long bytesDownloaded, long totalBytesToDownload) {
    this.bytesDownloaded = bytesDownloaded;
    this.totalBytesToDownload = totalBytesToDownload;
    if (flowType == FlowType.GITHUB) {
      notifyGithubDownloadProgress(bytesDownloaded, totalBytesToDownload);
    }
    for (Listener listener : listeners) {
      listener.onAppUpdateDownloadProgress(bytesDownloaded, totalBytesToDownload);
    }
  }

  public void installUpdate () {
    if (state != State.READY_TO_INSTALL) {
      return;
    }
    switch (flowType) {
      case FlowType.NONE:
        // Do nothing.
        break;
      case FlowType.TELEGRAM_CHANNEL: {
        // TODO guide on how to allow installing APKs
        UI.openFile(new TdlibContext(context, telegramChannelTdlib), telegramChannelFile.document.fileName, new File(telegramChannelFile.document.document.local.path), telegramChannelFile.document.mimeType, 0);
        break;
      }
      case FlowType.GOOGLE_PLAY: {
        googlePlayUpdateManager.completeUpdate();
        setState(State.INSTALLING);
        break;
      }
      case FlowType.GITHUB: {
        installGithubUpdate();
        break;
      }
    }
  }

  private void onUpdateDownloading () {
    if (state != State.AVAILABLE)
      return;
    setState(State.DOWNLOADING);
  }

  private void onUpdateDownloadCanceled () {
    if (state != State.DOWNLOADING && state != State.READY_TO_INSTALL)
      return;
    setState(State.AVAILABLE);
  }

  private void onUpdateUnavailable () {
    setState(State.NONE);
  }

  // ===== Update otomatis dari GitHub Releases (Tele Messenger) =====

  /** Repo "pemilik/nama" yang rilisnya diperiksa; kosongkan untuk mematikan alur ini. */
  private static final String GITHUB_REPO = "adjie007/tele-messenger";
  private static final long GITHUB_CHECK_INTERVAL_MS = 30L * 60L * 1000L;
  private static final String APK_MIME = "application/vnd.android.package-archive";
  private static final String UPDATE_CHANNEL_ID = "app_updates";
  private static final int UPDATE_NOTIFICATION_ID = 7422;

  private long githubLastCheckTime;
  private String githubApkUrl;
  private File githubApkFile;
  private long lastUpdateNotifyTime;

  private static int[] parseVersion (@Nullable String raw) {
    if (raw == null) return new int[0];
    int start = 0;
    while (start < raw.length() && !Character.isDigit(raw.charAt(start))) start++;
    int end = start;
    while (end < raw.length() && (Character.isDigit(raw.charAt(end)) || raw.charAt(end) == '.')) end++;
    String[] parts = raw.substring(start, end).split("\\.");
    int[] out = new int[parts.length];
    for (int i = 0; i < parts.length; i++) {
      try {
        out[i] = Integer.parseInt(parts[i]);
      } catch (NumberFormatException e) {
        out[i] = 0;
      }
    }
    return out;
  }

  private static boolean isNewerVersion (int[] remote, int[] local) {
    for (int i = 0; i < Math.max(remote.length, local.length); i++) {
      int r = i < remote.length ? remote[i] : 0;
      int l = i < local.length ? local[i] : 0;
      if (r != l) return r > l;
    }
    return false;
  }

  private boolean githubManualCheck;

  /** Pemeriksaan manual dari Pengaturan: abaikan jeda 30 menit dan beri tahu hasilnya lewat toast. */
  public void checkForUpdatesManually () {
    switch (state) {
      case State.CHECKING:
        UI.showToast(Lang.getString(R.string.UpdateChecking), android.widget.Toast.LENGTH_SHORT);
        break;
      case State.DOWNLOADING:
        break;
      case State.AVAILABLE:
        if (flowType == FlowType.GITHUB) {
          downloadUpdate();
        } else {
          checkForUpdates();
        }
        break;
      case State.READY_TO_INSTALL:
        installUpdate();
        break;
      default:
        githubLastCheckTime = 0;
        githubManualCheck = true;
        UI.showToast(Lang.getString(R.string.UpdateChecking), android.widget.Toast.LENGTH_SHORT);
        checkForUpdates();
        break;
    }
  }

  private void onGithubCheckFinished (boolean failed) {
    onUpdateUnavailable();
    if (githubManualCheck) {
      githubManualCheck = false;
      UI.showToast(Lang.getString(failed ? R.string.UpdateCheckFailed : R.string.UpdateUpToDate), android.widget.Toast.LENGTH_LONG);
    }
  }

  private void checkForGithubUpdates () {
    long now = android.os.SystemClock.elapsedRealtime();
    if (githubLastCheckTime != 0 && now - githubLastCheckTime < GITHUB_CHECK_INTERVAL_MS) {
      githubManualCheck = false;
      return;
    }
    githubLastCheckTime = now;
    setState(State.CHECKING);
    new Thread(() -> {
      HttpURLConnection c = null;
      try {
        c = (HttpURLConnection) new URL("https://api.github.com/repos/" + GITHUB_REPO + "/releases/latest").openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        if (c.getResponseCode() != 200) {
          UI.post(() -> onGithubCheckFinished(true));
          return;
        }
        StringBuilder sb = new StringBuilder();
        try (InputStream in = c.getInputStream()) {
          byte[] buf = new byte[8192];
          int n;
          while ((n = in.read(buf)) > 0) {
            sb.append(new String(buf, 0, n, "UTF-8"));
          }
        }
        JSONObject release = new JSONObject(sb.toString());
        String tag = release.optString("tag_name", "");
        if (!isNewerVersion(parseVersion(tag), parseVersion(BuildConfig.VERSION_NAME))) {
          UI.post(() -> onGithubCheckFinished(false));
          return;
        }
        String abi = android.os.Build.SUPPORTED_ABIS.length > 0 ? android.os.Build.SUPPORTED_ABIS[0] : "";
        JSONArray assets = release.optJSONArray("assets");
        String url = null, fallback = null;
        long size = 0, fallbackSize = 0;
        for (int i = 0; assets != null && i < assets.length(); i++) {
          JSONObject a = assets.getJSONObject(i);
          String name = a.optString("name", "");
          if (!name.endsWith(".apk")) continue;
          if (name.contains(abi)) {
            url = a.optString("browser_download_url", null);
            size = a.optLong("size");
            break;
          } else if (fallback == null) {
            fallback = a.optString("browser_download_url", null);
            fallbackSize = a.optLong("size");
          }
        }
        if (url == null) {
          url = fallback;
          size = fallbackSize;
        }
        if (StringUtils.isEmpty(url)) {
          UI.post(() -> onGithubCheckFinished(false));
          return;
        }
        final String finalUrl = url;
        final long finalSize = size;
        final String version = tag.startsWith("v") ? tag.substring(1) : tag;
        UI.post(() -> {
          githubManualCheck = false;
          githubApkUrl = finalUrl;
          File cached = githubUpdateFile(version);
          boolean ready = cached.isFile() && cached.length() > 0 && (finalSize <= 0 || cached.length() == finalSize);
          githubApkFile = ready ? cached : null;
          onUpdateAvailable(FlowType.GITHUB, ready ? cached.length() : 0, finalSize > 0 ? finalSize : cached.length(), version, null, ready);
        });
      } catch (Throwable t) {
        Log.e("Unable to check GitHub updates", t);
        UI.post(() -> onGithubCheckFinished(true));
      } finally {
        if (c != null) c.disconnect();
      }
    }, "github-update-check").start();
  }

  private boolean offerGithubUpdate () {
    switch (Settings.instance().getAutoUpdateMode()) {
      case Settings.AUTO_UPDATE_MODE_PROMPT: {
        ViewController<?> c = context.navigation().getCurrentStackItem();
        if (c != null && c.isFocused()) {
          final String displayVersion = displayVersion();
          ViewController.Options.Builder b = new ViewController.Options.Builder()
            .info(Lang.getMarkdownString(c,
              !StringUtils.isEmpty(displayVersion) ? R.string.AppUpdateAvailableVersionPrompt : R.string.AppUpdateAvailablePrompt,
              (target, argStart, argEnd, argIndex, needFakeBold) -> argIndex != 1 ? Lang.boldCreator().onCreateSpan(target, argStart, argEnd, argIndex, needFakeBold) : null,
              Strings.buildSize(totalBytesToDownload()), displayVersion
            ))
            .item(new ViewController.OptionItem(R.id.btn_update, Lang.getString(R.string.DownloadUpdate), ViewController.OptionColor.BLUE, R.drawable.baseline_system_update_24));
          b.cancelItem();
          c.showOptions(b.build(), (optionItemView, id) -> {
            if (id == R.id.btn_update) {
              downloadUpdate();
            }
            return true;
          });
          return true;
        }
        return false;
      }
      case Settings.AUTO_UPDATE_MODE_ALWAYS:
        downloadUpdate();
        return false;
      case Settings.AUTO_UPDATE_MODE_WIFI_ONLY: {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
        if (cm != null && !cm.isActiveNetworkMetered()) {
          downloadUpdate();
        }
        return false;
      }
      default:
        return false;
    }
  }

  private File githubUpdateFile (@Nullable String version) {
    File dir = new File(context.getCacheDir(), "updates");
    if (StringUtils.isEmpty(version)) {
      return new File(dir, "tele-messenger-update.apk");
    }
    return new File(dir, "tele-messenger-update-" + version.replaceAll("[^0-9A-Za-z._-]", "_") + ".apk");
  }

  private void downloadGithubUpdate () {
    final String url = githubApkUrl;
    if (url == null) return;
    final String version = displayVersion;
    githubApkFile = null;
    setState(State.DOWNLOADING);
    lastUpdateNotifyTime = 0;
    notifyGithubDownloadProgress(0, totalBytesToDownload());
    new Thread(() -> {
      HttpURLConnection c = null;
      File out = githubUpdateFile(version);
      File dir = out.getParentFile();
      try {
        dir.mkdirs();
        c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        if (c.getResponseCode() != 200) {
          throw new java.io.IOException("HTTP " + c.getResponseCode());
        }
        final long total = c.getContentLengthLong() > 0 ? c.getContentLengthLong() : totalBytesToDownload();
        long done = 0, lastReport = 0;
        try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(out)) {
          byte[] buf = new byte[32 * 1024];
          int n;
          while ((n = in.read(buf)) > 0) {
            os.write(buf, 0, n);
            done += n;
            if (done - lastReport > 256 * 1024) {
              lastReport = done;
              final long d = done;
              UI.post(() -> onUpdateDownloadProgress(d, total));
            }
          }
        }
        File[] cachedFiles = dir.listFiles();
        if (cachedFiles != null) {
          for (File f : cachedFiles) {
            if (f.getName().startsWith("tele-messenger-update") && !f.equals(out)) {
              //noinspection ResultOfMethodCallIgnored
              f.delete();
            }
          }
        }
        UI.post(() -> {
          githubApkFile = out;
          notifyGithubUpdateReady();
          onUpdateAvailable(FlowType.GITHUB, out.length(), out.length(), version, null, true);
        });
      } catch (Throwable t) {
        Log.e("Unable to download GitHub update", t);
        out.delete();
        UI.post(() -> {
          if (state == State.DOWNLOADING) {
            lastUpdateNotifyTime = 0;
            cancelGithubUpdateNotification();
            setState(State.AVAILABLE);
            UI.showToast(Lang.getString(R.string.UpdateDownloadFailed), android.widget.Toast.LENGTH_LONG);
          }
        });
      } finally {
        if (c != null) c.disconnect();
      }
    }, "github-update-download").start();
  }

  private PendingIntent updateNotificationIntent () {
    Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
    if (intent == null) return null;
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
  }

  private void postUpdateNotification (android.app.Notification notification) {
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && nm.getNotificationChannel(UPDATE_CHANNEL_ID) == null) {
          nm.createNotificationChannel(new NotificationChannel(UPDATE_CHANNEL_ID, Lang.getString(R.string.AppUpdates), NotificationManager.IMPORTANCE_LOW));
        }
      }
      NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, notification);
    } catch (SecurityException ignored) {
      // Izin notifikasi belum diberikan; unduhan tetap berjalan.
    }
  }

  private void notifyGithubDownloadProgress (long downloaded, long total) {
    long now = android.os.SystemClock.elapsedRealtime();
    if (lastUpdateNotifyTime != 0 && now - lastUpdateNotifyTime < 500) {
      return;
    }
    lastUpdateNotifyTime = now;
    int percent = total > 0 ? (int) Math.min(100, downloaded * 100 / total) : 0;
    NotificationCompat.Builder b = new NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
      .setSmallIcon(R.drawable.baseline_file_download_24)
      .setContentTitle(Lang.getString(R.string.DownloadUpdate))
      .setContentText(Lang.getDownloadProgress(downloaded, total, true))
      .setProgress(100, percent, total <= 0)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setPriority(NotificationCompat.PRIORITY_LOW);
    PendingIntent contentIntent = updateNotificationIntent();
    if (contentIntent != null) {
      b.setContentIntent(contentIntent);
    }
    postUpdateNotification(b.build());
  }

  private void notifyGithubUpdateReady () {
    lastUpdateNotifyTime = 0;
    NotificationCompat.Builder b = new NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
      .setSmallIcon(R.drawable.baseline_file_download_24)
      .setContentTitle(Lang.getString(R.string.DownloadUpdate))
      .setContentText(Lang.getString(R.string.AppUpdateReady))
      .setAutoCancel(true)
      .setOnlyAlertOnce(true)
      .setPriority(NotificationCompat.PRIORITY_DEFAULT);
    PendingIntent contentIntent = updateNotificationIntent();
    if (contentIntent != null) {
      b.setContentIntent(contentIntent);
    }
    postUpdateNotification(b.build());
  }

  private void cancelGithubUpdateNotification () {
    try {
      NotificationManagerCompat.from(context).cancel(UPDATE_NOTIFICATION_ID);
    } catch (SecurityException ignored) {
    }
  }

  private void installGithubUpdate () {
    File apk = githubApkFile;
    if (apk == null || !apk.exists()) {
      setState(State.NONE);
      return;
    }
    if (context.hasTdlib()) {
      UI.openFile(new TdlibContext(context, context.currentTdlib()), apk.getName(), apk, APK_MIME, 0);
    } else {
      Intents.openFile(context, apk, APK_MIME);
    }
  }
}
