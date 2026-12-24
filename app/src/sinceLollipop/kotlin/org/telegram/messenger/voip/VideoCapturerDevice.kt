package org.telegram.messenger.voip

import android.os.Handler
import android.os.Looper
import androidx.annotation.Keep
import org.thunderdog.challegram.Log
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.CapturerObserver
import org.thunderdog.challegram.unsorted.AppContext
import org.thunderdog.challegram.voip.VideoPerformance
import org.webrtc.EglBase
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Camera of the video calls. tgcalls creates it from native code by the name of the class
 * (platform/android/AndroidContext.cpp), so the name and the signatures must stay.
 */
@Keep
class VideoCapturerDevice(screencast: Boolean) {
  private val handler = Handler(Looper.getMainLooper())
  private var capturer: CameraVideoCapturer? = null
  private var textureHelper: SurfaceTextureHelper? = null
  private var isCapturing = false
  private var isReleased = false
  private var isFrontCamera = true

  init {
    current = this
  }

  // Called from native code, on a thread of tgcalls
  fun init(ptr: Long, deviceId: String) {
    // Taken now, as the native capturer of ptr may be gone by the time the main thread runs
    val observer = nativeGetJavaVideoCapturerObserver(ptr)
    handler.post { create(observer) }
  }

  fun onStateChanged(ptr: Long, state: Int) {
    handler.post { setCapturing(state == STATE_ACTIVE) }
  }

  fun onAspectRatioRequested(aspectRatio: Float) { }

  fun onDestroy() {
    handler.post { release() }
  }

  private fun create(observer: CapturerObserver) {
    if (isReleased || capturer != null) return
    val context = AppContext.get()
    try {
      val enumerator: CameraEnumerator =
        if (Camera2Enumerator.isSupported(context)) Camera2Enumerator(context)
        else Camera1Enumerator(true)
      val names = enumerator.deviceNames
      val name = names.firstOrNull { enumerator.isFrontFacing(it) } ?: names.firstOrNull() ?: return
      isFrontCamera = enumerator.isFrontFacing(name)
      val helper = SurfaceTextureHelper.create("CallCamera", eglBase.eglBaseContext)
      val newCapturer = enumerator.createCapturer(name, null)
      newCapturer.initialize(helper, context, object : CapturerObserver {
        override fun onCapturerStarted(success: Boolean) = observer.onCapturerStarted(success)
        override fun onCapturerStopped() = observer.onCapturerStopped()
        override fun onFrameCaptured(frame: VideoFrame) {
          observer.onFrameCaptured(frame)
          localSink?.onFrame(frame)
        }
      })
      textureHelper = helper
      capturer = newCapturer
    } catch (t: Throwable) {
      Log.e(Log.TAG_VOIP, "Unable to create the camera", t)
    }
  }

  private fun setCapturing(needCapturing: Boolean) {
    val capturer = capturer ?: return
    if (isReleased || isCapturing == needCapturing) return
    try {
      if (needCapturing) {
        if (VideoPerformance.isLowEnd(AppContext.get())) {
          capturer.startCapture(640, 360, 24)
        } else {
          capturer.startCapture(1280, 720, 30)
        }
      } else {
        capturer.stopCapture()
      }
      isCapturing = needCapturing
    } catch (t: Throwable) {
      Log.e(Log.TAG_VOIP, "Unable to change the state of the camera", t)
    }
  }

  private fun switchCamera() {
    if (!isCapturing) return
    capturer?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
      override fun onCameraSwitchDone(isFront: Boolean) {
        handler.post {
          isFrontCamera = isFront
          onCameraSwitched?.invoke(isFront)
        }
      }

      override fun onCameraSwitchError(error: String) {
        Log.e(Log.TAG_VOIP, "Unable to switch the camera: %s", error)
      }
    })
  }

  // Once this returns, no more frames reach the native video source
  private fun release() {
    if (isReleased) return
    setCapturing(false)
    isReleased = true
    textureHelper?.let { helper ->
      // Waits for a frame that may be in delivery
      val latch = CountDownLatch(1)
      helper.handler.post { latch.countDown() }
      try {
        latch.await(1, TimeUnit.SECONDS)
      } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
      }
    }
    capturer?.dispose()
    capturer = null
    textureHelper?.dispose()
    textureHelper = null
    if (current === this) {
      current = null
    }
  }

  companion object {
    private const val STATE_ACTIVE = 2 // tgcalls::VideoState::Active

    val eglBase: EglBase by lazy { EglBase.create() }

    @Volatile
    var localSink: VideoSink? = null
    var onCameraSwitched: ((Boolean) -> Unit)? = null

    private var current: VideoCapturerDevice? = null

    val isFront: Boolean
      get() = current?.isFrontCamera ?: true

    fun switchCurrentCamera() {
      current?.switchCamera()
    }

    fun releaseCurrent() {
      current?.release()
    }

    @JvmStatic
    external fun nativeGetJavaVideoCapturerObserver(ptr: Long): CapturerObserver
  }
}
