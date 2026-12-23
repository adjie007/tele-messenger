package org.thunderdog.challegram.export;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.R;
import org.thunderdog.challegram.U;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.navigation.ViewController;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.unsorted.AppContext;
import org.thunderdog.challegram.vault.VaultUi;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Mengekspor satu chat menjadi file ZIP berisi chat.html dan folder media/ (foto, video, dokumen, suara, dll.).
 * Seluruh pekerjaan berjalan di thread latar; progres tampil di notifikasi.
 * Pesan dibaca per 100 dari yang terbaru ke yang terlama lalu disusun ulang secara kronologis,
 * sehingga memori tidak membengkak pada chat besar.
 */
public final class ChatExporter {
  private static final String CHANNEL_ID = "chat_export";
  private static final int NOTIFICATION_ID = 7421;
  private static final int BATCH_SIZE = 100;
  private static final long CALL_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(2);
  private static final long DOWNLOAD_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(15);

  private static final AtomicBoolean RUNNING = new AtomicBoolean();

  private final Tdlib tdlib;
  private final long chatId;
  private final Context context;
  private final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);

  private int messageCount;
  private int fileCount;
  private int skippedFiles;
  private long lastNotifyTime;
  private ZipOutputStream zip;

  private ChatExporter (Tdlib tdlib, long chatId) {
    this.tdlib = tdlib;
    this.chatId = chatId;
    this.context = AppContext.get();
  }

  /** Titik masuk dari UI. Chat tersembunyi di Brankas wajib membuka Brankas lebih dulu. */
  public static void start (@NonNull ViewController<?> parent, @NonNull Tdlib tdlib, long chatId) {
    TdApi.Chat chat = chatId != 0 ? tdlib.chat(chatId) : null;
    if (chat == null) {
      return;
    }
    // Isi yang tidak boleh disimpan tidak boleh pula keluar lewat ekspor
    if (chat.hasProtectedContent || chat.type.getConstructor() == TdApi.ChatTypeSecret.CONSTRUCTOR) {
      UI.showToast(Lang.getString(R.string.ExportNotAllowed), android.widget.Toast.LENGTH_LONG);
      return;
    }
    final Runnable run = () -> {
      if (!RUNNING.compareAndSet(false, true)) {
        UI.showToast(Lang.getString(R.string.ExportAlreadyRunning), android.widget.Toast.LENGTH_SHORT);
        return;
      }
      UI.showToast(Lang.getString(R.string.ExportStarted), android.widget.Toast.LENGTH_LONG);
      final ChatExporter exporter = new ChatExporter(tdlib, chatId);
      new Thread(exporter::runSafely, "chat-export").start();
    };
    if (tdlib.vault().isVaultEnabled() && tdlib.vault().isHidden(chatId) && !tdlib.vault().isUnlocked()) {
      VaultUi.openVault(parent, tdlib, run);
    } else {
      run.run();
    }
  }

  private void runSafely () {
    File out = null;
    try {
      out = export();
      notifyDone(out);
    } catch (Throwable t) {
      android.util.Log.e("ChatExporter", "Export failed", t);
      notifyFailed();
      if (out != null) {
        //noinspection ResultOfMethodCallIgnored
        out.delete();
      }
    } finally {
      RUNNING.set(false);
    }
  }

  private File export () throws Exception {
    final String title = tdlib.chatTitle(chatId);
    final File dir = new File(context.getCacheDir(), "exports");
    //noinspection ResultOfMethodCallIgnored
    dir.mkdirs();
    cleanOldExports(dir);
    final String stamp = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
    final File zipFile = new File(dir, safeName(title, 40) + "_" + stamp + ".zip");
    final File partsDir = new File(dir, "tmp-" + stamp);
    //noinspection ResultOfMethodCallIgnored
    partsDir.mkdirs();
    final List<File> parts = new ArrayList<>();

    try {
      zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(zipFile), 64 * 1024));
      zip.setLevel(1);
      notifyProgress();

      long fromMessageId = 0;
      final TreeSet<Long> seen = new TreeSet<>();
      while (true) {
        TdApi.Messages batch = call(new TdApi.GetChatHistory(chatId, fromMessageId, 0, BATCH_SIZE, false), CALL_TIMEOUT_MS);
        if (batch == null || batch.messages == null || batch.messages.length == 0) {
          break;
        }
        // Pesan datang dari yang terbaru; render dari yang terlama supaya urutan dalam kelompok kronologis.
        StringBuilder html = new StringBuilder();
        long oldestId = fromMessageId;
        int added = 0;
        for (int i = batch.messages.length - 1; i >= 0; i--) {
          TdApi.Message message = batch.messages[i];
          if (!seen.add(message.id)) {
            continue;
          }
          if (oldestId == 0 || message.id < oldestId) {
            oldestId = message.id;
          }
          added++;
          if (!canExport(message)) {
            continue;
          }
          renderMessage(message, html);
          messageCount++;
        }
        if (added == 0) {
          break;
        }
        File part = new File(partsDir, "part_" + parts.size() + ".html");
        writeText(part, html);
        parts.add(part);
        fromMessageId = oldestId;
        notifyProgress();
      }

      // Kelompok pertama berisi pesan terbaru, jadi susun dari belakang agar hasil akhirnya kronologis.
      zip.putNextEntry(new ZipEntry("chat.html"));
      Writer w = new OutputStreamWriter(zip, StandardCharsets.UTF_8);
      w.write(header(title));
      w.flush();
      for (int i = parts.size() - 1; i >= 0; i--) {
        copyFileInto(parts.get(i), zip);
      }
      w.write("</body></html>");
      w.flush();
      zip.closeEntry();
      zip.finish();
    } finally {
      try {
        if (zip != null) {
          zip.close();
        }
      } catch (Throwable ignored) { }
      zip = null;
      for (File part : parts) {
        //noinspection ResultOfMethodCallIgnored
        part.delete();
      }
      //noinspection ResultOfMethodCallIgnored
      partsDir.delete();
    }
    return zipFile;
  }

  /** Pesan yang dilindungi atau yang akan hancur sendiri tidak disimpan */
  private static boolean canExport (TdApi.Message message) {
    return message.canBeSaved && message.selfDestructType == null && message.autoDeleteIn == 0;
  }

  // ---- HTML ----

  private String header (String title) {
    return "<!DOCTYPE html><html dir=\"auto\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
      + "<title>" + esc(title) + "</title><style>"
      + "body{font-family:sans-serif;background:#eef1f4;margin:0;padding:12px;}"
      + ".w{max-width:760px;margin:0 auto;}h1{font-size:20px;}"
      + ".m{background:#fff;border-radius:10px;padding:8px 12px;margin:8px 0;box-shadow:0 1px 1px rgba(0,0,0,.08);}"
      + ".m.o{background:#e3f6dd;}.h{font-size:12px;color:#6a7480;margin-bottom:4px;}.h b{color:#2a7ab8;}"
      + ".t{white-space:normal;word-wrap:break-word;}img,video{max-width:100%;border-radius:6px;margin-top:6px;}audio{width:100%;margin-top:6px;}"
      + "code,pre{background:#f1f3f5;border-radius:4px;padding:1px 4px;}pre{padding:6px;overflow:auto;}.s{background:#444;color:#444;}.s:hover{color:#fff;}"
      + ".x{color:#8a6d3b;font-style:italic;}.f{display:inline-block;margin-top:6px;}"
      + "</style></head><body><div class=\"w\"><h1>" + esc(title) + "</h1>"
      + "<div class=\"h\">" + esc(Lang.getString(R.string.ExportExportedAt)) + " " + esc(dateFormat.format(new Date())) + "</div>";
  }

  private void renderMessage (TdApi.Message m, StringBuilder out) throws Exception {
    out.append("<div class=\"m").append(m.isOutgoing ? " o" : "").append("\" id=\"m").append(m.id).append("\">");
    out.append("<div class=\"h\"><b>").append(esc(senderName(m))).append("</b> &middot; ")
      .append(esc(dateFormat.format(new Date(m.date * 1000L)))).append("</div>");

    final TdApi.MessageContent c = m.content;
    if (c instanceof TdApi.MessageText) {
      TdApi.MessageText t = (TdApi.MessageText) c;
      out.append("<div class=\"t\">").append(formatted(t.text)).append("</div>");
    } else if (c instanceof TdApi.MessagePhoto) {
      TdApi.MessagePhoto p = (TdApi.MessagePhoto) c;
      TdApi.File file = largestPhoto(p.photo);
      String path = file != null ? addMedia(m, file, "photo") : null;
      out.append(path != null ? "<a href=\"" + path + "\"><img src=\"" + path + "\" loading=\"lazy\"></a>" : missing());
      caption(p.caption, out);
    } else if (c instanceof TdApi.MessageVideo) {
      TdApi.MessageVideo v = (TdApi.MessageVideo) c;
      String path = addMedia(m, v.video.video, v.video.fileName);
      out.append(path != null ? "<video controls preload=\"none\" src=\"" + path + "\"></video>" : missing());
      caption(v.caption, out);
    } else if (c instanceof TdApi.MessageAnimation) {
      TdApi.MessageAnimation a = (TdApi.MessageAnimation) c;
      String path = addMedia(m, a.animation.animation, a.animation.fileName);
      out.append(path != null ? "<video controls loop preload=\"none\" src=\"" + path + "\"></video>" : missing());
      caption(a.caption, out);
    } else if (c instanceof TdApi.MessageVideoNote) {
      TdApi.MessageVideoNote v = (TdApi.MessageVideoNote) c;
      String path = addMedia(m, v.videoNote.video, "video_note.mp4");
      out.append(path != null ? "<video controls preload=\"none\" src=\"" + path + "\"></video>" : missing());
    } else if (c instanceof TdApi.MessageVoiceNote) {
      TdApi.MessageVoiceNote v = (TdApi.MessageVoiceNote) c;
      String path = addMedia(m, v.voiceNote.voice, "voice.ogg");
      out.append(path != null ? "<audio controls preload=\"none\" src=\"" + path + "\"></audio>" : missing());
      caption(v.caption, out);
    } else if (c instanceof TdApi.MessageAudio) {
      TdApi.MessageAudio a = (TdApi.MessageAudio) c;
      String path = addMedia(m, a.audio.audio, a.audio.fileName);
      String label = (a.audio.performer != null && a.audio.performer.length() > 0 ? a.audio.performer + " – " : "") + (a.audio.title != null ? a.audio.title : "");
      if (label.trim().length() > 0) {
        out.append("<div class=\"t\">").append(esc(label)).append("</div>");
      }
      out.append(path != null ? "<audio controls preload=\"none\" src=\"" + path + "\"></audio>" : missing());
      caption(a.caption, out);
    } else if (c instanceof TdApi.MessageDocument) {
      TdApi.MessageDocument d = (TdApi.MessageDocument) c;
      String path = addMedia(m, d.document.document, d.document.fileName);
      out.append(path != null ? "<a class=\"f\" href=\"" + path + "\">" + esc(d.document.fileName) + "</a>" : missing());
      caption(d.caption, out);
    } else if (c instanceof TdApi.MessageSticker) {
      TdApi.MessageSticker s = (TdApi.MessageSticker) c;
      String path = addMedia(m, s.sticker.sticker, "sticker");
      if (path != null && path.endsWith(".webp")) {
        out.append("<img src=\"").append(path).append("\" width=\"160\">");
      } else if (path != null && path.endsWith(".webm")) {
        out.append("<video autoplay loop muted src=\"").append(path).append("\" width=\"160\"></video>");
      } else {
        out.append("<div class=\"t\">").append(esc(s.sticker.emoji != null ? s.sticker.emoji : "")).append("</div>");
      }
    } else {
      String name = c.getClass().getSimpleName();
      if (name.startsWith("Message")) {
        name = name.substring("Message".length());
      }
      out.append("<div class=\"x\">[").append(esc(name)).append("]</div>");
    }
    out.append("</div>\n");
  }

  private void caption (@Nullable TdApi.FormattedText text, StringBuilder out) {
    if (text != null && text.text != null && text.text.length() > 0) {
      out.append("<div class=\"t\">").append(formatted(text)).append("</div>");
    }
  }

  private String missing () {
    return "<div class=\"x\">[" + esc(Lang.getString(R.string.ExportFileMissing)) + "]</div>";
  }

  private String senderName (TdApi.Message m) {
    try {
      return m.senderId != null ? tdlib.senderName(m.senderId) : tdlib.chatTitle(chatId);
    } catch (Throwable t) {
      return "?";
    }
  }

  @Nullable
  private static TdApi.File largestPhoto (TdApi.Photo photo) {
    TdApi.File best = null;
    long bestArea = -1;
    if (photo != null && photo.sizes != null) {
      for (TdApi.PhotoSize size : photo.sizes) {
        long area = (long) size.width * size.height;
        if (area > bestArea) {
          bestArea = area;
          best = size.photo;
        }
      }
    }
    return best;
  }

  /** Teks berformat: entitas dipasang berdasarkan posisinya; tumpang tindih yang rumit boleh kurang rapi. */
  private static String formatted (TdApi.FormattedText ft) {
    final String text = ft.text != null ? ft.text : "";
    if (ft.entities == null || ft.entities.length == 0) {
      return esc(text);
    }
    final int length = text.length();
    final String[] open = new String[length + 1];
    final String[] close = new String[length + 1];
    for (TdApi.TextEntity e : ft.entities) {
      String[] tags = tagsFor(e, text);
      if (tags == null || e.offset < 0 || e.length <= 0 || e.offset + e.length > length) {
        continue;
      }
      open[e.offset] = (open[e.offset] == null ? "" : open[e.offset]) + tags[0];
      int end = e.offset + e.length;
      close[end] = tags[1] + (close[end] == null ? "" : close[end]);
    }
    StringBuilder sb = new StringBuilder(text.length() + 32);
    for (int i = 0; i <= length; i++) {
      if (close[i] != null) {
        sb.append(close[i]);
      }
      if (open[i] != null) {
        sb.append(open[i]);
      }
      if (i < length) {
        appendEscaped(sb, text.charAt(i));
      }
    }
    return sb.toString();
  }

  @Nullable
  private static String[] tagsFor (TdApi.TextEntity e, String text) {
    TdApi.TextEntityType type = e.type;
    if (type instanceof TdApi.TextEntityTypeBold) return new String[] {"<b>", "</b>"};
    if (type instanceof TdApi.TextEntityTypeItalic) return new String[] {"<i>", "</i>"};
    if (type instanceof TdApi.TextEntityTypeUnderline) return new String[] {"<u>", "</u>"};
    if (type instanceof TdApi.TextEntityTypeStrikethrough) return new String[] {"<s>", "</s>"};
    if (type instanceof TdApi.TextEntityTypeSpoiler) return new String[] {"<span class=\"s\">", "</span>"};
    if (type instanceof TdApi.TextEntityTypeCode) return new String[] {"<code>", "</code>"};
    if (type instanceof TdApi.TextEntityTypePre || type instanceof TdApi.TextEntityTypePreCode) return new String[] {"<pre>", "</pre>"};
    if (type instanceof TdApi.TextEntityTypeTextUrl) {
      return new String[] {"<a href=\"" + escAttr(((TdApi.TextEntityTypeTextUrl) type).url) + "\">", "</a>"};
    }
    if (type instanceof TdApi.TextEntityTypeUrl) {
      if (e.offset >= 0 && e.length > 0 && e.offset + e.length <= text.length()) {
        return new String[] {"<a href=\"" + escAttr(text.substring(e.offset, e.offset + e.length)) + "\">", "</a>"};
      }
    }
    return null;
  }

  private static String esc (@Nullable String s) {
    if (s == null) {
      return "";
    }
    StringBuilder sb = new StringBuilder(s.length() + 16);
    for (int i = 0; i < s.length(); i++) {
      appendEscaped(sb, s.charAt(i));
    }
    return sb.toString();
  }

  private static void appendEscaped (StringBuilder sb, char ch) {
    switch (ch) {
      case '&': sb.append("&amp;"); break;
      case '<': sb.append("&lt;"); break;
      case '>': sb.append("&gt;"); break;
      case '"': sb.append("&quot;"); break;
      case '\n': sb.append("<br>"); break;
      default: sb.append(ch); break;
    }
  }

  private static String escAttr (@Nullable String s) {
    String v = esc(s);
    // Hanya izinkan tautan web biasa agar file hasil ekspor tidak membawa skrip.
    String lower = v.toLowerCase(Locale.US);
    if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("tg://") || lower.startsWith("mailto:")) {
      return v;
    }
    return "https://" + v;
  }

  // ---- Media ----

  /** Mengunduh file bila perlu, memasukkannya ke zip, lalu mengembalikan path relatif untuk HTML (atau null). */
  @Nullable
  private String addMedia (TdApi.Message m, @Nullable TdApi.File file, @Nullable String preferredName) throws Exception {
    if (file == null) {
      return null;
    }
    String path = file.local != null && file.local.isDownloadingCompleted ? file.local.path : null;
    if (path == null || path.length() == 0) {
      TdApi.File result = call(new TdApi.DownloadFile(file.id, 16, 0, 0, true), DOWNLOAD_TIMEOUT_MS);
      if (result != null && result.local != null && result.local.isDownloadingCompleted) {
        path = result.local.path;
      }
    }
    if (path == null || path.length() == 0) {
      skippedFiles++;
      return null;
    }
    File source = new File(path);
    if (!source.isFile()) {
      skippedFiles++;
      return null;
    }
    String name = preferredName != null && preferredName.length() > 0 ? preferredName : source.getName();
    String ext = extensionOf(source.getName());
    if (ext.length() > 0 && !name.toLowerCase(Locale.US).endsWith(ext.toLowerCase(Locale.US))) {
      name = name + ext;
    }
    String entryName = "media/" + m.id + "_" + safeName(name, 80);
    zip.putNextEntry(new ZipEntry(entryName));
    try (InputStream in = new FileInputStream(source)) {
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = in.read(buf)) > 0) {
        zip.write(buf, 0, n);
      }
    }
    zip.closeEntry();
    fileCount++;
    notifyProgress();
    return entryName;
  }

  private static String extensionOf (String fileName) {
    int dot = fileName.lastIndexOf('.');
    return dot >= 0 && fileName.length() - dot <= 8 ? fileName.substring(dot) : "";
  }

  private static String safeName (@Nullable String name, int max) {
    String s = name != null ? name.replaceAll("[\\\\/:*?\"<>|\\s]+", "_") : "";
    if (s.length() > max) {
      String ext = extensionOf(s);
      s = s.substring(0, Math.max(1, max - ext.length())) + ext;
    }
    return s.length() > 0 ? s : "file";
  }

  // ---- TDLib dan berkas ----

  @SuppressWarnings("unchecked")
  @Nullable
  private <T extends TdApi.Object> T call (TdApi.Function<T> function, long timeoutMs) throws InterruptedException {
    final Object[] box = new Object[1];
    final CountDownLatch latch = new CountDownLatch(1);
    tdlib.client().send(function, result -> {
      box[0] = result;
      latch.countDown();
    });
    if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
      return null;
    }
    if (box[0] instanceof TdApi.Error) {
      return null;
    }
    return (T) box[0];
  }

  private static void writeText (File file, CharSequence text) throws Exception {
    try (Writer w = new OutputStreamWriter(new BufferedOutputStream(new FileOutputStream(file)), StandardCharsets.UTF_8)) {
      w.append(text);
    }
  }

  private static void copyFileInto (File file, java.io.OutputStream out) throws Exception {
    try (InputStream in = new FileInputStream(file)) {
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = in.read(buf)) > 0) {
        out.write(buf, 0, n);
      }
    }
  }

  private static void cleanOldExports (File dir) {
    File[] files = dir.listFiles();
    if (files == null) {
      return;
    }
    long limit = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1);
    for (File f : files) {
      if (f.isFile() && f.lastModified() < limit) {
        //noinspection ResultOfMethodCallIgnored
        f.delete();
      }
    }
  }

  // ---- Notifikasi ----

  private NotificationManagerCompat notifications () {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, Lang.getString(R.string.ExportChat), NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(channel);
      }
    }
    return NotificationManagerCompat.from(context);
  }

  private void notifyProgress () {
    long now = android.os.SystemClock.elapsedRealtime();
    if (now - lastNotifyTime < 800) {
      return;
    }
    lastNotifyTime = now;
    post(new NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.baseline_file_download_24)
      .setContentTitle(Lang.getString(R.string.ExportChat) + ": " + tdlib.chatTitle(chatId))
      .setContentText(Lang.getString(R.string.ExportProgress, messageCount, fileCount))
      .setProgress(0, 0, true)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .build());
  }

  private void notifyDone (File zipFile) {
    Uri uri = U.contentUriFromFile(zipFile);
    Intent send = new Intent(Intent.ACTION_SEND);
    send.setType("application/zip");
    send.putExtra(Intent.EXTRA_STREAM, uri);
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    final Intent chooser = Intent.createChooser(send, Lang.getString(R.string.ExportChat));
    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
    PendingIntent pending = PendingIntent.getActivity(context, 0, chooser, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    String text = Lang.getString(R.string.ExportDone, messageCount, fileCount);
    if (skippedFiles > 0) {
      text += " " + Lang.getString(R.string.ExportSkipped, skippedFiles);
    }
    post(new NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.baseline_file_download_24)
      .setContentTitle(Lang.getString(R.string.ExportChat) + ": " + tdlib.chatTitle(chatId))
      .setContentText(text)
      .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
      .setContentIntent(pending)
      .setAutoCancel(true)
      .setPriority(NotificationCompat.PRIORITY_DEFAULT)
      .build());
    final String toast = text;
    UI.post(() -> UI.showToast(toast, android.widget.Toast.LENGTH_LONG));
  }

  private void notifyFailed () {
    post(new NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.baseline_file_download_24)
      .setContentTitle(Lang.getString(R.string.ExportChat) + ": " + tdlib.chatTitle(chatId))
      .setContentText(Lang.getString(R.string.ExportFailed))
      .setAutoCancel(true)
      .build());
  }

  private void post (android.app.Notification notification) {
    try {
      notifications().notify(NOTIFICATION_ID, notification);
    } catch (SecurityException ignored) {
      // Izin notifikasi belum diberikan; ekspor tetap berjalan.
    }
  }
}
