@file:JvmName("Flavor")
@file:JvmMultifileClass

package tgx.flavor

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.View
import androidx.core.content.ContextCompat
import org.telegram.messenger.voip.VideoCapturerDevice
import org.thunderdog.challegram.unsorted.AppContext
import org.thunderdog.challegram.voip.CallVideo

fun getRemoteVideoSink(): Any? = CallVideoView.remoteSink

fun releaseCallCamera() = VideoCapturerDevice.releaseCurrent()

fun switchCallCamera() = VideoCapturerDevice.switchCurrentCamera()

fun setCallScreenData(data: Intent?) {
  VideoCapturerDevice.screenData = data
  VideoCapturerDevice.onScreenStopped = if (data != null) ({ CallVideo.stopScreenShare() }) else null
}

fun hasCameraPermission(): Boolean =
  ContextCompat.checkSelfPermission(
    AppContext.get(),
    Manifest.permission.CAMERA
  ) == PackageManager.PERMISSION_GRANTED

fun createCallVideoView(context: Context): View? = CallVideoView(context)
