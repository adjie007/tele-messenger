@file:JvmName("Flavor")
@file:JvmMultifileClass

package tgx.flavor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.view.View
import androidx.core.content.ContextCompat
import org.telegram.messenger.voip.VideoCapturerDevice
import org.thunderdog.challegram.unsorted.AppContext

fun getRemoteVideoSink(): Any? = CallVideoView.remoteSink

fun releaseCallCamera() = VideoCapturerDevice.releaseCurrent()

fun switchCallCamera() = VideoCapturerDevice.switchCurrentCamera()

fun hasCameraPermission(): Boolean =
  ContextCompat.checkSelfPermission(
    AppContext.get(),
    Manifest.permission.CAMERA
  ) == PackageManager.PERMISSION_GRANTED

fun createCallVideoView(context: Context): View? = CallVideoView(context)
