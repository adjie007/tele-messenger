package tgx.flavor

import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import org.telegram.messenger.voip.VideoCapturerDevice
import org.thunderdog.challegram.tool.Screen
import org.thunderdog.challegram.voip.CallVideo
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.ThreadUtils
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.CountDownLatch

/** TextureView, unlike SurfaceView, follows the animations of the screen of the call */
internal class VideoTextureView(context: Context, name: String) :
  TextureView(context), TextureView.SurfaceTextureListener, VideoSink {
  private val renderer = EglRenderer(name)
  private var isInitialized = false

  init {
    surfaceTextureListener = this
  }

  fun setMirror(mirror: Boolean) = renderer.setMirror(mirror)

  override fun onFrame(frame: VideoFrame) = renderer.onFrame(frame)

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    if (!isInitialized) {
      renderer.init(VideoCapturerDevice.eglBase.eglBaseContext, EglBase.CONFIG_PLAIN, GlRectDrawer())
      isInitialized = true
    }
  }

  override fun onDetachedFromWindow() {
    super.onDetachedFromWindow()
    if (isInitialized) {
      renderer.release()
      isInitialized = false
    }
  }

  override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
    renderer.createEglSurface(surface)
    renderer.setLayoutAspectRatio(width.toFloat() / height.coerceAtLeast(1))
  }

  override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
    renderer.setLayoutAspectRatio(width.toFloat() / height.coerceAtLeast(1))
  }

  override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
    val latch = CountDownLatch(1)
    renderer.releaseEglSurface { latch.countDown() }
    ThreadUtils.awaitUninterruptibly(latch)
    return true
  }

  override fun onSurfaceTextureUpdated(surface: SurfaceTexture) { }
}

/** Video of the other party on the whole screen, and the own camera in a corner */
class CallVideoView(context: Context) : FrameLayout(context), CallVideo.Listener {
  private val remoteView = VideoTextureView(context, "CallRemoteVideo")
  private val localView = VideoTextureView(context, "CallLocalVideo")

  private var wasCompact = false

  private fun localParams(isCompact: Boolean): LayoutParams =
    if (isCompact) {
      LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    } else {
      LayoutParams(Screen.dp(100f), Screen.dp(150f), Gravity.RIGHT or Gravity.BOTTOM).apply {
        rightMargin = Screen.dp(16f)
        bottomMargin = Screen.dp(170f)
      }
    }

  init {
    addView(remoteView, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    addView(localView, localParams(false))
    setBackgroundColor(Color.TRANSPARENT)
    remoteView.visibility = View.INVISIBLE
    localView.visibility = View.INVISIBLE
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    remoteTarget = remoteView
    VideoCapturerDevice.localSink = localView
    VideoCapturerDevice.onCameraSwitched = { isFront -> localView.setMirror(isFront) }
    localView.setMirror(VideoCapturerDevice.isFront)
    CallVideo.setListener(this)
    CallVideo.setViewVisible(windowVisibility == View.VISIBLE)
  }

  override fun onDetachedFromWindow() {
    // Another screen of the call may have taken over already
    if (remoteTarget === remoteView) {
      remoteTarget = null
      VideoCapturerDevice.localSink = null
      VideoCapturerDevice.onCameraSwitched = null
      CallVideo.setListener(null)
      CallVideo.setViewVisible(false)
    }
    super.onDetachedFromWindow()
  }

  override fun onWindowVisibilityChanged(visibility: Int) {
    super.onWindowVisibilityChanged(visibility)
    if (remoteTarget === remoteView) {
      CallVideo.setViewVisible(visibility == View.VISIBLE)
    }
  }

  override fun onCallVideoChanged() {
    remoteView.visibility = if (CallVideo.isRemoteActive()) View.VISIBLE else View.INVISIBLE
    // In the small window only one video fits: the other party, or else the own camera
    val isCompact = CallVideo.isCompact()
    val isLocalVisible = CallVideo.isCameraOn() && !(isCompact && CallVideo.isRemoteActive())
    localView.visibility = if (isLocalVisible) View.VISIBLE else View.INVISIBLE
    if (wasCompact != isCompact) {
      wasCompact = isCompact
      localView.layoutParams = localParams(isCompact)
    }
    keepScreenOn = CallVideo.isRemoteActive() || CallVideo.isCameraOn()
    (tag as? Runnable)?.run()
  }

  companion object {
    @Volatile
    private var remoteTarget: VideoSink? = null

    val remoteSink = VideoSink { frame ->
      CallVideo.onRemoteFrame(frame.rotatedWidth, frame.rotatedHeight)
      remoteTarget?.onFrame(frame)
    }
  }
}
