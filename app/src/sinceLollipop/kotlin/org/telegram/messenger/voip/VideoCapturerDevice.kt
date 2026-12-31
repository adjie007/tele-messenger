package org.telegram.messenger.voip

import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.annotation.Keep
import org.thunderdog.challegram.Log
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.CapturerObserver
import org.thunderdog.challegram.unsorted.AppContext
import org.webrtc.EglBase
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * Camera or shared screen of the video calls. tgcalls creates it from native code by the name of the class
 * (platform/android/AndroidContext.cpp), so the name and the signatures must stay.
 */
@Keep
class VideoCapturerDevice(private val screencast: Boolean) {
  private val handler = Handler(Looper.getMainLooper())
  private var capturer: VideoCapturer? = null
  private var displayListener: DisplayManager.DisplayListener? = null
  private var screenSize = Pair(0, 0)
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
    if (screencast) {
      createScreen(observer)
      return
    }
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

  private fun createScreen(observer: CapturerObserver) {
    val data = screenData ?: return
    val context = AppContext.get()
    try {
      val helper = SurfaceTextureHelper.create("CallScreen", eglBase.eglBaseContext)
      // Android may end the capture by itself, e.g. from its status bar
      val newCapturer = ScreenCapturerAndroid(data, object : MediaProjection.Callback() {
        override fun onStop() {
          handler.post { stopSharing() }
        }
      })
      newCapturer.initialize(helper, context, observer)
      textureHelper = helper
      capturer = newCapturer
    } catch (t: Throwable) {
      Log.e(Log.TAG_VOIP, "Unable to create the capturer of the screen", t)
      stopSharing()
    }
  }

  private fun stopSharing() {
    if (!isReleased) {
      onScreenStopped?.invoke()
    }
  }

  // Not larger than 1280, keeping the shape of the screen
  private fun captureSize(): Pair<Int, Int> {
    val metrics = DisplayMetrics()
    @Suppress("DEPRECATION")
    (AppContext.get().getSystemService(Context.WINDOW_SERVICE) as WindowManager)
      .defaultDisplay.getRealMetrics(metrics)
    val scale = min(1f, 1280f / max(metrics.widthPixels, metrics.heightPixels))
    fun align(value: Int) = max(16, (value * scale).toInt() / 16 * 16)
    return Pair(align(metrics.widthPixels), align(metrics.heightPixels))
  }

  private fun followRotation() {
    val manager = AppContext.get().getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    val listener = object : DisplayManager.DisplayListener {
      override fun onDisplayAdded(displayId: Int) { }
      override fun onDisplayRemoved(displayId: Int) { }
      override fun onDisplayChanged(displayId: Int) {
        val size = captureSize()
        if (!isReleased && isCapturing && size != screenSize) {
          screenSize = size
          capturer?.changeCaptureFormat(size.first, size.second, 30)
        }
      }
    }
    manager.registerDisplayListener(listener, handler)
    displayListener = listener
  }

  private fun setCapturing(needCapturing: Boolean) {
    val capturer = capturer ?: return
    if (isReleased || isCapturing == needCapturing) return
    try {
      if (needCapturing && screencast) {
        screenSize = captureSize()
        capturer.startCapture(screenSize.first, screenSize.second, 30)
        followRotation()
      } else if (needCapturing) {
        capturer.startCapture(1280, 720, 30)
      } else {
        capturer.stopCapture()
      }
      isCapturing = needCapturing
    } catch (t: Throwable) {
      Log.e(Log.TAG_VOIP, "Unable to change the state of the camera", t)
      if (screencast && needCapturing) {
        stopSharing()
      }
    }
  }

  private fun switchCamera() {
    if (!isCapturing) return
    (capturer as? CameraVideoCapturer)?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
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
    displayListener?.let {
      (AppContext.get().getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).unregisterDisplayListener(it)
    }
    displayListener = null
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

    var screenData: Intent? = null
    var onScreenStopped: (() -> Unit)? = null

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
